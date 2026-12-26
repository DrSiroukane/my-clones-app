package app.myclones.web;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Message;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/** One website with its own login. Android keeps each app's data apart, so each web copy has its own account. */
public final class WebActivity extends Activity {
    private static final int FILES = 1;

    private FrameLayout frame;
    private WebView web;
    private ProgressBar bar;
    private View problem;
    private String home = "about:blank", site = "";
    private ValueCallback<Uri[]> waitingForFiles;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            ActivityInfo me = getPackageManager().getActivityInfo(getComponentName(), PackageManager.GET_META_DATA);
            home = me.metaData.getString("home", home);
        } catch (PackageManager.NameNotFoundException impossible) {
            throw new IllegalStateException(impossible);
        }
        site = host(home);
        if (site.startsWith("www.")) site = site.substring(4);

        frame = new FrameLayout(this);
        frame.setFitsSystemWindows(true);
        setContentView(frame);
        build();

        String link = handedOver(getIntent());
        if (link != null) web.loadUrl(link);
        else if (state == null || web.restoreState(state) == null) web.loadUrl(home);
    }

    private void build() {
        frame.removeAllViews();
        web = new WebView(this);
        web.setBackgroundColor(getColor(R.color.page));
        frame.addView(web, new FrameLayout.LayoutParams(-1, -1));
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setVisibility(View.GONE);
        frame.addView(bar, new FrameLayout.LayoutParams(-1, dp(4), Gravity.TOP));
        problem = problemView();
        problem.setVisibility(View.GONE);
        frame.addView(problem, new FrameLayout.LayoutParams(-1, -1));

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

    private View problemView() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(32), dp(32), dp(32), dp(32));
        box.setBackgroundColor(getColor(R.color.page));
        TextView t = new TextView(this);
        t.setText("Can't reach " + site + ". Check your connection and try again.");
        t.setTextSize(17);
        t.setTextColor(getColor(R.color.ink));
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        Button b = new Button(this);
        b.setText("Try again");
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                problem.setVisibility(View.GONE);
                web.reload();
            }
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(20);
        box.addView(b, p);
        return box;
    }

    // ---- links ----

    /** A link passed on by My Clones. Only this site's own pages are accepted, whoever sends it. */
    private String handedOver(Intent i) {
        if (i == null || !"app.myclones.web.OPEN".equals(i.getAction()) || i.getData() == null) return null;
        String url = i.getData().toString();
        return url.startsWith("https://") && ours(url) ? url : null;
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        String link = handedOver(i);
        if (link != null) web.loadUrl(link);
    }

    private static String host(String url) {
        String h = Uri.parse(url).getHost();
        return h == null ? "" : h.toLowerCase(Locale.ROOT);
    }

    private boolean ours(String url) {
        String h = host(url);
        return h.equals(site) || h.endsWith("." + site);
    }

    /** True when the page must not load the address itself. */
    private boolean divert(String url) {
        String scheme = String.valueOf(Uri.parse(url).getScheme()).toLowerCase(Locale.ROOT);
        if (scheme.equals("https") || scheme.equals("http")) {
            if (!host(url).equals("accounts.google.com")) return false;
            googleNote();
            return true;
        }
        if (scheme.equals("mailto") || scheme.equals("tel") || scheme.equals("sms")) outside(url);
        return !scheme.equals("about") && !scheme.equals("blob") && !scheme.equals("data") && !scheme.equals("javascript");
    }

    private void googleNote() {
        if (isFinishing()) return;
        new AlertDialog.Builder(this).setTitle("Use your email address instead")
                .setMessage("Google doesn't allow its sign-in button inside apps like this one. Type your Gmail address in the email field "
                        + "on the sign-in page, and use the link or code you get by email.")
                .setPositiveButton("OK", null).show();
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

        /** Android may stop a page to free memory. Without this the whole app would close. (Android 8 and newer) */
        public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
            if (v != web) return true;
            String at = web.getUrl();
            frame.removeView(web);
            web.destroy();
            build();
            web.loadUrl(at != null && ours(at) ? at : home);
            return true;
        }
    }

    private final class Chrome extends WebChromeClient {
        @Override public void onProgressChanged(WebView v, int percent) {
            bar.setProgress(percent);
            bar.setVisibility(percent < 100 ? View.VISIBLE : View.GONE);
        }

        /** Links that ask for a new tab: this site's stay here, everything else opens in the browser. */
        @Override public boolean onCreateWindow(WebView v, boolean dialog, boolean tapped, Message result) {
            if (!tapped) return false;
            final WebView probe = new WebView(WebActivity.this);
            probe.setWebViewClient(new WebViewClient() {
                private boolean used;

                @Override public boolean shouldOverrideUrlLoading(WebView p, String url) {
                    if (used || url.startsWith("about:")) return used;
                    used = true;
                    if (!divert(url)) {
                        if (ours(url)) web.loadUrl(url);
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
        if (web.canGoBack()) web.goBack();
        else moveTaskToBack(true);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override protected void onPause() {
        CookieManager.getInstance().flush();
        web.onPause();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        web.onResume();
    }

    @Override protected void onDestroy() {
        if (waitingForFiles != null) waitingForFiles.onReceiveValue(null);
        waitingForFiles = null;
        frame.removeAllViews();
        web.destroy();
        super.onDestroy();
    }

    private int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }
}
