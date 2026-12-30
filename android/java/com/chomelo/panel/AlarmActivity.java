package com.chomelo.panel;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

/** Lo que se ve al despertar: amanece sobre la torre. Sale encima del bloqueo, sin datos privados. */
public class AlarmActivity extends Activity {
    private final Handler clock = new Handler(Looper.getMainLooper());

    private int dp(int size) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, size, getResources().getDisplayMetrics()));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().setStatusBarColor(0);
        getWindow().setNavigationBarColor(0xFF120E17);
        FrameLayout page = new FrameLayout(this);
        SceneView scene = new SceneView(this);
        scene.hour(6.3f);
        scene.horizon(.6f);
        page.addView(scene);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(26), dp(64), dp(26), dp(36));
        TextClock time = new TextClock(this);
        time.setFormat12Hour("h:mm");
        time.setFormat24Hour("H:mm");
        time.setTextSize(88);
        time.setTextColor(0xFFF6EFE9);
        time.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        column.addView(time);
        TextView hello = new TextView(this);
        hello.setText("Buenos días. Ya amaneció en la torre.");
        hello.setTextSize(20);
        hello.setTextColor(0xFFF6EFE9);
        column.addView(hello);
        column.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        column.addView(button("5 minutos más", Alarm.LATER, 0xFF2F2637, 0xFFF6EFE9));
        column.addView(button("Ya desperté", Alarm.STOP, 0xFFFFB473, 0xFF1C1013));
        page.addView(column);
        setContentView(page);
        watch();
    }

    /** Si se apagó desde la notificación, esta pantalla también se va. */
    private void watch() {
        clock.postDelayed(() -> {
            if (Alarm.ringing) watch();
            else finish();
        }, 1500);
    }

    private Button button(String text, String action, int back, int ink) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(18);
        b.setTextColor(ink);
        b.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setColor(back);
        shape.setCornerRadius(dp(29));
        b.setBackground(shape);
        b.setStateListAnimator(null);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, dp(58));
        size.topMargin = dp(12);
        b.setLayoutParams(size);
        b.setOnClickListener(v -> {
            startService(new Intent(this, Alarm.class).setAction(action));
            finish();
        });
        return b;
    }

    @Override
    protected void onDestroy() {
        clock.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
