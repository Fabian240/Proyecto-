package com.chomelo.panel;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** La página del router a la vista, para el wifi de visitas, reiniciarlo o ayudar a Vigía a leer. */
public class RouterActivity extends Activity implements RouterPage.Listener {
    static final String GOAL = "goal";
    static long left; // última vez que se vio, para que la app no se bloquee por estar aquí
    private RouterPage page;
    private TextView note;

    private int dp(int size) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, size,
                getResources().getDisplayMetrics()));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(8), dp(8), dp(8));
        bar.setBackgroundColor(getColor(R.color.page));
        note = new TextView(this);
        note.setTextColor(0xFFF6EFE9);
        note.setTextSize(15);
        bar.addView(note, new LinearLayout.LayoutParams(0, -2, 1));
        Button close = new Button(this, null, android.R.attr.borderlessButtonStyle);
        close.setText("Cerrar");
        close.setAllCaps(false);
        close.setTextColor(0xFFFFB473);
        close.setOnClickListener(v -> finish());
        bar.addView(close);
        String goal = getIntent().getStringExtra(GOAL);
        page = new RouterPage(this, false, goal == null ? "" : goal, this);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(bar);
        column.addView(page.web, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(column);
        page.start();
    }

    @Override
    public void note(String text) {
        note.setText(text);
    }

    @Override
    public void end(String how) {
        if (how.equals("done")) {
            Widgets.update(this);
            new Handler(Looper.getMainLooper()).postDelayed(this::finish, 1200);
        } else if (how.equals("lost")) {
            finish();
        }
    }

    @Override
    public void onBackPressed() {
        if (page.web.canGoBack()) page.web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onPause() {
        super.onPause();
        left = SystemClock.elapsedRealtime();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations()) finish(); // no dejar el router abierto detrás
    }

    @Override
    protected void onDestroy() {
        page.close();
        super.onDestroy();
    }
}
