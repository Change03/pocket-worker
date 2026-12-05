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
    private final Handler timer = new Handler();
    private LinearLayout content;
    private TextView banner;
    private TextView status;
    private Button search;
    private FrameLayout page;
    private Button cover;
    private TextView publishLabel;
    private EditText draftTitle, draftBody;
    private android.webkit.WebView webBody;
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

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String change = intent.getStringExtra("change");
        if ("web-body".equals(change) || "delayed-web-body".equals(change) || "opaque-body".equals(change) || "native-body".equals(change) || "refuse-body".equals(change)) showRichEditor(change);
        if (change != null && change.startsWith("unlisted-")) showRichEditor(change);
        if ("focus-unlisted".equals(change) && draftBody != null) draftBody.requestFocus();
        if ("scroll-to-cursor".equals(change)) { draftBody.requestFocus(); draftTitle.setVisibility(android.view.View.GONE); }
        if ("activate-rich-web".equals(change) && webBody != null) {
            activateRichBody(webBody, 30);
        }
        if ("inspect-focus".equals(change)) status.setText("Title focus " + draftTitle.hasFocus() + ", body focus " + draftBody.hasFocus());
        if ("inspect-rich".equals(change)) {
            if (webBody != null) webBody.evaluateJavascript("document.querySelector('[contenteditable]').innerText",
                value -> status.setText(draftTitle.getText() + " | " + value));
            else status.setText(draftTitle.getText() + " | " + draftBody.getText());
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
        status = label("Rich editor ready · " + variant.hashCode());
        Button publish = new Button(this);
        boolean unlisted = variant.startsWith("unlisted-");
        publish.setText(unlisted ? "작성취소" : "등록");
        content.addView(publish);
        draftTitle = new EditText(this);
        draftTitle.setSingleLine(true);
        draftTitle.setShowSoftInputOnFocus(false);
        draftTitle.setAccessibilityDelegate(new android.view.View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(android.view.View host, android.view.accessibility.AccessibilityNodeInfo node) {
                super.onInitializeAccessibilityNodeInfo(host,node);
                node.setViewIdResourceName(getPackageName()+":id/document_title");
            }
        });
        content.addView(draftTitle);
        if ("web-body".equals(variant) || "delayed-web-body".equals(variant)) {
            webBody = new android.webkit.WebView(this);
            webBody.getSettings().setJavaScriptEnabled(true);
            String attrs = "delayed-web-body".equals(variant) ? "" : "role='textbox' aria-label='본문' contenteditable='true'";
            webBody.loadDataWithBaseURL("https://fixture.invalid/", "<meta name='viewport' content='width=device-width'><div id='article' "+attrs+" style='min-height:100px'> </div>","text/html","utf-8",null);
            content.addView(webBody,new LinearLayout.LayoutParams(-1,240));
        } else {
            draftBody = new EditText(this);
            draftBody.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            draftBody.setShowSoftInputOnFocus(false);
            if (unlisted) {
                draftBody.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                if (variant.equals("unlisted-single") || variant.equals("unlisted-labelled")) draftBody.setSingleLine(true);
                if (variant.equals("unlisted-labelled")) draftBody.setHint("본문");
                if (variant.equals("unlisted-password")) draftBody.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
                    android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
                if (variant.equals("unlisted-refused")) draftBody.setOnTouchListener((v, e) -> { draftTitle.requestFocus(); return true; });
                if (variant.equals("unlisted-covered")) {
                    Button cover = new Button(this);
                    cover.setText("Cover");
                    cover.setOnClickListener(v -> status.setText("Wrong cover"));
                    content.addView(cover, new LinearLayout.LayoutParams(-1, 620));
                }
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
            if ("refuse-body".equals(variant)) draftBody.setOnTouchListener((view,event)->{draftTitle.requestFocus();return true;});
            content.addView(draftBody,new LinearLayout.LayoutParams(-1,240));
        }
        content.addView(status);
        draftTitle.requestFocus();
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
