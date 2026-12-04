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

    @Override protected void onDestroy() {
        timer.removeCallbacks(tick);
        super.onDestroy();
    }
}
