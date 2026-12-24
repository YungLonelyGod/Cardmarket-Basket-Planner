package io.github.yunglonelygod.basketplanner;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.AtomicFile;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/** Two tabs: the planner (a bundled page) and Cardmarket (the real site). Seller pages the person opens are read into the planner. */
public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net"; // reserved by Google for in-app pages
    private static final String PLANNER = "https://" + HOST + "/index.html";
    private static final String MARKET = "https://www.cardmarket.com/en/Magic/Wants";
    private static final String DETAILS =
            "(function(){function up(e,m){for(var i=0;i<7&&e&&e.parentElement&&e.outerHTML.length<m;i++)e=e.parentElement;"
            + "return e?e.outerHTML.slice(0,7000):'none'}"
            + "var w=/\\/wants\\/\\d+/i.test(location.pathname),b=document.querySelectorAll('input[type=checkbox]');"
            + "var e=w&&b.length?b[Math.min(2,b.length-1)]:document.querySelector('a[href*=\"/Products/Singles/\"]')"
            + "||document.querySelector('main')||document.body;"
            + "var h=document.querySelector('h1');return 'CMHELP '+location.pathname+'\\n'"
            + "+(h?h.outerHTML:'no h1').slice(0,1500)+'\\n'+up(e,w?1500:4000)"
            + "+(w?'\\n'+up(document.querySelector('a[href*=\"/Offers/Singles\"]'),800):'')})()";

    /** Brings the wants list's "Sellers with the Most Cards" table to the top, below Cardmarket's fixed header. */
    private static final String TO_SELLERS =
            "(function(){var h=[].filter.call(document.querySelectorAll('h1,h2,h3,h4,h5'),"
            + "function(e){return /sellers with the most/i.test(e.textContent)&&e.getClientRects().length})[0];"
            + "if(h)window.scrollTo(0,h.getBoundingClientRect().top+window.pageYOffset-150)})()";

    private static final int SAVE_BACKUP = 1;
    private static final int OPEN_BACKUP = 2;

    private String backup;
    private WebView planner;
    private WebView market;
    private FrameLayout panes;
    private LinearLayout marketPane;
    private Button back;
    private Button forward;
    private Button reload;
    private Button thisList;
    private String listUrl;
    private boolean toSellers;
    private String lastUrl = MARKET;
    private boolean loading;
    private boolean failed;
    private TextView status;
    private Button pause;
    private Button help;
    private Button next;
    private Button flip;
    private Button rules;
    private String rulesUrl = "";
    private volatile String filter = "";
    private Button check;
    private Button useList;
    private Button addList;
    private String wantsJson;
    private String nextUrl = "";
    private String flipUrl = "";
    private String seller = "";
    private JSONArray missing = new JSONArray();
    private final Set<String> tried = new HashSet<>();
    private int retries;
    private long recoveredAt = -3000;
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
        panes = new FrameLayout(this);
        root.addView(panes, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        planner = new WebView(this);
        setUpPlanner();
        panes.addView(planner);

        marketPane = new LinearLayout(this);
        marketPane.setOrientation(LinearLayout.VERTICAL);
        marketPane.addView(browserBar());
        addMarket();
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

    /** Goes between the browser buttons and the status bar. */
    private void addMarket() {
        market = new WebView(this);
        setUpMarket();
        marketPane.addView(market, 1, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private View browserBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(getColor(R.color.mat));
        back = icon("\u2190", "Back");
        back.setOnClickListener(v -> {
            if (market.canGoBack()) market.goBack();
        });
        forward = icon("\u2192", "Forward");
        forward.setOnClickListener(v -> {
            if (market.canGoForward()) market.goForward();
        });
        reload = icon("\u21BB", "Refresh");
        reload.setOnClickListener(v -> {
            if (loading) market.stopLoading();
            else if (failed || market.getUrl() == null) market.loadUrl(lastUrl);
            else market.reload();
        });
        listUrl = getPreferences(MODE_PRIVATE).getString("list", null);
        thisList = tab("This list");
        thisList.setContentDescription("Back to this wants list's sellers");
        thisList.setOnClickListener(v -> {
            toSellers = true;
            market.loadUrl(listUrl);
        });
        Button wants = tab("All lists");
        wants.setContentDescription("All wants lists");
        wants.setOnClickListener(v -> market.loadUrl(MARKET));
        for (Button b : new Button[] {back, forward, reload}) {
            bar.addView(b, new LinearLayout.LayoutParams(0, dp(48), 1f));
        }
        bar.addView(thisList, new LinearLayout.LayoutParams(0, dp(48), 1.9f));
        bar.addView(wants, new LinearLayout.LayoutParams(0, dp(48), 1.7f));
        browserState();
        return bar;
    }

    private Button icon(String glyph, String label) {
        Button b = tab(glyph);
        b.setTextSize(22);
        b.setPadding(0, 0, 0, 0);
        b.setContentDescription(label);
        return b;
    }

    private void browserState() {
        boolean b = market != null && market.canGoBack();
        boolean f = market != null && market.canGoForward();
        back.setEnabled(b);
        back.setAlpha(b ? 1f : 0.4f);
        forward.setEnabled(f);
        forward.setAlpha(f ? 1f : 0.4f);
        thisList.setEnabled(listUrl != null);
        thisList.setAlpha(listUrl != null ? 1f : 0.4f);
        reload.setText(loading ? "\u2715" : "\u21BB");
        reload.setContentDescription(loading ? "Stop" : "Refresh");
    }

    private View statusBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundColor(Color.rgb(0x10, 0x23, 0x22));
        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setTextSize(15);
        status.setPadding(dp(16), dp(10), dp(16), dp(2));
        bar.addView(status);

        LinearLayout row = new LinearLayout(this);
        row.setPadding(dp(4), 0, dp(4), 0);
        next = tab("Next page");
        next.setTextColor(getColor(R.color.hot));
        next.setOnClickListener(v -> go(nextUrl));
        flip = tab("Start from Z");
        flip.setOnClickListener(v -> go(flipUrl));
        rules = tab("Use my rules");
        rules.setOnClickListener(v -> go(rulesUrl));
        check = tab("Check missing");
        check.setOnClickListener(v -> checkMissing());
        help = tab("Copy details");
        help.setOnClickListener(v -> market.evaluateJavascript(DETAILS, value -> {
            copy(unquote(value));
            help.setText("Copied");
        }));
        pause = tab("Pause");
        pause.setOnClickListener(v -> {
            paused = !paused;
            pause.setText(paused ? "Resume" : "Pause");
            collect();
        });
        useList = tab("Use this list");
        useList.setTextColor(getColor(R.color.hot));
        useList.setOnClickListener(v -> sendWants("use"));
        addList = tab("Add to my list");
        addList.setOnClickListener(v -> sendWants("add"));
        for (Button b : new Button[] {useList, addList, next, flip, rules, check, help, pause}) row.addView(b);
        HorizontalScrollView scroller = new HorizontalScrollView(this);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.addView(row);
        bar.addView(scroller);
        clearTools();
        return bar;
    }

    private void clearTools() {
        nextUrl = "";
        flipUrl = "";
        rulesUrl = "";
        for (Button b : new Button[] {useList, addList, next, flip, rules, check, help}) b.setVisibility(View.GONE);
        help.setText("Copy details");
    }

    /** Only ever follows a tap, and only to Cardmarket. */
    private void go(String url) {
        if (url == null || url.isEmpty() || !isMarket(Uri.parse(url))) return;
        status.setText("Opening…");
        market.loadUrl(url);
    }

    private String nextMissing() {
        for (int i = 0; i < missing.length(); i++) {
            String card = missing.optString(i);
            if (!card.isEmpty() && !tried.contains(card)) return card;
        }
        return null;
    }

    private void checkMissing() {
        String card = nextMissing();
        if (card == null || seller.isEmpty()) return;
        tried.add(card);
        go("https://www.cardmarket.com/en/Magic/Users/" + Uri.encode(seller)
                + "/Offers/Singles?" + (filter.isEmpty() ? "" : filter + "&") + "sortBy=price_asc&name=" + Uri.encode(card));
    }

    private void showMissing() {
        int left = 0;
        for (int i = 0; i < missing.length(); i++) if (!tried.contains(missing.optString(i))) left++;
        check.setText("Check missing (" + left + ")");
        check.setVisibility(left > 0 ? View.VISIBLE : View.GONE);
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

    /**
     * A web page can crash the process that draws it, and both tabs share that process.
     * Android calls this once per tab, so the first call rebuilds both and the second finds nothing to do.
     */
    private void recover() {
        long now = SystemClock.elapsedRealtime();
        if (now - recoveredAt < 3000) return;
        recoveredAt = now;
        WebView oldPlanner = planner;
        WebView oldMarket = market;
        panes.removeView(oldPlanner);
        marketPane.removeView(oldMarket);
        oldPlanner.destroy();
        oldMarket.destroy();
        reader = null;
        loading = false;
        failed = true; // so refresh reopens the last page
        planner = new WebView(this);
        setUpPlanner();
        panes.addView(planner, 0);
        planner.loadUrl(PLANNER); // the lists are saved, so nothing is lost
        addMarket();
        clearTools();
        browserState();
        show(marketPane.getVisibility() == View.VISIBLE);
        status.setText("Cardmarket crashed. Tap refresh to reopen the page.");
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
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                recover();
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
                if (!request.isForMainFrame()) return false;
                if (isMarket(request.getUrl())) {
                    String sorted = sellerList(request.getUrl());
                    if (sorted == null || request.isRedirect()) return false;
                    view.loadUrl(sorted);
                    return true;
                }
                openOutside(request.getUrl());
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                loading = true;
                failed = false;
                if (isMarket(Uri.parse(url))) lastUrl = url;
                clearTools();
                status.setText("Loading…");
                browserState();
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                browserState();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) failed = true;
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                recover();
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                loading = false;
                retries = 0;
                if (!failed) rememberList(url);
                browserState();
                if (failed) {
                    toSellers = false;
                    clearTools();
                    status.setText("That page didn’t load. Tap refresh to try again.");
                    return;
                }
                if (toSellers) {
                    toSellers = false;
                    view.postDelayed(() -> view.evaluateJavascript(TO_SELLERS, null), 300);
                }
                view.postDelayed(() -> {
                    if (!loading && view == market) collect();
                }, 400);
            }
        });
    }

    /** Reads the page now on screen, if it is a seller's list, a wizard result or the basket, and hands it to the planner. */
    private void collect() {
        clearTools();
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
        String low = path == null ? "" : path.toLowerCase(java.util.Locale.ROOT);
        boolean basket = low.matches(".*/shoppingcart/?");
        boolean wizard = basket || low.matches(".*/shoppingwizard/results/.+");
        boolean list = low.contains("/users/") && low.contains("/offers/singles");
        boolean wants = low.matches(".*/wants/\\d+.*");
        if (reader == null || !(wizard || list || wants)) {
            status.setText(low.contains("shoppingwizard") ? "Run the wizard, or open one of your past results, to compare it with your plan."
                    : "Open one of your wants lists to copy its cards to the planner.");
            return;
        }
        market.evaluateJavascript(reader, found -> {
            // evaluateJavascript hands back JSON, which is safe to pass on as a literal
            String json = found == null ? "null" : found.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
            if (wants) {
                wantsJson = json;
                sendWants("ask");
                return;
            }
            planner.evaluateJavascript("window.plannerCollect(" + json + ")",
                    value -> report(url, wizard, object(found), object(unquote(value))));
        });
    }

    /**
     * A list filtered by a wants list is only in a sensible order, and only shown whole, when sorted by name.
     * The planner's rules go first: Cardmarket can ignore filters that come after the sort.
     */
    private String sellerList(Uri url) {
        String path = url.getPath();
        if (path == null || !path.contains("/Offers/Singles") || url.getQueryParameter("idWantslist") == null) return null;
        boolean sorted = url.getQueryParameter("sortBy") != null;
        boolean addRules = !filter.isEmpty() && url.getQueryParameter("idLanguages") == null
                && url.getQueryParameter("condition") == null && url.getQueryParameter("isFoil") == null;
        if (sorted && !addRules) return null;
        return url.buildUpon().encodedQuery((addRules ? filter + "&" : "") + (sorted ? "" : "sortBy=name_asc&")
                + url.getEncodedQuery()).build().toString();
    }

    private static String firstPage(String url) {
        return url.replaceAll("([?&])site=\\d+&?", "$1").replaceAll("[?&]$", "");
    }

    private void rememberList(String url) {
        Uri u = Uri.parse(url);
        String path = u.getPath();
        if (!isMarket(u) || path == null || !path.matches("(?i).*/wants/\\d+/?")) return;
        listUrl = url;
        getPreferences(MODE_PRIVATE).edit().putString("list", url).apply();
    }

    private void sendWants(String mode) {
        planner.evaluateJavascript("window.plannerWants(" + wantsJson + ",'" + mode + "')", value -> {
            JSONObject result = object(unquote(value));
            String text = result == null ? "" : result.optString("text");
            boolean ask = result != null && result.optBoolean("ask");
            useList.setVisibility(ask ? View.VISIBLE : View.GONE);
            addList.setVisibility(ask ? View.VISIBLE : View.GONE);
            help.setVisibility(text.isEmpty() ? View.VISIBLE : View.GONE);
            status.setText(text.isEmpty() ? "Couldn’t read this wants list. Tap Copy details."
                    : ask ? text : text + " Tap the blue number beside a seller.");
        });
    }

    private void report(String url, boolean wizard, JSONObject page, JSONObject result) {
        if (!url.equals(market.getUrl())) return; // moved on already
        boolean ok = result != null && !result.optString("text").isEmpty();
        if (wizard) {
            if (ok) {
                status.setText(result.optString("text") + " See the Planner tab.");
            } else if (retries++ < (url.toLowerCase(java.util.Locale.ROOT).contains("wizard") ? 6 : 2)) {
                status.setText(url.toLowerCase(java.util.Locale.ROOT).contains("wizard") ? "Waiting for the wizard’s results…" : "Reading your basket…");
                WebView now = market;
                now.postDelayed(() -> {
                    if (!loading && now == market) collect();
                }, 2500); // the results can arrive after the page
            } else {
                status.setText("Nothing read from this page. If it shows cards, tap Copy details.");
                help.setVisibility(View.VISIBLE);
            }
            return;
        }
        String search = page == null ? "" : page.optString("search");
        if (ok) {
            String name = result.optString("seller");
            if (!name.equals(seller)) tried.clear();
            seller = name;
            missing = result.optJSONArray("missing");
            if (missing == null) missing = new JSONArray();
            status.setText("Added. " + result.optString("text"));
        } else if (!search.isEmpty()) {
            status.setText(seller + " has no copies of " + search + (page.optBoolean("filtered") ? " that fit your rules." : "."));
        } else if (page != null && page.optBoolean("filtered")) {
            status.setText("Nothing from this seller fits your rules.");
        } else {
            status.setText("Couldn’t read any cards on this page.");
            help.setVisibility(View.VISIBLE);
        }
        if (page != null && search.isEmpty()) {
            nextUrl = page.optString("next");
            JSONArray other = page.optJSONArray("flip");
            flipUrl = other == null ? "" : other.optString(1);
            if (other != null) flip.setText(other.optString(0));
            boolean filtered = page.optBoolean("filtered");
            String plain = filtered ? null : sellerList(Uri.parse(url));
            rulesUrl = filtered ? page.optString("nofilter") : plain == null ? "" : firstPage(plain);
            rules.setText(filtered ? "No filters" : "Use my rules");
            rules.setVisibility(rulesUrl.isEmpty() || !filtered && filter.isEmpty() ? View.GONE : View.VISIBLE);
            next.setVisibility(nextUrl.isEmpty() ? View.GONE : View.VISIBLE);
            flip.setVisibility(flipUrl.isEmpty() ? View.GONE : View.VISIBLE);
        }
        showMissing();
    }

    private static JSONObject object(String json) {
        try {
            return json == null || !json.startsWith("{") ? null : new JSONObject(json);
        } catch (JSONException e) {
            return null;
        }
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

    private AtomicFile lists() {
        return new AtomicFile(new File(getFilesDir(), "lists.json"));
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16384];
        for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private void pick(Intent intent, int code) {
        try {
            startActivityForResult(intent.addCategory(Intent.CATEGORY_OPENABLE), code);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "This phone has no file picker.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        try {
            if (code == SAVE_BACKUP && backup != null) {
                try (OutputStream out = getContentResolver().openOutputStream(data.getData(), "wt")) {
                    out.write(backup.getBytes(StandardCharsets.UTF_8));
                }
                Toast.makeText(this, "Backup saved.", Toast.LENGTH_LONG).show();
            } else if (code == OPEN_BACKUP) {
                try (InputStream in = getContentResolver().openInputStream(data.getData())) {
                    planner.evaluateJavascript("window.plannerRestore(" + JSONObject.quote(readAll(in)) + ")", null);
                }
            }
        } catch (IOException | RuntimeException e) {
            Toast.makeText(this, "That file couldn’t be used.", Toast.LENGTH_LONG).show();
        }
    }

    /** Offered to the planner page only, never to Cardmarket. */
    private class Bridge {
        @JavascriptInterface
        public void openMarket() {
            runOnUiThread(() -> show(true));
        }

        /** The planner's rules as Cardmarket filter settings, or nothing. */
        @JavascriptInterface
        public void filter(String query) {
            filter = query != null && query.matches("(idLanguages=\\d+|condition=[1-7]|isFoil=[YN]|&)*") ? query : "";
        }

        @JavascriptInterface
        public synchronized String load() {
            try (FileInputStream in = lists().openRead()) {
                return readAll(in);
            } catch (IOException e) {
                return ""; // nothing saved yet
            }
        }

        @JavascriptInterface
        public synchronized void save(String json) {
            AtomicFile file = lists();
            FileOutputStream out = null;
            try {
                out = file.startWrite();
                out.write(json.getBytes(StandardCharsets.UTF_8));
                file.finishWrite(out);
            } catch (IOException e) {
                if (out != null) file.failWrite(out); // keeps the last good copy
            }
        }

        @JavascriptInterface
        public void backup(String json) {
            runOnUiThread(() -> {
                backup = json;
                pick(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json")
                        .putExtra(Intent.EXTRA_TITLE, "basket-planner-backup.json"), SAVE_BACKUP);
            });
        }

        @JavascriptInterface
        public void restore() {
            runOnUiThread(() -> pick(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"), OPEN_BACKUP));
        }

        @JavascriptInterface
        public void copy(String text) {
            runOnUiThread(() -> MainActivity.this.copy(text));
        }
    }
}
