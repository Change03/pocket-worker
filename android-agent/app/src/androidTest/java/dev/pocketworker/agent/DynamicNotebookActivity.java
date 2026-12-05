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
