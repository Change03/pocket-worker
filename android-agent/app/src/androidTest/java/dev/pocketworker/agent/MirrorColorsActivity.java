package dev.pocketworker.agent;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;

public class MirrorColorsActivity extends Activity {
    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        paint(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        paint(intent);
    }

    private void paint(Intent intent) {
        View color = new View(this);
        color.setBackgroundColor(intent.getBooleanExtra("blue", false) ? Color.BLUE : Color.RED);
        setContentView(color);
    }
}
