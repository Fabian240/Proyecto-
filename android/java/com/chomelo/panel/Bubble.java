package com.chomelo.panel;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;

/** Botón flotante con música y TV, encima de cualquier app mientras se juega. Se puede arrastrar. */
final class Bubble {
    private final Context context;
    private final WindowManager windows;
    private final LinearLayout view;
    private final LinearLayout more;
    private final WindowManager.LayoutParams place;

    Bubble(Context context) {
        this.context = context;
        windows = context.getSystemService(WindowManager.class);
        view = new LinearLayout(context);
        view.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable back = new GradientDrawable();
        back.setColor(0xF024272C);
        back.setCornerRadius(dp(28));
        view.setBackground(back);
        ImageView logo = button(R.drawable.tower, "Abrir los botones", null);
        view.addView(logo);
        more = new LinearLayout(context);
        more.addView(button(R.drawable.play, "Pausa o música", () -> Music.order(context, "toggle")));
        more.addView(button(R.drawable.next, "Siguiente canción", () -> Music.order(context, "next")));
        if (Phone.get(context).local.hasTv()) {
            more.addView(button(R.drawable.mute, "Silenciar el TV", () -> tv("mute")));
        }
        more.addView(button(R.drawable.pad, "Abrir Vigía", () -> {
            try {
                WatchService.open(context, "ahora", 23).send();
            } catch (android.app.PendingIntent.CanceledException ignored) {
                // la app se está cerrando
            }
        }));
        more.setVisibility(View.GONE);
        view.addView(more);
        place = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        place.gravity = Gravity.TOP | Gravity.START;
        place.x = dp(6);
        place.y = dp(180);
        logo.setOnTouchListener(new Drag());
        windows.addView(view, place);
    }

    private void tv(String what) {
        new Thread(() -> {
            try {
                Phone.get(context).local.tv(what, "");
            } catch (Exception ignored) {
                // el TV no está
            }
        }).start();
    }

    private int dp(int size) {
        return Math.round(size * context.getResources().getDisplayMetrics().density);
    }

    private ImageView button(int icon, String text, Runnable work) {
        ImageView b = new ImageView(context);
        b.setImageResource(icon);
        b.setPadding(dp(15), dp(15), dp(15), dp(15));
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(56), dp(56)));
        b.setContentDescription(text);
        if (work != null) b.setOnClickListener(v -> work.run());
        return b;
    }

    private final class Drag implements View.OnTouchListener {
        private float fromX;
        private float fromY;
        private boolean moved;

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                fromX = e.getRawX() - place.x;
                fromY = e.getRawY() - place.y;
                moved = false;
            } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                int x = Math.round(e.getRawX() - fromX);
                int y = Math.round(e.getRawY() - fromY);
                if (moved || Math.abs(x - place.x) + Math.abs(y - place.y) > dp(10)) {
                    moved = true;
                    place.x = Math.max(0, x);
                    place.y = Math.max(0, y);
                    windows.updateViewLayout(view, place);
                }
            } else if (e.getAction() == MotionEvent.ACTION_UP && !moved) {
                v.performClick();
                more.setVisibility(more.getVisibility() == View.GONE ? View.VISIBLE : View.GONE);
            }
            return true;
        }
    }

    void remove() {
        windows.removeView(view);
    }
}
