package app.myclones;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Message;
import android.util.Log;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/** One copy on screen: its website, full screen, with its own login. */
public class SpaceActivity extends Activity {
    private static final int FILES = 1;

    /** The copy whose login this process holds. Android allows only one per process. */
    private static String bound;

    private Space space;
    private String site;
    private FrameLayout frame;
    private WebView web;
    private ProgressBar bar;
    private View problem;
    private ValueCallback<Uri[]> waitingForFiles;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String name = getClass().getName();
        space = Spaces.inSlot(this, Integer.parseInt(name.substring(name.lastIndexOf("$S") + 2)));
        if (space == null || !bind(space.id)) {
            Toast.makeText(this, space == null ? "This copy was removed." : "This copy couldn't be opened safely. Try again.", Toast.LENGTH_LONG).show();
            space = null;
            finishAndRemoveTask();
            return;
        }
        site = WebAddress.host(space.url);
        setContentView(R.layout.space);
        frame = (FrameLayout) findViewById(R.id.frame);
        bar = (ProgressBar) findViewById(R.id.bar);
        problem = findViewById(R.id.problem);
        ((TextView) findViewById(R.id.problem_text)).setText("Can't reach " + site + ". Check your connection and try again.");
        findViewById(R.id.again).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                problem.setVisibility(View.GONE);
                web.reload();
            }
        });
        tip();
        build();
        String link = getIntent().getStringExtra("link");
        if (state != null && web.restoreState(state) != null) return;
        web.loadUrl(link != null ? link : space.url);
    }

    /**
     * Points this process at the copy's own folder. If that can't be done the copy must not open,
     * because it would show another copy's login.
     */
    private static synchronized boolean bind(String id) {
        if (bound != null) return bound.equals(id);
        try {
            WebView.class.getMethod("setDataDirectorySuffix", String.class).invoke(null, id); // public since Android 9
            bound = id;
            return true;
        } catch (Exception e) {
            Log.e("MyClones", "bind", e);
            return false;
        }
    }

    private void build() {
        web = new WebView(this);
        web.setBackgroundColor(getColor(R.color.web));
        frame.addView(web, 0, new FrameLayout.LayoutParams(-1, -1));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        web.setWebViewClient(new Pages());
        web.setWebChromeClient(new Chrome());
        web.setDownloadListener(new DownloadListener() {
            @Override public void onDownloadStart(String url, String agent, String disposition, String type, long size) {
                download(url, agent, disposition, type);
            }
        });
    }

    // ---- the sign-in tip ----

    private File tipClosed() {
        return new File(Spaces.folder(this, space.id), "tip-closed");
    }

    private void tip() {
        final View tip = findViewById(R.id.tip);
        tip.setVisibility(tipClosed().exists() ? View.GONE : View.VISIBLE);
        findViewById(R.id.tip_close).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                closeTip();
            }
        });
        findViewById(R.id.tip_paste).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ClipData clip = ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE)).getPrimaryClip();
                String link = clip == null || clip.getItemCount() == 0 ? null
                        : WebAddress.find(clip.getItemAt(0).coerceToText(SpaceActivity.this));
                if (link == null) {
                    Toast.makeText(SpaceActivity.this, "Copy the link in the email first.", Toast.LENGTH_LONG).show();
                } else {
                    web.loadUrl(link);
                    closeTip();
                }
            }
        });
    }

    private void closeTip() {
        findViewById(R.id.tip).setVisibility(View.GONE);
        try {
            if (!tipClosed().createNewFile()) Log.i("MyClones", "tip was already closed");
        } catch (IOException e) {
            Log.w("MyClones", "tip", e);
        }
    }

    // ---- links ----

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        String link = i.getStringExtra("link");
        if (space != null && link != null) {
            problem.setVisibility(View.GONE);
            web.loadUrl(link);
        }
    }

    /** True when the page must not load the address itself. */
    private boolean divert(String url) {
        String scheme = String.valueOf(Uri.parse(url).getScheme()).toLowerCase(Locale.ROOT);
        if (scheme.equals("https") || scheme.equals("http")) {
            if (!WebAddress.googleButton(url)) return false;
            if (!isFinishing()) {
                new AlertDialog.Builder(this).setTitle("Use your email address instead")
                        .setMessage("Google doesn't allow its sign-in button inside apps like this one. Type your email address "
                                + "on the sign-in page instead.")
                        .setPositiveButton("OK", null).show();
            }
            return true;
        }
        if (scheme.equals("mailto") || scheme.equals("tel") || scheme.equals("sms")) outside(url);
        return !scheme.equals("about") && !scheme.equals("blob") && !scheme.equals("data") && !scheme.equals("javascript");
    }

    private void outside(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "No app can open that link.", Toast.LENGTH_LONG).show();
        }
    }

    private final class Pages extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView v, String url) {
            return divert(url);
        }

        @Override public void onPageFinished(WebView v, String url) {
            CookieManager.getInstance().flush();
        }

        @Override public void onReceivedError(WebView v, WebResourceRequest request, WebResourceError error) {
            if (request.isForMainFrame()) problem.setVisibility(View.VISIBLE);
        }

        /** Android may stop a page to free memory. Without this the whole copy would close. (Android 8 and newer) */
        public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
            if (v != web) return true;
            String at = web.getUrl();
            frame.removeView(web);
            web.destroy();
            build();
            web.loadUrl(at != null && WebAddress.within(at, site) ? at : space.url);
            return true;
        }
    }

    private final class Chrome extends WebChromeClient {
        @Override public void onProgressChanged(WebView v, int percent) {
            bar.setProgress(percent);
            bar.setVisibility(percent < 100 ? View.VISIBLE : View.GONE);
        }

        @Override public void onReceivedIcon(WebView v, Bitmap icon) {
            if (icon == null || icon.getWidth() < 32 || v.getUrl() == null || !WebAddress.within(v.getUrl(), site)) return;
            if (!Icons.known(SpaceActivity.this, space)) Icons.keep(SpaceActivity.this, space, icon);
        }

        /** The larger picture that sites offer for home screens. */
        @Override public void onReceivedTouchIconUrl(WebView v, final String url, boolean precomposed) {
            final File done = new File(Spaces.folder(SpaceActivity.this, space.id), "icon-large");
            if (done.exists() || !url.startsWith("https://") || v.getUrl() == null || !WebAddress.within(v.getUrl(), site)) return;
            new Thread(new Runnable() {
                @Override public void run() {
                    Bitmap b = picture(url);
                    if (b == null) return;
                    Icons.keep(getApplicationContext(), space, b);
                    try {
                        if (done.createNewFile()) Log.i("MyClones", "icon saved");
                    } catch (IOException e) {
                        Log.w("MyClones", "icon", e);
                    }
                }
            }, "icon").start();
        }

        /** Links that ask for a new tab: this site's stay here, everything else opens in the browser. */
        @Override public boolean onCreateWindow(WebView v, boolean dialog, boolean tapped, Message result) {
            if (!tapped) return false;
            final WebView probe = new WebView(SpaceActivity.this);
            probe.setWebViewClient(new WebViewClient() {
                private boolean used;

                @Override public boolean shouldOverrideUrlLoading(WebView p, String url) {
                    if (used || url.startsWith("about:")) return used;
                    used = true;
                    if (!divert(url)) {
                        if (WebAddress.within(url, site)) web.loadUrl(url);
                        else outside(url);
                    }
                    frame.post(new Runnable() {
                        @Override public void run() {
                            probe.destroy();
                        }
                    });
                    return true;
                }
            });
            ((WebView.WebViewTransport) result.obj).setWebView(probe);
            result.sendToTarget();
            return true;
        }

        @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> callback, FileChooserParams params) {
            if (waitingForFiles != null) waitingForFiles.onReceiveValue(null);
            waitingForFiles = callback;
            boolean images = params.getAcceptTypes() != null && params.getAcceptTypes().length > 0;
            if (images) for (String t : params.getAcceptTypes()) images &= t.startsWith("image/");
            Intent i = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(images ? "image/*" : "*/*")
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
            try {
                startActivityForResult(i, FILES);
                return true;
            } catch (ActivityNotFoundException e) {
                waitingForFiles = null;
                return false;
            }
        }
    }

    private static Bitmap picture(String url) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(10000);
            InputStream in = c.getInputStream();
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (out.size() > 1000000) return null;
                }
                return BitmapFactory.decodeByteArray(out.toByteArray(), 0, out.size());
            } finally {
                in.close();
                c.disconnect();
            }
        } catch (IOException e) {
            return null;
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != FILES || waitingForFiles == null) return;
        Uri[] files = null;
        if (result == RESULT_OK && data != null) {
            ClipData many = data.getClipData();
            if (many != null && many.getItemCount() > 0) {
                files = new Uri[many.getItemCount()];
                for (int i = 0; i < files.length; i++) files[i] = many.getItemAt(i).getUri();
            } else if (data.getData() != null) {
                files = new Uri[]{data.getData()};
            }
        }
        waitingForFiles.onReceiveValue(files);
        waitingForFiles = null;
    }

    private void download(String url, String agent, String disposition, String type) {
        if (!url.startsWith("https://")) {
            Toast.makeText(this, "This download only works in your browser.", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            String name = URLUtil.guessFileName(url, disposition, type);
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url)).setTitle(name).setMimeType(type)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                    .addRequestHeader("User-Agent", agent);
            String cookies = CookieManager.getInstance().getCookie(url);
            if (cookies != null) r.addRequestHeader("Cookie", cookies);
            ((DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE)).enqueue(r);
            Toast.makeText(this, "Downloading " + name, Toast.LENGTH_SHORT).show();
        } catch (RuntimeException e) {
            Toast.makeText(this, "The download couldn't start.", Toast.LENGTH_LONG).show();
        }
    }

    // ---- everyday behaviour ----

    @Override public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (web != null) web.saveState(out);
    }

    @Override protected void onPause() {
        if (web != null) {
            CookieManager.getInstance().flush();
            web.onPause();
        }
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (web == null) return;
        web.onResume();
        Space now = Spaces.inSlot(this, space.slot); // it may have been renamed
        if (now != null && now.id.equals(space.id)) space = now;
        setTaskDescription(new ActivityManager.TaskDescription(space.name, Icons.draw(this, space, true)));
    }

    @Override protected void onDestroy() {
        if (waitingForFiles != null) waitingForFiles.onReceiveValue(null);
        waitingForFiles = null;
        if (web != null) {
            frame.removeView(web);
            web.destroy();
        }
        super.onDestroy();
    }
}
