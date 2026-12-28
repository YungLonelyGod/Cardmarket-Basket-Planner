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
import android.text.TextUtils;
import android.util.AtomicFile;
import android.view.Gravity;
import android.view.MotionEvent;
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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Two views: the planner (a bundled page) and Cardmarket (the real site, in browser tabs). Pages the person opens there are read into the planner. */
public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net"; // reserved by Google for in-app pages
    private static final String PLANNER = "https://" + HOST + "/index.html";
    private static final String MARKET = "https://www.cardmarket.com/en/Magic/Wants";
    private static final String BASKET = "https://www.cardmarket.com/en/Magic/ShoppingCart";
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

    private static final int LIVE = 6; // pages kept loaded; older ones reload when chosen

    /** One browser tab. Its page is only built when first shown, and may be dropped again to save memory. */
    private static class Tab {
        WebView web;
        String url;
        String title = "";
        String status = "";
        boolean loading;
        boolean read;
        boolean reading; // the buttons below belong to the page before, so they are greyed out
        int visit;
        boolean failed;
        boolean toSellers;
        boolean ask;
        boolean help;
        boolean done;
        boolean filtered;
        int retries;
        long used;
        String wantsJson;
        String nextUrl = "";
        String flipUrl = "";
        String flipLabel = "";
        String rulesUrl = "";
        String cardUrl = "";
        String cardLabel = "";
        String ukUrl = "";
        String ukLabel = "";
        String seller = "";
        JSONArray missing = new JSONArray();
        String limit = "";
        String anyUrl = "";
        String limitUrl = "";
        String limitLabel = "";
        String buy; // the seller being bought from, if this is the buying tab
        String buySent = "";
        int poll;
        String findUrl = "";
        String findLabel = "";
        String nextSeller = "";
        String nextSellerLabel = "";
        boolean toBasket;
        String swapLabel = "";
        String listPage = ""; // the last page seen of this seller's list, to come back to after looking a card up
        int listNo = 1;
        String listBack = "";
        String listBackLabel = "";
        boolean midList;
        final Set<String> tried = new HashSet<>();

        Tab(String url) {
            this.url = url;
        }

        void clearTools() {
            ask = help = done = filtered = toBasket = midList = false;
            findUrl = nextSeller = listBack = swapLabel = "";
            nextUrl = flipUrl = rulesUrl = cardUrl = ukUrl = anyUrl = limitUrl = "";
        }
    }

    private final List<Tab> tabs = new ArrayList<>();
    private Tab cur;
    private String backup;
    private WebView planner;
    private FrameLayout panes;
    private FrameLayout webs;
    private LinearLayout marketPane;
    private LinearLayout chips;
    private HorizontalScrollView chipScroll;
    private Button back;
    private Button forward;
    private Button reload;
    private Button thisList;
    private String listUrl;
    private TextView status;
    private Button pause;
    private Button help;
    private Button doneBack;
    private Button nextCard;
    private Button uk;
    private Button next;
    private Button flip;
    private Button rules;
    private volatile String filter = "";
    private volatile String limits = ""; // price limits: euros for the address, pounds to show
    private Button anyPrice;
    private Button limit;
    private Button find;
    private Button nextSeller;
    private Button basket;
    private Button listBack;
    private Button swaps;
    private Button[] tools;
    private Tab toolsFor;
    private long toolsAt;
    private Button check;
    private Button useList;
    private Button addList;
    private long recoveredAt = -3000;
    private Button plannerTab;
    private Button marketTab;
    private String reader;
    private boolean paused;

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
        chips = new LinearLayout(this);
        chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.setBackgroundColor(Color.rgb(0x10, 0x23, 0x22));
        chipScroll.addView(chips);
        marketPane.addView(chipScroll);
        webs = new FrameLayout(this);
        marketPane.addView(webs, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        marketPane.addView(statusBar());
        panes.addView(marketPane);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setBackgroundColor(getColor(R.color.mat));
        plannerTab = tab("Planner");
        marketTab = tab("Cardmarket");
        plannerTab.setOnClickListener(v -> show(false));
        marketTab.setOnClickListener(v -> show(true));
        bottom.addView(plannerTab, new LinearLayout.LayoutParams(0, dp(56), 1f));
        bottom.addView(marketTab, new LinearLayout.LayoutParams(0, dp(56), 1f));
        root.addView(bottom);

        setContentView(root);
        restoreTabs();
        show(false);
        planner.loadUrl(PLANNER);
    }

    private View browserBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(getColor(R.color.mat));
        back = icon("\u2190", "Back");
        back.setOnClickListener(v -> {
            if (cur.web != null && cur.web.canGoBack()) cur.web.goBack();
        });
        forward = icon("\u2192", "Forward");
        forward.setOnClickListener(v -> {
            if (cur.web != null && cur.web.canGoForward()) cur.web.goForward();
        });
        reload = icon("\u21BB", "Refresh");
        reload.setOnClickListener(v -> {
            if (cur.web == null) return;
            if (cur.loading) cur.web.stopLoading();
            else if (cur.failed || cur.web.getUrl() == null) cur.web.loadUrl(cur.url);
            else cur.web.reload();
        });
        listUrl = getPreferences(MODE_PRIVATE).getString("list", null);
        thisList = tab("This list");
        thisList.setContentDescription("Back to this wants list's sellers");
        thisList.setOnClickListener(v -> toList());
        Button wants = tab("All lists");
        wants.setContentDescription("All wants lists");
        wants.setOnClickListener(v -> toAllLists());
        for (Button b : new Button[] {back, forward, reload}) {
            bar.addView(b, new LinearLayout.LayoutParams(0, dp(48), 1f));
        }
        bar.addView(thisList, new LinearLayout.LayoutParams(0, dp(48), 1.9f));
        bar.addView(wants, new LinearLayout.LayoutParams(0, dp(48), 1.7f));
        return bar;
    }

    /** The list stays open in its own tab, so this keeps its place. It only loads if that tab was closed. */
    private void toList() {
        if (listUrl == null) return;
        String path = path(listUrl);
        for (Tab t : tabs) {
            if (path.equals(path(t.url))) {
                select(t);
                return;
            }
        }
        Tab t = add(listUrl);
        t.toSellers = true;
        select(t);
    }

    private void toAllLists() {
        for (Tab t : tabs) {
            if (path(t.url).matches("(?i).*/wants/?")) {
                select(t);
                return;
            }
        }
        select(add(MARKET));
    }

    private Tab add(String url) {
        Tab t = new Tab(url);
        t.title = name(url, null);
        int at = cur == null ? tabs.size() : tabs.indexOf(cur) + 1;
        while (at < tabs.size() && at > 0 && isSeller(tabs.get(at).url)) at++;
        tabs.add(at, t);
        return t;
    }

    /** Opens a page in its own tab, or goes to the tab that already has that seller. Card pages share one tab. */
    private void open(String url, boolean front) {
        String path = path(url);
        Tab found = null;
        for (Tab t : tabs) {
            if (path.equals(path(t.url)) && isSeller(url)) found = t;
            if (isCard(url) && isCard(t.url)) found = t;
        }
        if (found != null && isCard(url) && !path.equals(path(found.url))) {
            found.url = url;
            found.title = name(url, null);
            if (found.web != null) found.web.loadUrl(url);
        }
        if (found != null && found.buy != null && isSeller(url)) { // opened to look at, not to buy from
            found.buy = null;
            found.url = url;
            if (found.web != null) found.web.loadUrl(url);
        }
        Tab t = found != null ? found : add(url);
        if (front) {
            select(t);
        } else {
            build(t);
            drawChips();
        }
    }

    private void select(Tab t) {
        cur = t;
        build(t);
        for (Tab x : tabs) if (x.web != null) x.web.setVisibility(x == t ? View.VISIBLE : View.GONE);
        drawChips();
        render();
        if (t.buy != null && !t.loading) poll(t, t.visit, ++t.poll);
    }

    /** Makes the tab's page if it has none, and drops the one used longest ago if too many are loaded. */
    private void build(Tab t) {
        t.used = SystemClock.elapsedRealtime();
        if (t.web == null) {
            t.web = new WebView(this);
            setUpMarket(t);
            t.web.setVisibility(t == cur ? View.VISIBLE : View.GONE);
            webs.addView(t.web);
            if (!t.failed) t.web.loadUrl(t.url);
        }
        int live = 0;
        Tab oldest = null;
        for (Tab x : tabs) {
            if (x.web == null) continue;
            live++;
            boolean list = listUrl != null && path(listUrl).equals(path(x.url));
            if (x != t && x != cur && !list && !x.loading && (oldest == null || x.used < oldest.used)) oldest = x;
        }
        if (live > LIVE && oldest != null) drop(oldest);
    }

    private void drop(Tab t) {
        if (t.web == null) return;
        webs.removeView(t.web);
        t.web.destroy();
        t.web = null;
        t.loading = false;
    }

    private void close(Tab t) {
        int at = tabs.indexOf(t);
        drop(t);
        tabs.remove(t);
        if (tabs.isEmpty()) {
            select(add(MARKET));
        } else if (t == cur) {
            select(tabs.get(Math.max(0, at - 1)));
        } else {
            drawChips();
        }
    }

    private void drawChips() {
        chips.removeAllViews();
        View on = null;
        for (Tab t : tabs) {
            LinearLayout chip = new LinearLayout(this);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setBackgroundColor(t == cur ? getColor(R.color.mat) : Color.TRANSPARENT);
            Button label = tab((t.done ? "\u2713 " : "") + t.title);
            label.setTextSize(15);
            label.setSingleLine(true);
            label.setMaxWidth(dp(170));
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setMinWidth(0);
            label.setMinimumWidth(0);
            label.setPadding(dp(14), 0, dp(2), 0);
            mark(label, t == cur);
            label.setOnClickListener(v -> select(t));
            Button x = icon("\u00D7", "Close " + t.title);
            x.setMinWidth(0);
            x.setMinimumWidth(0);
            x.setOnClickListener(v -> close(t));
            chip.addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));
            chip.addView(x, new LinearLayout.LayoutParams(dp(40), dp(44)));
            chips.addView(chip);
            if (t == cur) on = chip;
        }
        View shown = on;
        if (shown != null) chipScroll.post(() -> chipScroll.smoothScrollTo(Math.max(0, shown.getLeft() - dp(60)), 0));
        saveTabs();
    }

    private void saveTabs() {
        JSONArray all = new JSONArray();
        for (Tab t : tabs) all.put(new JSONArray().put(t.url).put(t.title).put(t.buy == null ? "" : t.buy));
        getPreferences(MODE_PRIVATE).edit().putString("tabs", all.toString()).putInt("cur", tabs.indexOf(cur)).apply();
    }

    private void restoreTabs() {
        try {
            JSONArray all = new JSONArray(getPreferences(MODE_PRIVATE).getString("tabs", "[]"));
            for (int i = 0; i < all.length(); i++) {
                JSONArray one = all.optJSONArray(i);
                if (one == null || !isMarket(Uri.parse(one.optString(0)))) continue;
                Tab t = new Tab(one.optString(0));
                t.title = one.optString(1);
                if (!one.optString(2).isEmpty()) t.buy = one.optString(2);
                tabs.add(t);
            }
        } catch (JSONException ignored) {
            // start with a fresh tab
        }
        if (tabs.isEmpty()) tabs.add(new Tab(MARKET));
        int at = getPreferences(MODE_PRIVATE).getInt("cur", 0);
        cur = tabs.get(at >= 0 && at < tabs.size() ? at : 0);
        for (Tab t : tabs) if (t.title.isEmpty()) t.title = name(t.url, null);
    }

    private static String path(String url) {
        String p = url == null ? null : Uri.parse(url).getPath();
        return p == null ? "" : p.replaceAll("/+$", "");
    }

    private static boolean isSeller(String url) {
        return path(url).matches("(?i).*/users/[^/]+/offers/singles");
    }

    private static boolean isCard(String url) {
        return path(url).matches("(?i).*/(cards|products/singles/[^/]+)/[^/]+");
    }

    private static boolean isList(String url) {
        return path(url).matches("(?i).*/wants/\\d+");
    }

    /** What a tab is called: the seller, the card, or the page's own title. */
    private static String name(String url, String page) {
        String p = path(url);
        String[] part = p.split("/");
        if (p.matches("(?i).*/users/[^/]+.*")) {
            for (int i = 0; i + 1 < part.length; i++) if (part[i].equalsIgnoreCase("users")) return part[i + 1];
        }
        if (isCard(url)) return part[part.length - 1].replace('-', ' ');
        if (p.matches("(?i).*/shoppingcart.*")) return "Basket";
        if (p.matches("(?i).*/shoppingwizard.*")) return "Wizard";
        if (p.matches("(?i).*/wants")) return "All lists";
        if (page != null && !page.isEmpty() && !page.startsWith("http") && !page.startsWith("Just a moment")) {
            String t = page.split("\\|")[0].trim();
            if (!t.isEmpty()) return t;
        }
        return isList(url) ? "Wants list" : "Cardmarket";
    }

    private Button icon(String glyph, String label) {
        Button b = tab(glyph);
        b.setTextSize(22);
        b.setPadding(0, 0, 0, 0);
        b.setContentDescription(label);
        return b;
    }

    /** Shows the current tab's state in the bars above and below it. */
    private void render() {
        boolean b = cur.web != null && cur.web.canGoBack();
        boolean f = cur.web != null && cur.web.canGoForward();
        back.setEnabled(b);
        back.setAlpha(b ? 1f : 0.4f);
        forward.setEnabled(f);
        forward.setAlpha(f ? 1f : 0.4f);
        thisList.setEnabled(listUrl != null);
        thisList.setAlpha(listUrl != null ? 1f : 0.4f);
        reload.setText(cur.loading ? "\u2715" : "\u21BB");
        reload.setContentDescription(cur.loading ? "Stop" : "Refresh");

        status.setText(cur.status);
        boolean busy = cur.loading || cur.reading;
        for (Button b0 : tools) {
            b0.setEnabled(!busy);
            b0.setAlpha(busy ? 0.4f : 1f);
        }
        if (busy) { // keep the buttons where they are until the new page's are ready
            if (toolsFor != cur) for (Button b0 : tools) visible(b0, false);
            toolsFor = cur;
            toolsAt = 0;
            return;
        }
        toolsFor = cur;
        if (toolsAt == 0) toolsAt = SystemClock.elapsedRealtime();
        flip.setText(cur.flipLabel);
        rules.setText(cur.filtered ? "No filters" : "Use my rules");
        nextCard.setText(cur.cardLabel);
        limit.setText(cur.limitLabel);
        find.setText(cur.findLabel);
        listBack.setText(cur.listBackLabel);
        swaps.setText(cur.swapLabel);
        nextSeller.setText(cur.nextSellerLabel);
        uk.setText(cur.ukLabel);
        help.setText("Copy details");
        int left = 0;
        for (int i = 0; i < cur.missing.length(); i++) if (!cur.tried.contains(cur.missing.optString(i))) left++;
        check.setText("Check missing (" + left + ")");
        visible(useList, cur.ask);
        visible(addList, cur.ask);
        visible(doneBack, cur.done && cur.buy == null);
        visible(nextCard, !cur.cardUrl.isEmpty());
        visible(uk, !cur.ukUrl.isEmpty());
        visible(next, !cur.nextUrl.isEmpty());
        visible(flip, !cur.flipUrl.isEmpty());
        visible(rules, !cur.rulesUrl.isEmpty());
        visible(anyPrice, !cur.anyUrl.isEmpty());
        visible(limit, !cur.limitUrl.isEmpty());
        visible(find, !cur.findUrl.isEmpty());
        visible(listBack, !cur.listBack.isEmpty());
        visible(swaps, !cur.swapLabel.isEmpty());
        visible(nextSeller, !cur.nextSeller.isEmpty());
        nextSeller.setTextColor(cur.done ? getColor(R.color.hot) : Color.WHITE);
        visible(basket, cur.toBasket);
        visible(check, cur.buy == null && left > 0 && isSeller(cur.url) && !cur.midList);
        visible(help, cur.help);
    }

    private static void visible(View v, boolean on) {
        v.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    private void say(Tab t, String text) {
        t.status = text;
        t.reading = false;
        if (t == cur) render();
    }

    private View statusBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundColor(Color.rgb(0x10, 0x23, 0x22));
        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setTextSize(15);
        status.setPadding(dp(16), dp(10), dp(8), dp(2));
        LinearLayout top = new LinearLayout(this);
        top.addView(status, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(top);

        LinearLayout row = new LinearLayout(this) {
            @Override
            public boolean onInterceptTouchEvent(MotionEvent e) {
                // buttons that have only just appeared could catch a tap meant for another one
                return SystemClock.elapsedRealtime() - toolsAt < 400;
            }
        };
        row.setPadding(dp(4), 0, dp(4), 0);
        next = tab("Next page");
        next.setTextColor(getColor(R.color.hot));
        next.setOnClickListener(v -> go(cur.nextUrl));
        flip = tab("Start from Z");
        flip.setOnClickListener(v -> go(cur.flipUrl));
        rules = tab("Use my rules");
        rules.setOnClickListener(v -> go(cur.rulesUrl));
        anyPrice = tab("Any price");
        anyPrice.setTextColor(getColor(R.color.hot));
        anyPrice.setOnClickListener(v -> go(cur.anyUrl));
        limit = tab("Limit prices");
        limit.setOnClickListener(v -> {
            String url = cur.limitUrl;
            // remembered for the next sellers too
            planner.evaluateJavascript("window.plannerWhole(" + url.contains("maxPrice=") + ")", null);
            go(url);
        });
        find = tab("Find");
        find.setTextColor(getColor(R.color.hot));
        find.setOnClickListener(v -> go(cur.findUrl));
        nextSeller = tab("Next seller");
        nextSeller.setOnClickListener(v -> startBuying(cur.nextSeller));
        basket = tab("Open basket");
        basket.setTextColor(getColor(R.color.hot));
        basket.setOnClickListener(v -> openBasket());
        doneBack = tab("Close, back to list");
        doneBack.setTextColor(getColor(R.color.hot));
        doneBack.setOnClickListener(v -> {
            Tab old = cur;
            toList();
            if (cur != old) close(old);
        });
        nextCard = tab("Next card");
        nextCard.setTextColor(getColor(R.color.hot));
        nextCard.setOnClickListener(v -> go(cur.cardUrl));
        uk = tab("UK sellers only");
        uk.setOnClickListener(v -> go(cur.ukUrl));
        check = tab("Check missing");
        check.setOnClickListener(v -> checkMissing());
        help = tab("Copy details");
        help.setOnClickListener(v -> {
            if (cur.web == null) return;
            cur.web.evaluateJavascript(DETAILS, value -> {
                copy(unquote(value));
                help.setText("Copied");
            });
        });
        pause = tab("Pause");
        pause.setOnClickListener(v -> {
            paused = !paused;
            pause.setText(paused ? "Resume" : "Pause");
            if (cur.web != null) collect(cur);
        });
        useList = tab("Use this list");
        useList.setTextColor(getColor(R.color.hot));
        useList.setOnClickListener(v -> sendWants(cur, "use"));
        addList = tab("Add to my list");
        addList.setOnClickListener(v -> sendWants(cur, "add"));
        swaps = tab("Cheaper options");
        swaps.setTextColor(getColor(R.color.hot));
        swaps.setOnClickListener(v -> {
            show(false);
            planner.evaluateJavascript("window.plannerSwaps()", null);
        });
        listBack = tab("Back to list");
        listBack.setTextColor(getColor(R.color.hot));
        listBack.setOnClickListener(v -> go(cur.listBack));
        tools = new Button[] {useList, addList, swaps, next, check, listBack, anyPrice, find, nextSeller, basket, doneBack, nextCard, limit, flip, uk, rules, help};
        for (Button b : tools) row.addView(b);
        pause.setTextSize(14); // kept apart from the rest, so it never moves
        top.addView(pause, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));
        HorizontalScrollView scroller = new HorizontalScrollView(this);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.addView(row);
        bar.addView(scroller);
        return bar;
    }

    /** Only ever follows a tap, and only to Cardmarket. */
    private void go(String url) {
        if (url == null || url.isEmpty() || cur.web == null || !isMarket(Uri.parse(url))) return;
        say(cur, "Opening…");
        read(cur);
        render();
        cur.web.loadUrl(url);
    }

    /** Opens a seller from the plan in the one buying tab. Adding cards is left to the person. */
    private void startBuying(String seller) {
        planner.evaluateJavascript("window.plannerBuy(" + JSONObject.quote(seller) + ")", value -> {
            JSONObject o = object(unquote(value));
            String url = o == null ? "" : o.optString("url");
            if (!isMarket(Uri.parse(url))) return;
            Tab t = null;
            for (Tab x : tabs) if (x.buy != null) t = x;
            if (t == null) t = add(url);
            t.buy = o.optString("seller");
            t.url = url;
            t.title = t.buy;
            t.failed = false;
            t.clearTools();
            t.status = "Opening…";
            t.loading = true; // the old page's cards must not be read as the new seller's
            if (t.web != null) t.web.loadUrl(url);
            cur = t;
            show(true);
        });
    }

    private void openBasket() {
        for (Tab t : tabs) {
            if (path(t.url).equalsIgnoreCase(path(BASKET))) {
                if (t.web != null) t.web.loadUrl(BASKET); // what was in it has changed
                select(t);
                return;
            }
        }
        select(add(BASKET));
    }

    /** Marks the copies to buy on the open seller's page. */
    private void mark(Tab t, String url) {
        planner.evaluateJavascript("window.plannerBuy(" + JSONObject.quote(t.buy) + ")", value -> {
            if (t.web == null || t.buy == null || !url.equals(t.web.getUrl())) return;
            JSONObject o = object(unquote(value));
            if (o == null) { // buying was started over
                t.buy = null;
                collect(t);
                return;
            }
            t.web.evaluateJavascript(o.optString("script"), done -> {
                t.buySent = "";
                if (!"\"ok\"".equals(done)) say(t, "Couldn’t mark the cards on this page. The Planner tab lists what to buy.");
                poll(t, t.visit, ++t.poll);
            });
        });
    }

    /** While the buying tab is on screen, notices which cards the person has added. Loads nothing. */
    private void poll(Tab t, int visit, int turn) {
        if (t.web == null || t.buy == null || t != cur || visit != t.visit || turn != t.poll
                || marketPane.getVisibility() != View.VISIBLE) return;
        t.web.evaluateJavascript("window.__bpBuy?window.__bpBuy():null", found -> {
            if (t.web == null || t.buy == null || visit != t.visit || turn != t.poll) return;
            if (found != null && !"null".equals(found) && !found.equals(t.buySent)) {
                t.buySent = found;
                planner.evaluateJavascript("window.plannerBought(" + JSONObject.quote(t.buy) + "," + literal(found) + ")",
                        value -> bought(t, visit, object(unquote(value))));
            }
            t.web.postDelayed(() -> poll(t, visit, turn), 800);
        });
    }

    private void bought(Tab t, int visit, JSONObject o) {
        if (o == null) t.reading = false;
        if (o == null || t.web == null || t.buy == null || visit != t.visit) return;
        boolean was = t.done;
        t.done = o.optBoolean("done");
        t.nextUrl = o.optString("page");
        JSONArray f = o.optJSONArray("find");
        t.findLabel = f == null ? "" : f.optString(0);
        t.findUrl = f == null ? "" : f.optString(1);
        t.nextSeller = o.optString("next");
        t.nextSellerLabel = "Next seller (" + o.optInt("left") + " left)";
        t.toBasket = o.optBoolean("basket");
        say(t, o.optString("text"));
        if (was != t.done) drawChips();
    }

    /** evaluateJavascript hands back JSON, which is safe to pass on as a literal. */
    private static String literal(String json) {
        return json == null ? "null" : json.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
    }

    /** Greys the buttons until the page has been read, but never for good. */
    private void read(Tab t) {
        t.reading = true;
        int visit = t.visit;
        status.postDelayed(() -> {
            if (!t.reading || visit != t.visit) return;
            t.reading = false;
            if (t == cur) render();
        }, 8000);
    }

    private void checkMissing() {
        String card = null;
        for (int i = 0; i < cur.missing.length() && card == null; i++) {
            String c = cur.missing.optString(i);
            if (!c.isEmpty() && !cur.tried.contains(c)) card = c;
        }
        if (card == null || cur.seller.isEmpty()) return;
        cur.tried.add(card);
        String kept = filter.replaceAll("&?maxPrice=[\\d.]+", ""); // the card's own limit instead
        JSONArray cap = limitsNow().optJSONObject("cards") == null ? null : limitsNow().optJSONObject("cards").optJSONArray(card);
        boolean capped = cap != null && cap.optString(0).matches("\\d+\\.\\d\\d");
        cur.limit = capped ? cap.optString(1) : "";
        go("https://www.cardmarket.com/en/Magic/Users/" + Uri.encode(cur.seller)
                + "/Offers/Singles?" + (kept.isEmpty() ? "" : kept + "&") + (capped ? "maxPrice=" + cap.optString(0) + "&" : "") + "sortBy=price_asc&name=" + Uri.encode(card));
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
        if (cardmarket) select(cur);
    }

    private void mark(Button b, boolean on) {
        b.setTextColor(on ? getColor(R.color.hot) : Color.WHITE);
        b.setTypeface(Typeface.DEFAULT, on ? Typeface.BOLD : Typeface.NORMAL);
        b.setSelected(on);
    }

    /**
     * A web page can crash the process that draws it, and every tab shares that process.
     * Android calls this once per page, so the first call rebuilds them all and the rest find nothing to do.
     */
    private void recover() {
        long now = SystemClock.elapsedRealtime();
        if (now - recoveredAt < 3000) return;
        recoveredAt = now;
        boolean shown = marketPane.getVisibility() == View.VISIBLE;
        panes.removeView(planner);
        planner.destroy();
        reader = null;
        for (Tab t : tabs) {
            drop(t);
            t.clearTools();
        }
        planner = new WebView(this);
        setUpPlanner();
        panes.addView(planner, 0);
        planner.loadUrl(PLANNER); // the lists are saved, so nothing is lost
        cur.failed = true; // don't reopen the page that crashed until asked
        cur.status = "Cardmarket crashed. Tap refresh to reopen the page.";
        show(shown);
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
                if (isMarket(url)) {
                    open(url.toString(), true);
                    show(true);
                } else {
                    openOutside(url);
                }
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
    private void setUpMarket(Tab t) {
        WebSettings s = t.web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        CookieManager.getInstance().setAcceptThirdPartyCookies(t.web, true);
        t.web.setOnLongClickListener(v -> {
            WebView.HitTestResult hit = t.web.getHitTestResult();
            if (hit.getType() != WebView.HitTestResult.SRC_ANCHOR_TYPE || hit.getExtra() == null) return false;
            Uri link = Uri.parse(hit.getExtra());
            if (!isMarket(link)) return false;
            String sorted = sellerList(link);
            open(sorted == null ? link.toString() : sorted, false);
            Toast.makeText(this, "Opened in a tab behind", Toast.LENGTH_SHORT).show();
            return true;
        });
        t.web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (!request.isForMainFrame()) return false;
                Uri link = request.getUrl();
                if (!isMarket(link)) {
                    openOutside(link);
                    return true;
                }
                if (request.isRedirect()) return false;
                String sorted = sellerList(link);
                String url = sorted == null ? link.toString() : sorted;
                if (request.hasGesture() && ownTab(view.getUrl(), url)) {
                    open(url, true);
                    return true;
                }
                if (sorted == null) return false;
                view.loadUrl(sorted);
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                if (view != t.web) return;
                t.loading = true;
                t.failed = t.read = false;
                t.visit++;
                if (isMarket(Uri.parse(url))) t.url = url;
                t.clearTools();
                t.title = name(url, null);
                say(t, "Loading…");
                drawChips();
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                if (t == cur) render();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) t.failed = true;
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                recover();
                return true;
            }

            @Override
            public void onPageCommitVisible(WebView view, String url) {
                if (view == t.web && (isSeller(url) || isCard(url))) early(t, view, t.visit, 60);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (view != t.web) return;
                t.loading = false;
                t.retries = 0;
                if (t.read && !t.failed && !t.help) {
                    if (t == cur) render();
                    return;
                }
                if (t.failed) {
                    t.toSellers = false;
                    t.clearTools();
                    say(t, "That page didn’t load. Tap refresh to try again.");
                    return;
                }
                t.title = name(url, view.getTitle());
                read(t);
                rememberList(url);
                drawChips();
                if (t == cur) render();
                if (t.toSellers) {
                    t.toSellers = false;
                    view.postDelayed(() -> view.evaluateJavascript(TO_SELLERS, null), 300);
                }
                again(t, view, 400);
            }
        });
    }

    /** The wants list and wizard results stay open: anything tapped there that leads elsewhere gets its own tab. */
    private static boolean ownTab(String from, String to) {
        String a = path(from);
        String b = path(to);
        if (b.toLowerCase(Locale.ROOT).contains("/login") || a.equals(b)) return false;
        if (isList(from)) return !b.startsWith(a + "/") && !b.matches("(?i).*/wants");
        return a.matches("(?i).*/(shoppingwizard/results/.+|shoppingcart)") && (isSeller(to) || isCard(to) || b.matches("(?i).*/users/.+"));
    }

    /** Reads the cards as soon as they are all there, without waiting for pictures and adverts. */
    private void early(Tab t, WebView view, int visit, int tries) {
        view.postDelayed(() -> {
            if (view != t.web || visit != t.visit || !t.loading || t.failed || tries == 0) return;
            String title = view.getTitle();
            if (title != null && title.startsWith("Just a moment")) return; // read once the check is over
            view.evaluateJavascript("document.readyState", state -> {
                if (view != t.web || visit != t.visit || !t.loading || t.failed) return;
                if (state == null || state.contains("loading")) {
                    early(t, view, visit, tries - 1);
                    return;
                }
                t.loading = false;
                t.read = true;
                t.title = name(view.getUrl(), view.getTitle());
                drawChips();
                collect(t);
            });
        }, 250);
    }

    private void again(Tab t, WebView view, int delay) {
        view.postDelayed(() -> {
            if (!t.loading && view == t.web) collect(t);
        }, delay);
    }

    /** Reads the tab's page, if it is one the planner can use, and hands it over. Works for tabs opened behind too. */
    private void collect(Tab t) {
        t.clearTools();
        read(t);
        String url = t.web.getUrl();
        if (paused && t.buy == null) {
            say(t, "Paused. Pages are not being added.");
            return;
        }
        String title = t.web.getTitle();
        if (title != null && title.startsWith("Just a moment")) {
            say(t, "Cardmarket is checking your browser. Finish its check to go on.");
            return;
        }
        if (t.buy != null && isSeller(url) && name(url, null).equalsIgnoreCase(t.buy)) {
            mark(t, url);
            return;
        }
        String low = path(url).toLowerCase(Locale.ROOT);
        boolean slow = low.matches(".*/shoppingwizard/results/.+");
        boolean many = slow || low.endsWith("/shoppingcart");
        boolean wants = isList(url);
        if (reader == null || !(many || wants || isSeller(url) || isCard(url))) {
            say(t, low.contains("shoppingwizard") ? "Run the wizard, or open one of your past results, to compare it with your plan."
                    : "Open one of your wants lists to copy its cards to the planner.");
            return;
        }
        t.web.evaluateJavascript(reader, found -> {
            String json = literal(found);
            if (wants) {
                t.wantsJson = json;
                sendWants(t, "ask");
                return;
            }
            planner.evaluateJavascript("window.plannerCollect(" + json + ")",
                    value -> report(t, url, many, slow, object(found), object(unquote(value))));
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
                && url.getQueryParameter("condition") == null && url.getQueryParameter("isFoil") == null
                && url.getQueryParameter("maxPrice") == null;
        if (sorted && !addRules) return null;
        return url.buildUpon().encodedQuery((addRules ? filter + "&" : "") + (sorted ? "" : "sortBy=name_asc&")
                + url.getEncodedQuery()).build().toString();
    }

    private JSONObject limitsNow() {
        JSONObject o = object(limits);
        return o == null ? new JSONObject() : o;
    }

    private static String withoutLimit(String url) {
        return url.replaceAll("([?&])maxPrice=[^&#]*&?", "$1").replaceAll("[?&]$", "");
    }

    private static String firstPage(String url) {
        return url.replaceAll("([?&])site=\\d+&?", "$1").replaceAll("[?&]$", "");
    }

    private void rememberList(String url) {
        Uri u = Uri.parse(url);
        String path = u.getPath();
        if (!isMarket(u) || path == null || !path.matches("(?i).*/wants/\\d+/?") || url.equals(listUrl)) return;
        listUrl = url;
        getPreferences(MODE_PRIVATE).edit().putString("list", url).apply();
    }

    private void sendWants(Tab t, String mode) {
        planner.evaluateJavascript("window.plannerWants(" + t.wantsJson + ",'" + mode + "')", value -> {
            JSONObject result = object(unquote(value));
            String text = result == null ? "" : result.optString("text");
            t.ask = result != null && result.optBoolean("ask");
            t.help = text.isEmpty();
            say(t, text.isEmpty() ? "Couldn’t read this wants list. Tap Copy details."
                    : t.ask ? text : text + " Tap the blue number beside a seller.");
        });
    }

    private void report(Tab t, String url, boolean many, boolean slow, JSONObject page, JSONObject result) {
        if (t.web == null) return;
        if (!url.equals(t.web.getUrl())) { // moved on already
            t.reading = false;
            return;
        }
        boolean ok = result != null && !result.optString("text").isEmpty();
        if (many) {
            if (ok) {
                t.swapLabel = result.optString("swaps");
                say(t, result.optString("text") + (t.swapLabel.isEmpty() ? " See the Planner tab." : ""));
            } else if (t.retries++ < (slow ? 6 : 2)) {
                say(t, slow ? "Waiting for the wizard’s results…" : "Reading your basket…");
                again(t, t.web, 2500); // the results can arrive after the page
            } else {
                t.help = true;
                say(t, "Nothing read from this page. If it shows cards, tap Copy details.");
            }
            return;
        }
        if (isCard(url)) {
            JSONArray other = page == null ? null : page.optJSONArray("uk");
            t.ukUrl = other == null ? "" : other.optString(1);
            t.ukLabel = other == null ? "" : other.optString(0);
            JSONArray card = result == null ? null : result.optJSONArray("next");
            t.cardUrl = card == null ? "" : card.optString(1);
            t.cardLabel = card == null ? "" : "Next: " + card.optString(0);
            t.help = !ok;
            say(t, ok ? result.optString("text") : "No offers read from this page.");
            return;
        }
        String search = page == null ? "" : page.optString("search");
        t.filtered = page != null && page.optBoolean("filtered");
        String text;
        if (ok) {
            String name = result.optString("seller");
            if (!name.equals(t.seller)) t.tried.clear();
            t.seller = name;
            JSONArray missing = result.optJSONArray("missing");
            t.missing = missing == null ? new JSONArray() : missing;
            t.done = result.optBoolean("done");
            text = "Added. " + result.optString("text");
        } else if (!search.isEmpty()) {
            boolean limited = !t.limit.isEmpty() && Uri.parse(url).getQueryParameter("maxPrice") != null;
            text = t.seller + " has no copies of " + search + (limited ? " up to " + t.limit : "") + (t.filtered ? " that fit your rules." : ".");
            if (limited) {
                t.anyUrl = withoutLimit(url);
                text += " Tap Any price to look for dearer ones.";
            }
        } else if (t.filtered) {
            t.done = true;
            text = "Nothing from this seller fits your rules.";
        } else {
            t.help = true;
            text = "Couldn’t read any cards on this page.";
        }
        if (!search.isEmpty() && !t.done) {
            int left = 0;
            for (int i = 0; i < t.missing.length(); i++) if (!t.tried.contains(t.missing.optString(i))) left++;
            if (left == 0) {
                t.done = true;
                text += " That was the last one to check.";
            }
        }
        boolean listed = Uri.parse(url).getQueryParameter("idWantslist") != null;
        if (search.isEmpty() && listed) {
            JSONArray at = page == null ? null : page.optJSONArray("page");
            t.listPage = url;
            t.listNo = at == null ? 1 : at.optInt(0, 1);
            t.midList = page != null && !page.optString("next").isEmpty();
        } else if (path(url).equalsIgnoreCase(path(t.listPage))) {
            t.listBack = t.listPage;
            t.listBackLabel = "Back to page " + t.listNo;
        } else if (listUrl != null) { // the whole shop, with no list page to go back to
            String id = path(listUrl).replaceAll(".*/", "");
            String mine = "https://www.cardmarket.com" + Uri.encode(path(url), "/") + "?idWantslist=" + id;
            String sorted = sellerList(Uri.parse(mine));
            t.listBack = sorted == null ? mine : sorted;
            t.listBackLabel = "Only my list";
        }
        if (page != null && search.isEmpty()) {
            t.nextUrl = page.optString("next");
            JSONArray other = page.optJSONArray("flip");
            t.flipUrl = other == null ? "" : other.optString(1);
            t.flipLabel = other == null ? "" : other.optString(0);
            String plain = t.filtered ? null : sellerList(Uri.parse(url));
            boolean on = Uri.parse(url).getQueryParameter("maxPrice") != null;
            JSONArray whole = limitsNow().optJSONArray("page");
            if (Uri.parse(url).getQueryParameter("idWantslist") != null && (on || whole != null && !(result != null && result.optBoolean("done") && t.nextUrl.isEmpty()))) {
                String bare = firstPage(withoutLimit(url));
                t.limitUrl = on ? bare : bare.replaceFirst("\\?", "?maxPrice=" + whole.optString(0) + "&");
                t.limitLabel = on ? "Remove price limit" : "Limit to " + whole.optString(1);
            }
            t.rulesUrl = t.filtered ? page.optString("nofilter") : plain == null || filter.isEmpty() ? "" : firstPage(plain);
        }
        say(t, text);
        if (t.done) drawChips();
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
            if (cur.web != null && cur.web.canGoBack()) cur.web.goBack();
            else if (listUrl != null && !isList(cur.url) && tabs.size() > 1) toList();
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

        /** Starts, or goes on with, buying the plan at one seller. */
        @JavascriptInterface
        public void buy(String seller) {
            runOnUiThread(() -> startBuying(seller));
        }

        /** The planner's rules as Cardmarket filter settings, or nothing. */
        @JavascriptInterface
        public void filter(String query) {
            filter = query != null && query.matches("(idLanguages=\\d+|condition=[1-7]|isFoil=[YN]|maxPrice=[\\d.]+|&)*") ? query : "";
        }

        @JavascriptInterface
        public void limits(String json) {
            limits = json == null ? "" : json;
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
