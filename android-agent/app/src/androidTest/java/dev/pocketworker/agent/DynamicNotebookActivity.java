package dev.pocketworker.agent;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class DynamicNotebookActivity extends Activity {
    static boolean finishNextLaunch;
    private final Handler timer = new Handler();
    private LinearLayout content;
    private TextView banner;
    private TextView status;
    private Button search;
    private FrameLayout page;
    private Button cover;
    private android.view.View media;
    private TextView publishLabel;
    private EditText draftTitle, draftBody, otherParagraph;
    private android.webkit.WebView webBody;
    private boolean proxyShowsTitle;
    private String savedParagraph;
    private int ticks;
    private int clicks;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            banner.setText("Banner " + ++ticks);
            timer.postDelayed(this, 90);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setFocusableInTouchMode(true);
        banner = label("Banner");
        banner.setOnClickListener(v -> status.setText("Wrong banner"));
        content.addView(banner);
        EditText field = new EditText(this);
        field.setContentDescription("Search field");
        field.setSingleLine(true);
        field.setShowSoftInputOnFocus(false);
        content.addView(field);
        search = searchButton();
        content.addView(search);
        status = label("Clicks 0");
        content.addView(status);
        for (int i = 0; i < 32; i++) {
            TextView row = label("Article " + i);
            row.setMinHeight(100);
            content.addView(row);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        page = new FrameLayout(this);
        page.setFitsSystemWindows(true);
        page.addView(scroll);
        setContentView(page);
        tick.run();
    }

    private Button searchButton() {
        Button button = new Button(this);
        button.setId(android.R.id.button1);
        button.setText("Search");
        button.setOnClickListener(v -> status.setText("Clicks " + ++clicks));
        return button;
    }

    private TextView label(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        return view;
    }

    private android.view.View feedTarget(String name, int color, boolean listed) {
        android.view.View view = new android.view.View(this);
        view.setBackgroundColor(color);
        view.setContentDescription(name);
        view.setImportantForAccessibility(listed ? android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES : android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        view.setClickable(true);
        view.setOnTouchListener((v, event) -> {
            if (event.getAction() == android.view.MotionEvent.ACTION_UP) {
                String hit = event.getX() > v.getWidth() * 0.70f ? name : "Off target";
                status.setText(hit + " touches " + ++clicks);
            }
            return true;
        });
        return view;
    }

    private void showPointerFeed() {
        page.removeAllViews();
        LinearLayout feed = new LinearLayout(this);
        feed.setOrientation(LinearLayout.VERTICAL);
        page.addView(feed, new FrameLayout.LayoutParams(-1, -1));
        android.view.View searchBar = feedTarget("Feed search", android.graphics.Color.BLUE, true);
        feed.addView(searchBar, new LinearLayout.LayoutParams(-1, 100));
        status = label("Feed ready");
        feed.addView(status);
        for (int i = 0; i < 36; i++) {
            Button section = new Button(this);
            section.setText("Section " + i);
            feed.addView(section, new LinearLayout.LayoutParams(-1, 4));
        }
        media = new android.view.View(this);
        media.setBackgroundColor(android.graphics.Color.DKGRAY);
        feed.addView(media, new LinearLayout.LayoutParams(-1, 0, 1));
        feed.addView(feedTarget("Create", android.graphics.Color.GREEN, false), new LinearLayout.LayoutParams(-1, 112));
    }

    private void showBenefitFeed() {
        page.removeAllViews();
        LinearLayout feed = new LinearLayout(this);
        feed.setOrientation(LinearLayout.VERTICAL);
        feed.setAccessibilityPaneTitle("N Pay 혜택");
        page.addView(feed, new FrameLayout.LayoutParams(-1, -1));
        status = label("Benefits ready");
        feed.addView(status);
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setOnClickListener(v -> status.setText("Wrong parent"));
        feed.addView(group, new LinearLayout.LayoutParams(-1, 0, 1));
        group.addView(label("포인트 1,234원 · 머니 500원"));
        TextView hidden = label("테스트 상점 - 마음을 전하는 연말선물은 혜택보기");
        hidden.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        hidden.setBackgroundColor(android.graphics.Color.GREEN);
        hidden.setOnClickListener(v -> status.setText("Benefit touches " + ++clicks));
        group.addView(hidden, new LinearLayout.LayoutParams(-1, 160));
        group.addView(label("클릭하고 15원 받기"));
        group.addView(label("스토어 알림받고 100원 받기"));
        Button purchase = new Button(this);
        purchase.setText("구매하고 15원 받기");
        purchase.setOnClickListener(v -> status.setText("Wrong purchase"));
        group.addView(purchase);
        Button amount = new Button(this);
        amount.setText("상품 1,000원");
        amount.setOnClickListener(v -> status.setText("Wrong amount"));
        group.addView(amount);
    }

    private String rewardArtwork;
    private android.view.View rewardTile;
    private boolean rewardAccent;

    private void showRewardControls(String variant) {
        page.removeAllViews();
        FrameLayout feed = new FrameLayout(this);
        feed.setAccessibilityPaneTitle("N Pay 혜택");
        feed.setBackgroundColor(android.graphics.Color.WHITE);
        page.addView(feed, new FrameLayout.LayoutParams(-1, -1));
        status = label(variant);
        feed.addView(status, new FrameLayout.LayoutParams(-1, 110));
        boolean row = variant.startsWith("ocr-line");
        boolean tab = variant.equals("ocr-nav");
        boolean glyph = variant.startsWith("ocr-icon");
        FrameLayout strip = new FrameLayout(this);
        strip.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        if (variant.equals("ocr-icon-parent")) {
            strip.setOnClickListener(v -> status.setText("Wrong area"));
            strip.addView(label("포인트 사용"),new FrameLayout.LayoutParams(240,90));
        } else if (!row && (!glyph || variant.equals("ocr-icon-nested"))) {
            strip.setContentDescription(variant.startsWith("ocr-popup") || glyph ? "포인트 사용" : "15원");
            strip.setOnClickListener(v -> status.setText("Wrong area"));
        }
        FrameLayout.LayoutParams band = new FrameLayout.LayoutParams(-1, tab ? 110 : 200,
            tab ? android.view.Gravity.BOTTOM : android.view.Gravity.CENTER);
        band.setMargins(30,0,30,0);
        feed.addView(strip,band);
        if (row) {
            TextView caption = label("클릭하고\n15원 받기");
            caption.setTextColor(android.graphics.Color.BLACK);
            caption.setGravity(android.view.Gravity.CENTER);
            caption.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,42);
            if (variant.equals("ocr-line-label")) caption.setTextColor(android.graphics.Color.WHITE);
            else caption.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (variant.equals("ocr-line-adjacent")) {
                FrameLayout.LayoutParams other = new FrameLayout.LayoutParams(350, 150, android.view.Gravity.CENTER);
                other.topMargin = 210;
                feed.addView(caption,other);
            } else strip.addView(caption, new FrameLayout.LayoutParams(350, 200));
        }
        rewardTile = new android.view.View(this) {
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                float x = getWidth()/2f, y = getHeight()/2f;
                if (row) {
                    p.setColor(0xff007e47);
                    canvas.drawRoundRect(0,0,getWidth(),getHeight(),y,y,p);
                    p.setColor(android.graphics.Color.WHITE);
                    p.setTextSize(38);
                    p.setTextAlign(android.graphics.Paint.Align.CENTER);
                    canvas.drawText("클릭",x,y+13,p);
                } else if (glyph) {
                    if (variant.equals("ocr-icon-wide")) {
                        x = getWidth() - 60;
                        y = getHeight() - 44;
                    }
                    p.setColor(android.graphics.Color.BLACK);
                    p.setStrokeWidth(4);
                    if (variant.equals("ocr-icon-plus")) {
                        canvas.drawLine(x-14,y,x+14,y,p);
                        canvas.drawLine(x,y-14,x,y+14,p);
                    } else {
                        canvas.drawLine(x-12,y-12,x+12,y+12,p);
                        canvas.drawLine(x+12,y-12,x-12,y+12,p);
                    }
                }
            }
        };
        boolean hide = variant.equals("ocr-popup-hide");
        if (hide) rewardTile = new android.widget.CheckBox(this);
        rewardTile.setId(android.R.id.button1);
        rewardTile.setContentDescription(variant.equals("ocr-icon-payment") ? "구매하기" :
            variant.equals("ocr-icon-parent") || variant.equals("ocr-icon-nested") ? null : row || glyph ? "15원" :
            tab ? "혜택 탭" : hide ? "오늘 하루 보지 않기" : variant.endsWith("cancel") ? "취소" : "닫기");
        rewardTile.setOnClickListener(v -> status.setText("Reward touches " + ++clicks));
        strip.addView(rewardTile, new FrameLayout.LayoutParams(variant.equals("ocr-icon-wide") ? -1 : glyph ? 174 : hide ? 372 : 160, glyph ? 192 : 80,
            android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL));
    }

    private void showNotice(String variant) {
        page.removeAllViews();
        FrameLayout feed = new FrameLayout(this);
        feed.setAccessibilityPaneTitle("N Pay 혜택");
        page.addView(feed, new FrameLayout.LayoutParams(-1, -1));
        status = label("Rendering");
        feed.addView(status);
        boolean icon = variant.endsWith("icon");
        rewardTile = new android.view.View(this) {
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                canvas.drawColor(0xfffafafa);
                android.graphics.Paint ink = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                ink.setTextSize(39);
                ink.setColor(0xff333333);
                if (icon) {
                    canvas.drawText("알림 받기", 30, 90, ink);
                    float x = getWidth()-62, y = getHeight()/2f;
                    ink.setColor(0xff666666);
                    ink.setStrokeWidth(3);
                    canvas.drawLine(x-16,y-16,x+16,y+16,ink);
                    canvas.drawLine(x+16,y-16,x-16,y+16,ink);
                } else {
                    ink.setTextAlign(android.graphics.Paint.Align.CENTER);
                    String title = variant.endsWith("hide") ? "다시 보지 않기" : variant.endsWith("close") ? "닫기" : "취소";
                    canvas.drawText(title,getWidth()/2f,getHeight()/2f+13,ink);
                }
            }
        };
        rewardTile.setId(android.R.id.button1);
        rewardTile.setContentDescription("알림 혜택 5,000원");
        rewardTile.setOnClickListener(v -> status.setText("Notice touches " + ++clicks));
        int width = page.getWidth();
        FrameLayout.LayoutParams box = new FrameLayout.LayoutParams(-1,width*(icon?208:176)/1080);
        box.topMargin = Math.min(page.getHeight()-box.height-8,width*(icon?1086:1877)/1080);
        feed.addView(rewardTile,box);
        page.getViewTreeObserver().registerFrameCommitCallback(() -> status.setText(variant));
    }

    private void showBadgeRow(String variant) {
        page.removeAllViews();
        FrameLayout feed = new FrameLayout(this);
        feed.setBackgroundColor(0xffffffff);
        feed.setAccessibilityPaneTitle("N Pay 혜택");
        page.addView(feed,new FrameLayout.LayoutParams(-1,-1));
        status = label("Rendering");
        feed.addView(status);
        boolean discount = variant.equals("ocr-badge-percent");
        boolean full = variant.startsWith("ocr-badge-full");
        boolean maximum = variant.contains("maximum");
        int width = page.getWidth(), height = width*((discount||full)?211:208)/1080;
        int y = width*(maximum?1612:discount||full?558:822)/1080;
        FrameLayout group = new FrameLayout(this);
        group.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        FrameLayout.LayoutParams placement = new FrameLayout.LayoutParams(-1,height);
        placement.topMargin=y;
        feed.addView(group,placement);
        String heading = maximum ? "N페이 최대 1.5만원" : discount ? "[~54%]올해 마지막 먹기" : "알림받기 추가 혜택";
        TextView title = label(heading);
        title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,32);
        title.setTextColor(0xff222222);
        group.addView(title,new FrameLayout.LayoutParams(width*2/3,height/2));
        if (variant.equals("ocr-badge-consent")) title.setText("약관 동의");
        android.view.View badge = new android.view.View(this);
        badge.setContentDescription(variant.equals("ocr-badge-high")?"코인 150원":"코인 15원");
        badge.setOnClickListener(v -> status.setText("Wrong badge"));
        if (variant.equals("ocr-badge-adjacent")) {
            FrameLayout.LayoutParams next = new FrameLayout.LayoutParams(170,height/2);
            next.topMargin=y+height+30;
            feed.addView(badge,next);
        } else if (full) {
            if (maximum && !variant.endsWith("-empty")) {
                badge.setOnClickListener(null);
                badge.setClickable(false);
                group.addView(badge,new FrameLayout.LayoutParams(170,height/2,android.view.Gravity.BOTTOM));
            }
        } else if (!discount) group.addView(badge,new FrameLayout.LayoutParams(170,height/2,android.view.Gravity.BOTTOM));
        rewardTile = new android.view.View(this) {
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                android.graphics.Paint ink = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                ink.setTextSize(34);
                ink.setColor(0xff171717);
                canvas.drawText(discount?"혜택보기":"확인하기",getWidth()-160,getHeight()/2f+12,ink);
                if (full && !maximum) {
                    ink.setColor(0xffffca25);
                    canvas.drawCircle(32,getHeight()-40,16,ink);
                    ink.setColor(0xff171717);
                    canvas.drawText("15원",65,getHeight()-26,ink);
                }
            }
        };
        rewardTile.setId(android.R.id.button1);
        rewardTile.setContentDescription(discount?"코인 15원":"확인하기");
        rewardTile.setOnClickListener(v -> status.setText("Badge touches " + ++clicks));
        group.addView(rewardTile,new FrameLayout.LayoutParams(discount||full?-1:185,discount||full?-1:85,
            android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL));
        page.getViewTreeObserver().registerFrameCommitCallback(() -> status.setText(variant));
    }

    private void showRewardArtwork(String variant) {
        if (variant.startsWith("ocr-badge-")) {
            showBadgeRow(variant);
            return;
        }
        if (variant.startsWith("ocr-notice-")) {
            showNotice(variant);
            return;
        }
        if (variant.startsWith("ocr-line") || variant.startsWith("ocr-icon") || variant.startsWith("ocr-popup") ||
            variant.equals("ocr-nav") || variant.equals("ocr-cancel") || variant.equals("ocr-close")) {
            showRewardControls(variant);
            return;
        }
        page.removeAllViews();
        LinearLayout feed = new LinearLayout(this);
        feed.setOrientation(LinearLayout.VERTICAL);
        feed.setAccessibilityPaneTitle("N Pay 혜택");
        feed.setBackgroundColor(android.graphics.Color.WHITE);
        page.addView(feed, new FrameLayout.LayoutParams(-1, -1));
        status = label("Rendering");
        feed.addView(status, new LinearLayout.LayoutParams(-1, 120));
        feed.addView(label("ocr-spending".equals(variant) ? "결제 확인" : "포인트 1,234원 · 머니 500원"),
            new LinearLayout.LayoutParams(-1, 100));
        rewardArtwork = "N 클릭 15원   혜택보기";
        rewardAccent = false;
        if ("ocr-coupon".equals(variant)) rewardArtwork = "쿠폰    15원";
        if ("ocr-coupon-prompt".equals(variant)) rewardArtwork = "쿠폰    15원";
        if ("ocr-plain-prompt".equals(variant)) rewardArtwork = "15원";
        if ("ocr-register".equals(variant)) rewardArtwork = "쿠폰    15원";
        if ("ocr-column".equals(variant)) rewardArtwork = "15원";
        if ("ocr-visit".equals(variant)) rewardArtwork = "15원     보러가기";
        if ("ocr-insurance".equals(variant)) rewardArtwork = "보험 15원 보러가기";
        if ("ocr-dont-show".equals(variant)) rewardArtwork = "다시 보지 않기";
        if ("ocr-price".equals(variant)) rewardArtwork = "15원";
        if ("ocr-debit".equals(variant) || "ocr-blank-debit".equals(variant)) rewardArtwork = "클릭 15원 결제";
        if ("ocr-small".equals(variant)) rewardArtwork = "혜택보기";
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-1, 172);
        row.setMargins(50, 24, 50, 24);
        feed.addView(line, row);
        if ("ocr-column".equals(variant)) {
            LinearLayout group = line;
            line = new LinearLayout(this);
            line.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            group.addView(line, new LinearLayout.LayoutParams(0,-1,1));
            TextView neighbor = label("50원");
            neighbor.setOnClickListener(v -> status.setText("Wrong column"));
            group.addView(neighbor, new LinearLayout.LayoutParams(0,-1,1));
            TextView coupon = label("쿠폰");
            coupon.setGravity(android.view.Gravity.CENTER);
            coupon.setTextColor(android.graphics.Color.BLACK);
            coupon.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 43);
            line.addView(coupon, new LinearLayout.LayoutParams(135,-1));
        }
        if ("ocr-small".equals(variant)) {
            TextView amount = label("클릭 15원");
            amount.setTextColor(android.graphics.Color.BLACK);
            amount.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 43);
            amount.setGravity(android.view.Gravity.CENTER);
            amount.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            line.addView(amount, new LinearLayout.LayoutParams(0, -1, 1));
        }
        rewardTile = new android.view.View(this) {
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
                paint.setColor(android.graphics.Color.BLACK);
                paint.setTextSize(43);
                paint.setTextAlign(android.graphics.Paint.Align.CENTER);
                canvas.drawColor(android.graphics.Color.WHITE);
                canvas.drawText(rewardArtwork, getWidth() / 2f, 102, paint);
                if (rewardAccent) {
                    paint.setColor(0xffffbb33);
                    canvas.drawCircle(44,86,21,paint);
                }
            }
        };
        rewardTile.setId(android.R.id.button1);
        if (!variant.startsWith("ocr-blank")) rewardTile.setContentDescription("ocr-mismatch".equals(variant) ? "30원" : "15원");
        if ("ocr-coupon".equals(variant)) rewardTile.setContentDescription("N Pay 쿠폰 15원");
        if (variant.endsWith("-prompt") || "ocr-column".equals(variant)) rewardTile.setContentDescription("확인");
        if ("ocr-register".equals(variant)) rewardTile.setContentDescription("등록");
        if ("ocr-ad".equals(variant)) rewardTile.setContentDescription("네스프레소 / 버쥬으 업 구매하면 / 혜택보기");
        rewardTile.setOnTouchListener((view,event) -> {
            if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) status.setText("Touch down");
            return false;
        });
        rewardTile.setOnClickListener(v -> status.setText("Reward touches " + ++clicks));
        line.addView(rewardTile, new LinearLayout.LayoutParams(0, -1, 1));
        TextView other = label("클릭 15원 혜택보기");
        other.setOnClickListener(v -> status.setText("Other touches " + ++clicks));
        feed.addView(other, new LinearLayout.LayoutParams(-1, 140));
        if ("ocr-price".equals(variant)) {
            TextView ad = label("보험 구매하면 혜택보기");
            ad.setOnClickListener(v -> status.setText("Unexpected ad touch"));
            feed.addView(ad, new LinearLayout.LayoutParams(-1, 140));
            TextView purchase = label("구매하기");
            purchase.setOnClickListener(v -> status.setText("Unexpected purchase touch"));
            feed.addView(purchase,new LinearLayout.LayoutParams(-1,140));
        }
        page.getViewTreeObserver().registerFrameCommitCallback(() -> status.setText(variant));
    }

    private void showEditorReadout(String value) {
        getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(content.getWindowToken(), 0);
        content.removeAllViews();
        status = label(value);
        content.addView(status);
        content.requestFocus();
        ((ScrollView) content.getParent()).scrollTo(0, 0);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String change = intent.getStringExtra("change");
        if ("finish-next-launch".equals(change)) {
            finishNextLaunch = true;
            return;
        }
        if ("protected-bottom".equals(change)) {
            page.removeAllViews();
            status = label("Bottom ready");
            page.addView(status,new FrameLayout.LayoutParams(-1,150));
            Button payment = new Button(this);
            payment.setText("결제");
            payment.setOnClickListener(v -> status.setText("Unexpected tab " + ++clicks));
            page.addView(payment,new FrameLayout.LayoutParams(page.getWidth()/4,144,android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL));
            Button other = new Button(this);
            other.setText("혜택보기");
            other.setOnClickListener(v -> status.setText("Other touches " + ++clicks));
            page.addView(other,new FrameLayout.LayoutParams(-1,160,android.view.Gravity.CENTER));
            return;
        }
        if ("chrome-link".equals(change)) {
            page.removeAllViews();
            Button link = new Button(this);
            link.setText("혜택보기");
            link.setOnClickListener(v -> timer.postDelayed(() -> startActivity(
                new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("http://127.0.0.1:8089/landing"))
                    .setPackage("com.android.chrome")),380));
            page.addView(link,new FrameLayout.LayoutParams(-1,180));
            return;
        }
        if ("security-popup".equals(change)) {
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
            status.setText("디버깅 모드가 감지되었습니다");
            return;
        }
        if ("web-body".equals(change) || "delayed-web-body".equals(change) || "opaque-body".equals(change) || "native-body".equals(change) || "refuse-body".equals(change)) showRichEditor(change);
        if ("generic-body".equals(change)) {
            showRichEditor("unlisted-two-paragraphs");
            draftTitle.setVisibility(android.view.View.GONE);
        }
        if ("location-bar".equals(change)) {
            EditText location = (EditText) content.getChildAt(1);
            location.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
            location.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
            location.setOnEditorActionListener((v,action,event) -> {
                status.setText("Navigated " + action + " " + v.getText());
                return true;
            });
            location.requestFocus();
            getSystemService(android.view.inputmethod.InputMethodManager.class).restartInput(location);
        }
        if ("popup-window-cover".equals(change)) {
            Button button = new Button(this);
            button.setText("Private popup");
            android.widget.PopupWindow popup = new android.widget.PopupWindow(button, 260, 160, false);
            popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.WHITE));
            popup.setTouchModal(false);
            button.setOnClickListener(v -> popup.dismiss());
            popup.showAtLocation(page, android.view.Gravity.CENTER, 0, 0);
        }
        if ("pointer-feed".equals(change)) showPointerFeed();
        if ("benefit-feed".equals(change)) showBenefitFeed();
        if ("ocr-accent".equals(change)) {
            rewardAccent = true;
            rewardTile.invalidate();
        } else if ("ocr-new-amount".equals(change) || "ocr-redraw".equals(change)) {
            rewardArtwork = "ocr-redraw".equals(change) ? "쿠폰 15원" : "쿠폰 30원";
            if (status.getText().toString().startsWith("ocr-price")) {
                String marker = "ocr-redraw".equals(change) ? "ocr-price-preview" : "ocr-price-live";
                rewardTile.getViewTreeObserver().registerFrameCommitCallback(() -> status.setText(marker));
            }
            rewardTile.invalidate();
        } else if ("ocr-replace".equals(change)) {
            rewardArtwork = "15원 결제";
            rewardTile.invalidate();
        } else if (change != null && change.startsWith("ocr-")) showRewardArtwork(change);
        if ("replace-feed".equals(change)) {
            page.removeAllViews();
            TextView next = label("Account overview");
            next.setBackgroundColor(android.graphics.Color.YELLOW);
            next.setOnTouchListener((v,e) -> { next.setText("Wrong destination"); return true; });
            page.addView(next, new FrameLayout.LayoutParams(-1, -1));
        }
        if ("drop-search-node".equals(change)) {
            LinearLayout feed = (LinearLayout) page.getChildAt(0);
            feed.getChildAt(0).setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        if ("video-surface".equals(change)) {
            media=new android.view.View(this);
            media.setContentDescription("Video player");
            media.setAccessibilityDelegate(new android.view.View.AccessibilityDelegate(){
                @Override public void onInitializeAccessibilityNodeInfo(android.view.View host,android.view.accessibility.AccessibilityNodeInfo node) {
                    super.onInitializeAccessibilityNodeInfo(host,node);
                    node.setClassName("android.view.SurfaceView");
                }
            });
            media.setBackgroundColor(android.graphics.Color.BLUE);
            media.setOnTouchListener((v,event)->{if(event.getAction()==android.view.MotionEvent.ACTION_UP)status.setText("Playback touched");return true;});
            content.addView(media,1,new LinearLayout.LayoutParams(-1,200));
        }
        if ("next-video-frame".equals(change)) media.setBackgroundColor(android.graphics.Color.RED);
        if ("repaint-search".equals(change)) search.setBackgroundColor(android.graphics.Color.MAGENTA);
        if (change != null && change.startsWith("unlisted-")) showRichEditor(change);
        if (("focus-unlisted".equals(change) || "focus-proxy-start".equals(change)) && draftBody != null) {
            draftBody.requestFocus();
            if ("focus-proxy-start".equals(change)) draftBody.setSelection(0);
        }
        if ("scroll-to-cursor".equals(change)) { draftBody.requestFocus(); draftTitle.setVisibility(android.view.View.GONE); }
        if ("activate-rich-web".equals(change) && webBody != null) {
            activateRichBody(webBody, 30);
        }
        if ("inspect-focus".equals(change)) {
            final android.view.View body = webBody == null ? draftBody : webBody;
            int[] pos = new int[2];
            body.getLocationOnScreen(pos);
            showEditorReadout("Title focus " + draftTitle.hasFocus() + ", body focus " + body.hasFocus() + ", top " + pos[1] + ", height " + body.getHeight());
        }
        if ("repaint-body".equals(change)) draftBody.setBackgroundColor(android.graphics.Color.MAGENTA);
        if ("inspect-rich".equals(change)) {
            if (webBody != null) webBody.evaluateJavascript("document.querySelector('[contenteditable]').innerText",
                value -> showEditorReadout(draftTitle.getText() + " | " + value));
            else showEditorReadout(draftTitle.getText() + " | " + (proxyShowsTitle ? savedParagraph : draftBody.getText()) + (otherParagraph==null?"":" | "+otherParagraph.getText()));
        }
        if ("editor".equals(change)) showEditor();
        if ("long-editor".equals(change)) {
            showEditor();
            for (int i = 0; i < 125; i++) {
                TextView mark = label("Section " + i);
                mark.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                content.addView(mark, new LinearLayout.LayoutParams(-1, 2));
            }
        }
        if ("account".equals(change)) content.addView(label("Recovery codes"), 0);
        if ("agent-link-en".equals(change)) search.setText("Copy agent link");
        if ("agent-link-ko".equals(change)) search.setText("AI 연결 링크 복사");
        if ("benefits".equals(change)) {
            content.setAccessibilityPaneTitle("N Pay 혜택");
            search.setText("10원 적립 혜택보기");
            LinearLayout reward = new LinearLayout(this);
            reward.setId(android.R.id.button2);
            reward.setOrientation(LinearLayout.VERTICAL);
            reward.setOnClickListener(v -> status.setText("Reward opened"));
            reward.addView(label("포인트 적립"));
            reward.addView(label("+10원"));
            content.addView(reward, 4);
        }
        if ("open-benefit".equals(change)) search.setText("혜택보기");
        if ("masked-payment".equals(change)) {
            search.setText("혜택보기");
            search.setContentDescription("포인트 사용");
        }
        if ("ordinary-confirm".equals(change)) search.setText("확인");
        if ("payment-confirm".equals(change)) status.setText("총 결제 금액");
        if ("editor-risk".equals(change)) content.addView(label("받는 사람 · 송금 금액"));
        if ("rename-publish".equals(change)) publishLabel.setText("삭제");
        if ("shift".equals(change)) content.addView(label("Weather"), 0);
        if ("rename".equals(change)) search.setText("Open sponsor");
        if ("duplicate".equals(change)) content.addView(searchButton(), 1);
        if ("cover".equals(change)) {
            cover = new Button(this);
            cover.setText("Sponsor overlay");
            cover.setOnClickListener(v -> status.setText("Wrong overlay"));
            page.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        }
        if ("uncover".equals(change)) page.removeView(cover);
        if ("popup".equals(change)) {
            search.setText("Search");
            cover = new Button(this);
            cover.setText("Close");
            cover.setOnClickListener(v -> page.removeView(cover));
            page.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        }
        if ("catalog".equals(change)) {
            Button buy = new Button(this);
            buy.setText("구매하기");
            buy.setOnClickListener(v -> status.setText("Wrong purchase"));
            content.addView(label("상품 9,900원"), 4);
            content.addView(buy, 5);
        }
        if ("risk".equals(change)) status.setText("결제 5000원");
    }

    private FrameLayout editorButton(LinearLayout row, int id, String name, String description, String result) {
        FrameLayout button = new FrameLayout(this);
        button.setId(id);
        button.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        button.setOnClickListener(v -> status.setText(result));
        if (!name.isEmpty()) {
            TextView caption = label(name);
            caption.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            caption.setGravity(android.view.Gravity.CENTER);
            if (description != null) caption.setContentDescription(description);
            button.addView(caption, new FrameLayout.LayoutParams(-1, -1));
        }
        row.addView(button, new LinearLayout.LayoutParams(140, 96));
        return button;
    }

    private void activateRichBody(android.webkit.WebView editor, int attempts) {
        if (editor != webBody || attempts == 0) return;
        editor.evaluateJavascript("(()=>{const b=document.querySelector('#article');if(!b)return false;b.contentEditable='true';b.setAttribute('role','textbox');b.setAttribute('aria-label','본문');return true})()", ready -> {
            if (!"true".equals(ready)) editor.postDelayed(() -> activateRichBody(editor, attempts-1), 100);
        });
    }

    private void showRichEditor(String variant) {
        timer.removeCallbacks(tick);
        content.removeAllViews();
        webBody = null;
        otherParagraph = null;
        proxyShowsTitle = false;
        boolean webVariant = "web-body".equals(variant) || "delayed-web-body".equals(variant) || "unlisted-web-gap".equals(variant) || "unlisted-web-shift".equals(variant) || "unlisted-web-wrapped".equals(variant);
        String readyLabel = "Rich editor ready · " + variant.hashCode();
        status = label(webVariant ? "Loading editor" : readyLabel);
        Button publish = new Button(this);
        boolean unlisted = variant.startsWith("unlisted-");
        publish.setText(unlisted ? "작성취소" : "등록");
        content.addView(publish);
        draftTitle = new EditText(this);
        draftTitle.setSingleLine(true);
        draftTitle.setShowSoftInputOnFocus(false);
        draftTitle.setId(dev.pocketworker.agent.test.R.id.document_title);
        content.addView(draftTitle);
        draftTitle.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        if (variant.equals("unlisted-proxy-moving") || variant.startsWith("unlisted-proxy-shared")) draftTitle.setAccessibilityDelegate(new android.view.View.AccessibilityDelegate() {
            @Override public boolean performAccessibilityAction(android.view.View host,int action,android.os.Bundle arguments) {
                if (action == android.view.accessibility.AccessibilityNodeInfo.ACTION_FOCUS) return false;
                return super.performAccessibilityAction(host,action,arguments);
            }
        });
        if ("unlisted-next".equals(variant)) {
            draftTitle.setShowSoftInputOnFocus(true);
            draftTitle.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_NEXT);
            draftTitle.setOnEditorActionListener((v, action, event) -> {
                if (action != android.view.inputmethod.EditorInfo.IME_ACTION_NEXT) return false;
                android.util.Log.i("PocketWorkerFixture", "Received title keyboard Next");
                draftBody.requestFocus();
                return true;
            });
        }
        if (variant.equals("unlisted-gap") || variant.equals("unlisted-web-gap") || variant.equals("unlisted-placeholder")) {
            content.addView(new android.view.View(this), new LinearLayout.LayoutParams(-1, 260));
        }
        if (webVariant) {
            webBody = new android.webkit.WebView(this);
            webBody.getSettings().setJavaScriptEnabled(true);
            webBody.setWebViewClient(new android.webkit.WebViewClient() {
                @Override public void onPageFinished(android.webkit.WebView view, String url) {
                    view.evaluateJavascript("Boolean(document.getElementById('article'))", result -> {
                        if (webBody == view && "true".equals(result)) status.setText(readyLabel);
                    });
                }
            });
            if (unlisted) webBody.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            String attrs = "delayed-web-body".equals(variant) ? "" : "role='textbox' aria-label='본문' contenteditable='true'";
            if ("unlisted-web-shift".equals(variant)) attrs += " oninput=\"this.style.marginTop='100px'\"";
            String bodyStyle = "min-height:100px" + (unlisted ? ";background:#11A761" : "");
            webBody.loadDataWithBaseURL("https://fixture.invalid/", "<meta name='viewport' content='width=device-width'><div id='article' "+attrs+" style='"+bodyStyle+"'> </div>","text/html","utf-8",null);
            if ("unlisted-web-wrapped".equals(variant)) {
                FrameLayout wrapper = new FrameLayout(this);
                wrapper.setContentDescription("Rich paragraph container");
                wrapper.setClickable(true);
                wrapper.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                webBody.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                wrapper.addView(webBody, new FrameLayout.LayoutParams(-1,-1));
                content.addView(wrapper,new LinearLayout.LayoutParams(-1,240));
            } else content.addView(webBody,new LinearLayout.LayoutParams(-1,240));
        } else {
            if (variant.equals("unlisted-proxy-no-readback")) {
                draftBody = new EditText(this) {
                    @Override public android.view.inputmethod.InputConnection onCreateInputConnection(android.view.inputmethod.EditorInfo out) {
                        android.view.inputmethod.InputConnection connection = super.onCreateInputConnection(out);
                        return connection == null ? null : new android.view.inputmethod.InputConnectionWrapper(connection,false) {
                            @Override public android.view.inputmethod.SurroundingText getSurroundingText(int before, int after, int flags) { return null; }
                        };
                    }
                };
                draftBody.setAccessibilityDelegate(new android.view.View.AccessibilityDelegate(){
                    @Override public void onInitializeAccessibilityNodeInfo(android.view.View host,android.view.accessibility.AccessibilityNodeInfo node){
                        super.onInitializeAccessibilityNodeInfo(host,node);
                        node.setText(null);
                    }
                });
            } else if (variant.startsWith("unlisted-no-ime")) {
                draftBody = new EditText(this) {
                    @Override public android.view.inputmethod.InputConnection onCreateInputConnection(android.view.inputmethod.EditorInfo out) { return null; }
                };
                if (variant.endsWith("existing")) draftBody.setText("기존 본문");
            } else draftBody = new EditText(this);
            draftBody.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            draftBody.setShowSoftInputOnFocus(false);
            if (unlisted) {
                draftBody.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                if (variant.equals("unlisted-single") || variant.equals("unlisted-labelled")) draftBody.setSingleLine(true);
                if (variant.equals("unlisted-labelled")) draftBody.setHint("본문");
                if (variant.equals("unlisted-password")) draftBody.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
                    android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
                if (variant.equals("unlisted-refused") || variant.equals("unlisted-next")) draftBody.setOnTouchListener((v, e) -> { draftTitle.requestFocus(); return true; });
                if (variant.equals("unlisted-tall")) draftBody.setOnTouchListener((v, e) -> e.getY() > 70);
                if (variant.equals("unlisted-next")) draftBody.setOnFocusChangeListener((v, focused) -> {
                    if (focused) android.util.Log.i("PocketWorkerFixture", "Received next-field focus");
                });
                if (variant.equals("unlisted-moving")) draftBody.setOnFocusChangeListener((v, focused) -> {
                    if (focused) {
                        v.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                        LinearLayout.LayoutParams shifted = (LinearLayout.LayoutParams) v.getLayoutParams();
                        shifted.topMargin = 280;
                        v.setLayoutParams(shifted);
                    }
                });
            } else draftBody.setAccessibilityDelegate(new android.view.View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(android.view.View host, android.view.accessibility.AccessibilityNodeInfo node) {
                    super.onInitializeAccessibilityNodeInfo(host,node);
                    if ("native-body".equals(variant)) {
                        node.setClassName("android.view.View");
                        node.setViewIdResourceName(getPackageName()+":id/document_editor");
                    } else node.setClassName("android.webkit.WebView");
                    node.setEditable(false);
                    node.setText(null);
                    node.setHintText(null);
                    node.removeAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT);
                }
            });
            if ("unlisted-two-paragraphs".equals(variant) || "unlisted-recreated".equals(variant) || "unlisted-redirected".equals(variant)) {
                otherParagraph = new EditText(this);
                otherParagraph.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
                otherParagraph.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                otherParagraph.setShowSoftInputOnFocus(false);
                otherParagraph.setText("기존 문단");
                content.addView(otherParagraph,new LinearLayout.LayoutParams(-1,150));
                draftBody.setBackgroundColor(android.graphics.Color.rgb(17,167,97));
                if ("unlisted-recreated".equals(variant) || "unlisted-redirected".equals(variant)) {
                    draftBody.setOnTouchListener((field,event) -> {
                        if (event.getAction() == android.view.MotionEvent.ACTION_UP) {
                            if ("unlisted-redirected".equals(variant)) {
                                otherParagraph.requestFocus();
                            } else {
                                int index = content.indexOfChild(field);
                                android.view.ViewGroup.LayoutParams layout = field.getLayoutParams();
                                content.removeView(field);
                                draftBody = new EditText(this);
                                draftBody.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
                                draftBody.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                                draftBody.setShowSoftInputOnFocus(false);
                                draftBody.setText("기존 글 ");
                                content.addView(draftBody,index,layout);
                                draftBody.requestFocus();
                                draftBody.setSelection(draftBody.length());
                            }
                        }
                        return true;
                    });
                }
            }
            if ("refuse-body".equals(variant)) draftBody.setOnTouchListener((view,event)->{draftTitle.requestFocus();return true;});
            if (variant.startsWith("unlisted-proxy-")) {
                draftBody.setId(android.R.id.edit);
                draftBody.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                draftBody.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
                boolean shared = variant.startsWith("unlisted-proxy-shared");
                boolean besideTag = variant.startsWith("unlisted-proxy-tag");
                draftBody.setText(variant.endsWith("-empty") ? "" : "기존 글 ");
                draftBody.setSelection(draftBody.length());
                if (shared) {
                    draftTitle.setOnTouchListener((v, event) -> {
                        if (event.getAction() == android.view.MotionEvent.ACTION_UP && !proxyShowsTitle) {
                            savedParagraph = draftBody.getText().toString();
                            proxyShowsTitle = true;
                            draftBody.requestFocus();
                            draftBody.setText(draftTitle.getText());
                            draftBody.setSelection(draftBody.length());
                            if (variant.endsWith("-keyboard")) {
                                draftBody.setShowSoftInputOnFocus(true);
                                getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
                                getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(draftBody,0);
                            }
                        }
                        return true;
                    });
                    draftBody.addTextChangedListener(new android.text.TextWatcher() {
                        public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                        public void onTextChanged(CharSequence s, int start, int before, int count) {}
                        public void afterTextChanged(android.text.Editable s) {
                            if (proxyShowsTitle && !s.toString().contentEquals(draftTitle.getText())) draftTitle.setText(s.toString());
                        }
                    });
                }
                FrameLayout drawing = new FrameLayout(this);
                if (besideTag) {
                    drawing.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                    drawing.setAccessibilityDelegate(new android.view.View.AccessibilityDelegate() {
                        public void onInitializeAccessibilityNodeInfo(android.view.View host,android.view.accessibility.AccessibilityNodeInfo node) {
                            super.onInitializeAccessibilityNodeInfo(host,node);
                            node.setClassName("android.webkit.WebView");
                        }
                    });
                    otherParagraph = new EditText(this);
                    otherParagraph.setHint("태그");
                    otherParagraph.setText("기존 태그");
                    otherParagraph.setShowSoftInputOnFocus(false);
                }
                android.view.View surface = new android.view.View(this);
                surface.setBackgroundColor(android.graphics.Color.rgb(17,167,97));
                surface.setOnTouchListener((v,event) -> {
                    if (event.getAction() == android.view.MotionEvent.ACTION_UP && !variant.endsWith("-ignore")) {
                        if (variant.endsWith("-redirect")) { otherParagraph.requestFocus(); return true; }
                        if (shared && proxyShowsTitle) {
                            proxyShowsTitle = false;
                            draftBody.setText(savedParagraph);
                        }
                        draftBody.requestFocus();
                        draftBody.setSelection(draftBody.length());
                    }
                    return true;
                });
                drawing.addView(surface,new FrameLayout.LayoutParams(-1,-1));
                drawing.addView(draftBody,new FrameLayout.LayoutParams(2,2));
                content.addView(drawing,new LinearLayout.LayoutParams(-1,240));
                if (besideTag) content.addView(otherParagraph,new LinearLayout.LayoutParams(-1,100));
            } else if (variant.startsWith("unlisted-wrapped")) {
                FrameLayout outer = new FrameLayout(this);
                outer.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                outer.setContentDescription("Composer container");
                outer.setClickable(true);
                FrameLayout inner = new FrameLayout(this);
                inner.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                inner.setContentDescription("Paragraph container");
                inner.setClickable(true);
                draftBody.setHint("Body");
                draftBody.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                draftBody.setBackgroundColor(android.graphics.Color.rgb(17,167,97));
                if (variant.endsWith("-prompt")) {
                    draftBody.setAccessibilityDelegate(new android.view.View.AccessibilityDelegate() {
                        @Override public void onInitializeAccessibilityNodeInfo(android.view.View host, android.view.accessibility.AccessibilityNodeInfo node) {
                            super.onInitializeAccessibilityNodeInfo(host, node);
                            node.setClassName("android.widget.TextView");
                            node.setEditable(false);
                            node.setClickable(false);
                            node.setHintText(null);
                            node.setText(null);
                            node.setContentDescription("Body text (optional)");
                            node.removeAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT);
                        }
                    });
                }
                inner.addView(draftBody, new FrameLayout.LayoutParams(-1,-1));
                outer.addView(inner, new FrameLayout.LayoutParams(-1,-1));
                if (variant.endsWith("-covered")) {
                    Button sibling = new Button(this);
                    sibling.setText("Private overlay label");
                    sibling.setOnClickListener(v -> status.setText("Wrong overlay tap"));
                    outer.addView(sibling, new FrameLayout.LayoutParams(-1,-1));
                }
                content.addView(outer, new LinearLayout.LayoutParams(-1,240));
            } else if (variant.equals("unlisted-covered") || variant.equals("unlisted-placeholder")) {
                FrameLayout layer = new FrameLayout(this);
                layer.addView(draftBody, new FrameLayout.LayoutParams(-1,-1));
                if (variant.equals("unlisted-covered")) {
                    Button cover = new Button(this);
                    cover.setText("Cover");
                    cover.setOnClickListener(v -> status.setText("Wrong cover"));
                    layer.addView(cover, new FrameLayout.LayoutParams(-1,-1));
                } else {
                    TextView prompt = label("본문을 입력해 주세요.");
                    prompt.setGravity(android.view.Gravity.CENTER);
                    prompt.setOnClickListener(v -> { prompt.setVisibility(android.view.View.GONE); draftBody.requestFocus(); });
                    draftBody.setOnTouchListener((v,event) -> true);
                    layer.addView(prompt, new FrameLayout.LayoutParams(-1,100));
                }
                content.addView(layer, new LinearLayout.LayoutParams(-1,240));
            } else content.addView(draftBody,new LinearLayout.LayoutParams(-1,variant.equals("unlisted-tall") ? 540 : 240));
        }
        content.addView(status, 0);
        draftTitle.requestFocus();
        if (variant.equals("unlisted-next")) draftTitle.post(() -> {
            android.view.inputmethod.InputMethodManager ime = getSystemService(android.view.inputmethod.InputMethodManager.class);
            ime.restartInput(draftTitle);
            ime.showSoftInput(draftTitle, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        });
    }

    private void showEditor() {
        timer.removeCallbacks(tick);
        content.removeAllViews();
        LinearLayout row = new LinearLayout(this);
        row.setGravity(android.view.Gravity.END);
        content.addView(row);
        editorButton(row, android.R.id.button1, "저장", "임시저장 버튼", "Draft saved");
        FrameLayout publish = editorButton(row, android.R.id.button2, "등록", null, "Published in fixture");
        publishLabel = (TextView) publish.getChildAt(0);
        LinearLayout more = new LinearLayout(this);
        content.addView(more);
        editorButton(more, android.R.id.button3, "", null, "Wrong icon");
        editorButton(more, android.R.id.custom, "저장", "등록", "Wrong ambiguous action");
        for (String caption : new String[] {"제목을 입력하세요", "본문"}) {
            EditText field = new EditText(this);
            field.setHint(caption);
            field.setSingleLine(true);
            field.setShowSoftInputOnFocus(false);
            content.addView(field);
        }
        status.setText("Editor ready");
        content.addView(status);
    }

    @Override protected void onDestroy() {
        timer.removeCallbacks(tick);
        super.onDestroy();
    }
}
