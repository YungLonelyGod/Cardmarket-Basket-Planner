package io.github.yunglonelygod.basketplanner;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONTokener;

import java.io.IOException;

/** Two tabs: the planner (a bundled page) and Cardmarket (the real site). Seller pages the person opens are read into the planner. */
public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net"; // reserved by Google for in-app pages
    private static final String PLANNER = "https://" + HOST + "/index.html";
    private static final String MARKET = "https://www.cardmarket.com/en/Magic/Wants";
    private static final String DETAILS =
            "(function(){var e=document.querySelector('a[href*=\"/Products/Singles/\"]');"
            + "for(var i=0;i<7&&e&&e.parentElement&&e.outerHTML.length<4000;i++)e=e.parentElement;"
            + "var h=document.querySelector('h1');return 'CMHELP '+location.pathname+'\\n'"
            + "+(h?h.outerHTML:'no h1').slice(0,1500)+'\\n'+(e?e.outerHTML:'no card links').slice(0,7000)})()";

    private WebView planner;
    private WebView market;
    private LinearLayout marketPane;
    private TextView status;
    private Button pause;
    private Button help;
    private Button plannerTab;
    private Button marketTab;
    private String reader;
    private boolean paused;
    private boolean marketLoaded;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        FrameLayout panes = new FrameLayout(this);
        root.addView(panes, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        planner = new WebView(this);
        setUpPlanner();
        panes.addView(planner);

        marketPane = new LinearLayout(this);
        marketPane.setOrientation(LinearLayout.VERTICAL);
        market = new WebView(this);
        setUpMarket();
        marketPane.addView(market, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        marketPane.addView(statusBar());
        panes.addView(marketPane);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setBackgroundColor(getColor(R.color.mat));
        plannerTab = tab("Planner");
        marketTab = tab("Cardmarket");
        plannerTab.setOnClickListener(v -> show(false));
        marketTab.setOnClickListener(v -> show(true));
        tabs.addView(plannerTab, new LinearLayout.LayoutParams(0, dp(56), 1f));
        tabs.addView(marketTab, new LinearLayout.LayoutParams(0, dp(56), 1f));
        root.addView(tabs);

        setContentView(root);
        show(false);
        planner.loadUrl(PLANNER);
    }

    private View statusBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(6), dp(8), dp(6));
        bar.setBackgroundColor(Color.rgb(0x10, 0x23, 0x22));
        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setTextSize(15);
        bar.addView(status, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        help = tab("Copy details");
        help.setVisibility(View.GONE);
        help.setOnClickListener(v -> market.evaluateJavascript(DETAILS, value -> {
            copy(unquote(value));
            help.setText("Copied");
        }));
        bar.addView(help);
        pause = tab("Pause");
        pause.setOnClickListener(v -> {
            paused = !paused;
            pause.setText(paused ? "Resume" : "Pause");
            collect();
        });
        bar.addView(pause);
        return bar;
    }

    private Button tab(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.TRANSPARENT);
        return b;
    }

    private void show(boolean cardmarket) {
        planner.setVisibility(cardmarket ? View.GONE : View.VISIBLE);
        marketPane.setVisibility(cardmarket ? View.VISIBLE : View.GONE);
        mark(plannerTab, !cardmarket);
        mark(marketTab, cardmarket);
        if (cardmarket && !marketLoaded) openMarket(MARKET);
    }

    private void mark(Button b, boolean on) {
        b.setTextColor(on ? getColor(R.color.hot) : Color.WHITE);
        b.setTypeface(Typeface.DEFAULT, on ? Typeface.BOLD : Typeface.NORMAL);
        b.setSelected(on);
    }

    private void openMarket(String url) {
        marketLoaded = true;
        market.loadUrl(url);
        show(true);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setUpPlanner() {
        WebSettings s = planner.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        planner.addJavascriptInterface(new Bridge(), "AndroidApp");
        planner.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (!HOST.equals(request.getUrl().getHost())) return null;
                if ("/index.html".equals(request.getUrl().getPath())) {
                    try {
                        return new WebResourceResponse("text/html", "utf-8", getAssets().open("index.html"));
                    } catch (IOException e) {
                        throw new IllegalStateException(e);
                    }
                }
                return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, null);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri url = request.getUrl();
                if (HOST.equals(url.getHost())) return false;
                if (isMarket(url)) openMarket(url.toString());
                else openOutside(url);
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                view.evaluateJavascript("window.plannerReader()", value -> reader = unquote(value));
            }
        });
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setUpMarket() {
        WebSettings s = market.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        CookieManager.getInstance().setAcceptThirdPartyCookies(market, true);
        market.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (!request.isForMainFrame() || isMarket(request.getUrl())) return false;
                openOutside(request.getUrl());
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                view.postDelayed(MainActivity.this::collect, 400);
            }
        });
    }

    /** Reads the seller page now on screen, if it is one, and hands its listings to the planner. */
    private void collect() {
        help.setVisibility(View.GONE);
        help.setText("Copy details");
        String url = market.getUrl();
        String path = url == null ? null : Uri.parse(url).getPath();
        if (paused) {
            status.setText("Paused. Pages are not being added.");
            return;
        }
        String title = market.getTitle();
        if (title != null && title.startsWith("Just a moment")) {
            status.setText("Cardmarket is checking your browser. Finish its check to go on.");
            return;
        }
        if (reader == null || path == null || !path.contains("/Users/") || !path.contains("/Offers/Singles")) {
            status.setText("Tap the blue number beside a seller to add their cards.");
            return;
        }
        market.evaluateJavascript(reader, found -> {
            // evaluateJavascript hands back JSON, which is safe to pass on as a literal
            String json = found == null ? "null" : found.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
            planner.evaluateJavascript("window.plannerCollect(" + json + ")", value -> {
                String text = unquote(value);
                boolean ok = text != null && !text.isEmpty();
                status.setText(ok ? "Added. " + text : "Couldn’t read any cards on this page.");
                help.setVisibility(ok ? View.GONE : View.VISIBLE);
            });
        });
    }

    private static boolean isMarket(Uri url) {
        String host = url.getHost();
        return "https".equals(url.getScheme()) && host != null
                && (host.equals("cardmarket.com") || host.endsWith(".cardmarket.com"));
    }

    private void openOutside(Uri url) {
        if (!"https".equals(url.getScheme()) && !"http".equals(url.getScheme())) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, url));
        } catch (ActivityNotFoundException ignored) {
            // no browser installed
        }
    }

    private void copy(String text) {
        if (text == null) return;
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE))
                .setPrimaryClip(ClipData.newPlainText("Basket Planner", text));
    }

    private static String unquote(String json) {
        try {
            Object o = json == null ? null : new JSONTokener(json).nextValue();
            return o instanceof String ? (String) o : null;
        } catch (JSONException e) {
            return null;
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (marketPane.getVisibility() == View.VISIBLE) {
            if (market.canGoBack()) market.goBack();
            else show(false);
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onPause() {
        CookieManager.getInstance().flush(); // keep the Cardmarket sign-in
        super.onPause();
    }

    /** Offered to the planner page only, never to Cardmarket. */
    private class Bridge {
        @JavascriptInterface
        public void openMarket() {
            runOnUiThread(() -> show(true));
        }

        @JavascriptInterface
        public void copy(String text) {
            runOnUiThread(() -> MainActivity.this.copy(text));
        }
    }
}
