package app.myclones;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Process;
import android.os.SystemClock;
import android.util.AtomicFile;
import android.util.Log;

import org.json.JSONException;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Stores the copies. Only the main screen changes the list; the copies run in other processes and
 * read it from disk, which is why nothing is cached here.
 */
final class Spaces {
    private static final String TAG = "MyClones";

    private Spaces() {
    }

    private static AtomicFile file(Context c) {
        return new AtomicFile(new File(c.getFilesDir(), "copies.json"));
    }

    static List<Space> all(Context c) {
        try {
            return SpaceList.read(new String(file(c).readFully(), "UTF-8"));
        } catch (FileNotFoundException none) {
            return new ArrayList<Space>();
        } catch (IOException e) {
            throw new IllegalStateException("The list of copies can't be read", e);
        } catch (JSONException e) {
            throw new IllegalStateException("The list of copies is damaged", e);
        }
    }

    static void save(Context c, List<Space> list) {
        AtomicFile f = file(c);
        FileOutputStream out = null;
        try {
            out = f.startWrite();
            out.write(SpaceList.write(list).getBytes("UTF-8"));
            f.finishWrite(out);
        } catch (IOException e) {
            if (out != null) f.failWrite(out);
            throw new IllegalStateException("The list of copies can't be saved", e);
        } catch (JSONException e) {
            if (out != null) f.failWrite(out);
            throw new IllegalStateException(e);
        }
    }

    static Space inSlot(Context c, int slot) {
        for (Space s : all(c)) if (s.slot == slot) return s;
        return null;
    }

    /** Opens a copy, with a link to load in it or null. */
    static void open(Context c, Space s, String link) {
        Intent i = new Intent().setClassName(c, component(s.slot)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (link != null) i.putExtra("link", link);
        c.startActivity(i);
    }

    private static String component(int slot) {
        return "app.myclones.Slots$S" + slot;
    }

    /** Small files that belong to one copy: its icon, and whether the sign-in tip was closed. */
    static File folder(Context c, String id) {
        File f = new File(new File(c.getFilesDir(), "copies"), id);
        if (!f.isDirectory() && !f.mkdirs()) Log.w(TAG, "No folder for " + id);
        return f;
    }

    /** Removes a copy with its login and everything it stored. Runs in the background; the list changes at once. */
    static void remove(final Context c, final Space s) {
        List<Space> list = all(c), kept = new ArrayList<Space>();
        for (Space x : list) if (!x.id.equals(s.id)) kept.add(x);
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        for (ActivityManager.AppTask t : am.getAppTasks()) {
            Intent base = t.getTaskInfo().baseIntent;
            ComponentName n = base == null ? null : base.getComponent();
            if (n != null && n.getClassName().equals(component(s.slot))) t.finishAndRemoveTask();
        }
        stop(am, c, s.slot);
        save(c, kept);
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                sweep(app);
            }
        }, "remove").start();
    }

    /** Ends the process of a slot, so that the next copy to use the slot starts clean. */
    private static void stop(ActivityManager am, Context c, int slot) {
        String name = c.getPackageName() + ":s" + slot;
        for (int tries = 0; tries < 20; tries++) {
            boolean running = false;
            List<ActivityManager.RunningAppProcessInfo> all = am.getRunningAppProcesses();
            if (all != null) for (ActivityManager.RunningAppProcessInfo p : all) {
                if (!name.equals(p.processName)) continue;
                running = true;
                Process.killProcess(p.pid);
            }
            if (!running) return;
            SystemClock.sleep(25);
        }
    }

    /** Deletes stored data that no longer belongs to any copy. */
    static void sweep(Context c) {
        List<String> ids = new ArrayList<String>();
        for (Space s : all(c)) ids.add(s.id);
        File[] places = {new File(c.getApplicationInfo().dataDir), c.getCacheDir()};
        for (File place : places) {
            File[] found = place.listFiles();
            if (found == null) continue;
            for (File f : found) {
                String id = SpaceFolders.owner(f.getName());
                if (id != null && !ids.contains(id)) delete(f);
            }
        }
        File[] own = new File(c.getFilesDir(), "copies").listFiles();
        if (own != null) for (File f : own) if (!ids.contains(f.getName())) delete(f);
    }

    private static void delete(File f) {
        File[] inside = f.listFiles(); // null for files, and for links that point nowhere
        if (inside != null) for (File x : inside) delete(x);
        if (!f.delete()) Log.w(TAG, "Could not delete " + f.getName());
    }
}
