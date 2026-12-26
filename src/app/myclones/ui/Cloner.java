package app.myclones.ui;

import android.accounts.AccountManager;
import android.accounts.AuthenticatorDescription;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.res.Resources;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

import app.myclones.engine.CloneEngine;
import app.myclones.engine.LinkHelper;
import app.myclones.engine.Signer;
import app.myclones.engine.WebCopy;

/** Makes and updates copies one at a time, and hands the finished files to Android's installer. */
final class Cloner {
    interface Screen {
        /** step is null when nothing is running. */
        void show(String step, int percent);

        void message(String title, String text);

        void confirm(Intent systemDialog);
    }

    private static final String TAG = "MyClones";
    private static Cloner instance;

    static synchronized Cloner get(Context c) {
        if (instance == null) instance = new Cloner(c.getApplicationContext());
        return instance;
    }

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LinkedList<Clones.Item> queue = new LinkedList<Clones.Item>();
    private Screen screen;
    private Clones.Item current;
    private int session = -1;
    private String step;
    private int percent;
    private Intent waitingDialog;
    private String[] waitingMessage;

    private Cloner(Context c) {
        context = c;
    }

    boolean busy() {
        return current != null;
    }

    /** Called when the main screen appears; anything that happened meanwhile is shown now. */
    void attach(Screen s) {
        screen = s;
        s.show(step, percent);
        if (waitingMessage != null) {
            String[] m = waitingMessage;
            waitingMessage = null;
            s.message(m[0], m[1]);
        }
        if (waitingDialog != null) {
            Intent i = waitingDialog;
            waitingDialog = null;
            s.confirm(i);
        }
    }

    void detach(Screen s) {
        if (screen == s) screen = null;
    }

    /** item.clone is null for a new copy. */
    void add(Clones.Item item) {
        queue.add(item);
        next();
    }

    private void next() {
        if (current != null) return;
        if (queue.isEmpty()) {
            progress(null, 0);
            return;
        }
        current = queue.removeFirst();
        session = -1;
        final Clones.Item item = current;
        final String doing = (item.clone == null || item.helper ? "Making " : "Updating ") + item.label;
        progress(doing, 0);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    build(item, doing);
                } catch (CloneEngine.NotAllowedException e) {
                    fail(item, e.getMessage());
                } catch (OutOfMemoryError e) {
                    Log.e(TAG, "clone", e);
                    fail(item, "The phone ran out of memory. Close other apps and try again.");
                } catch (Throwable e) {
                    Log.e(TAG, "clone", e);
                    String why = e.getMessage();
                    fail(item, why == null ? e.getClass().getSimpleName() : why);
                }
            }
        }, "cloner").start();
    }

    private void build(final Clones.Item item, final String doing) throws Exception {
        if (item.url != null) {
            buildWeb(item, doing);
            return;
        }
        PackageManager pm = context.getPackageManager();
        ApplicationInfo source;
        try {
            source = pm.getApplicationInfo(item.original, 0);
        } catch (PackageManager.NameNotFoundException e) {
            throw new IOException("The original app is no longer on this phone.");
        }
        List<File> apks = new ArrayList<File>();
        apks.add(new File(source.publicSourceDir));
        if (source.splitPublicSourceDirs != null) for (String s : source.splitPublicSourceDirs) apks.add(new File(s));

        File dir = new File(context.getCacheDir(), "work");
        clear(dir);
        long size = 0;
        for (File f : apks) size += f.length();
        long free = context.getCacheDir().getUsableSpace();
        if (free < size * 5 / 2) {
            throw new IOException("Not enough free space. This needs about " + (size * 5 / 2 / 1000000 + 1) + " MB.");
        }

        final Resources resources = pm.getResourcesForApplication(source);
        if (item.helper) {
            buildHelper(item, apks, dir, source.packageName, resources, doing);
            return;
        }
        CloneEngine.Request request = new CloneEngine.Request();
        request.apks = apks;
        request.outputDir = dir;
        request.label = item.label;
        request.clonePackage = item.clone;
        request.simple = item.simple;
        Signer signer = Signer.loadOrCreate(new File(context.getFilesDir(), "clone-signing.key"));
        try {
            CloneEngine.Result result = CloneEngine.clone(request, new Phone(context, resources) {
                @Override public void progress(int p) {
                    Cloner.this.progress(doing, p * 85 / 100);
                }
            }, signer);
            for (String note : result.notes) Log.i(TAG, item.original + ": " + note);
            Clones.Item done = new Clones.Item();
            done.clone = result.clonePackage;
            done.original = item.original;
            done.label = item.label;
            done.number = item.number;
            done.simple = item.simple;
            install(done, result.apks, doing);
        } finally {
            clear(dir);
        }
    }

    private byte[] asset(String name) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        InputStream in = context.getAssets().open(name);
        try {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } finally {
            in.close();
        }
        return out.toByteArray();
    }

    private void buildWeb(Clones.Item item, String doing) throws Exception {
        File dir = new File(context.getCacheDir(), "work");
        clear(dir);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("No room for temporary files");
        try {
            File template = new File(dir, "template.apk"), out = new File(dir, "0.apk");
            FileOutputStream fo = new FileOutputStream(template);
            try {
                fo.write(asset("web.apk"));
            } finally {
                fo.close();
            }
            Clones.Item done = new Clones.Item();
            done.clone = item.clone != null ? item.clone : WebCopy.PREFIX + "x" + Long.toHexString(System.currentTimeMillis());
            done.original = item.original;
            done.label = item.label;
            done.number = item.number;
            done.url = item.url;
            WebCopy.make(template, out, done.clone, item.label, item.url, Icons.back(context, item.original, item.label),
                    Icons.front(context, item.number), Signer.loadOrCreate(new File(context.getFilesDir(), "clone-signing.key")));
            List<File> files = new ArrayList<File>();
            files.add(out);
            install(done, files, doing);
        } finally {
            clear(dir);
        }
    }

    /** Makes the small app that receives an app's links; see LinkHelper. */
    private void buildHelper(Clones.Item item, List<File> apks, File dir, String original, Resources resources, String doing) throws Exception {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("No room for temporary files");
        File out = new File(dir, "0.apk");
        int version = Math.max(1, Clones.installed(context.getPackageManager(), original).versionCode);
        try {
            int filters = LinkHelper.make(apks, asset("link.dex"), original, item.label, version, out, new Phone(context, resources) {
                @Override public void progress(int p) {
                }
            }, Signer.loadOrCreate(new File(context.getFilesDir(), "clone-signing.key")));
            if (filters == 0) throw new IOException("This app doesn't open any links, so it doesn't need a link helper.");
            LinkRecord.made(context, item.clone, original);
            List<File> files = new ArrayList<File>();
            files.add(out);
            install(item, files, doing);
        } finally {
            clear(dir);
        }
    }

    private void install(final Clones.Item item, List<File> files, String doing) throws IOException {
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(item.clone);
        long total = 0, done = 0;
        for (File f : files) total += f.length();
        params.setSize(total);
        if (Build.VERSION.SDK_INT >= 31) {
            // Lets Android skip the question when an existing copy is only being updated.
            try {
                params.getClass().getMethod("setRequireUserAction", int.class).invoke(params, 2);
            } catch (Exception optional) {
                Log.i(TAG, "setRequireUserAction not available");
            }
        }
        final int id = installer.createSession(params);
        PackageInstaller.Session s = installer.openSession(id);
        boolean committed = false;
        try {
            byte[] buf = new byte[1 << 18];
            for (File f : files) {
                OutputStream out = s.openWrite(f.getName(), 0, f.length());
                InputStream in = new FileInputStream(f);
                try {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        done += n;
                        progress(doing, 85 + (int) (14 * done / total));
                    }
                    s.fsync(out);
                } finally {
                    in.close();
                    out.close();
                }
            }
            if (!item.helper) Clones.starting(context, item);
            main.post(new Runnable() {
                @Override public void run() {
                    current = item;
                    session = id;
                }
            });
            progress("Waiting for Android to install " + item.label, 100);
            Intent back = new Intent(context, InstallReceiver.class).setAction("app.myclones.INSTALLED");
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? 0x02000000 /* FLAG_MUTABLE */ : 0);
            s.commit(PendingIntent.getBroadcast(context, id, back, flags).getIntentSender());
            committed = true;
        } finally {
            if (!committed) s.abandon();
            s.close();
        }
    }

    /** Gives up on an install question that was never answered. */
    void cancelWaiting() {
        int old = session;
        session = -1;
        current = null;
        waitingDialog = null;
        if (old != -1) {
            try {
                context.getPackageManager().getPackageInstaller().abandonSession(old);
            } catch (RuntimeException alreadyFinished) {
                Log.i(TAG, "session already closed");
            }
        }
        next();
    }

    /** Answers from Android's installer; always on the main thread. */
    void installerSaid(Intent answer) {
        int id = answer.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
        int status = answer.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (current == null || id != session) return; // from an earlier run
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent dialog = answer.getParcelableExtra(Intent.EXTRA_INTENT);
            if (dialog == null) {
                fail(current, "Android didn't show its install question.");
            } else if (screen != null) {
                screen.confirm(dialog);
            } else {
                waitingDialog = dialog;
            }
            return;
        }
        if (status == PackageInstaller.STATUS_SUCCESS) {
            if (!current.helper) Clones.finished(context, current);
            current = null;
            next();
            return;
        }
        String detail = answer.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        fail(current, reason(status, detail));
    }

    private static String reason(int status, String detail) {
        String d = detail == null ? "" : "\n\nAndroid's message: " + detail;
        switch (status) {
            case PackageInstaller.STATUS_FAILURE_ABORTED:
                return "The install was cancelled." + d;
            case PackageInstaller.STATUS_FAILURE_BLOCKED:
                return "The phone's protection blocked the install. Auto Blocker or Play Protect may be on." + d;
            case PackageInstaller.STATUS_FAILURE_STORAGE:
                return "There isn't enough free space." + d;
            case PackageInstaller.STATUS_FAILURE_CONFLICT:
                return "This copy clashes with something already installed." + d;
            case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE:
                return "This app can't be installed as a copy on this phone." + d;
            default:
                return "Android refused to install the copy." + d;
        }
    }

    private void fail(final Clones.Item item, final String why) {
        main.post(new Runnable() {
            @Override public void run() {
                String title = item.label + " wasn't " + (item.clone == null || Clones.installed(context.getPackageManager(), item.clone) == null
                        ? "installed" : "updated");
                current = null;
                if (screen != null) screen.message(title, why);
                else waitingMessage = new String[]{title, why};
                next();
            }
        });
    }

    private void progress(final String what, final int p) {
        main.post(new Runnable() {
            @Override public void run() {
                if (what != null && current == null) return;
                step = what;
                percent = p;
                if (screen != null) screen.show(what, p);
            }
        });
    }

    private static void clear(File dir) {
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) if (!f.delete()) Log.w(TAG, "Could not delete " + f);
    }

    /** Answers the engine's questions about what is already on the phone. */
    private abstract static class Phone implements CloneEngine.Env {
        private final PackageManager pm;
        private final AuthenticatorDescription[] accounts;
        private final Resources resources;

        Phone(Context c, Resources resources) {
            pm = c.getPackageManager();
            accounts = AccountManager.get(c).getAuthenticatorTypes();
            this.resources = resources;
        }

        @Override public boolean packageExists(String name) {
            return Clones.installed(pm, name) != null;
        }

        @Override public String authorityOwner(String authority) {
            ProviderInfo p = pm.resolveContentProvider(authority, 0x00000200 /* also disabled ones */);
            return p == null ? null : p.packageName;
        }

        @Override public String permissionOwner(String permission) {
            try {
                return pm.getPermissionInfo(permission, 0).packageName;
            } catch (PackageManager.NameNotFoundException e) {
                return null;
            }
        }

        @Override public String accountTypeOwner(String type) {
            for (AuthenticatorDescription a : accounts) if (type.equals(a.type)) return a.packageName;
            return null;
        }

        @Override public String resolveString(int id) {
            try {
                return resources.getString(id);
            } catch (Resources.NotFoundException e) {
                return null;
            }
        }
    }
}
