package com.chomelo.panel;

import android.content.Context;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.View;

import java.time.LocalTime;

/** El paisaje detrás de la pantalla. Solo se mueve mientras se ve. */
public class SceneView extends View {
    final Scene scene = new Scene();
    private float horizon = .46f;
    private float hour = -1; // fija, para el despertador
    private boolean still;

    public SceneView(Context context) {
        super(context);
    }

    void horizon(float where) {
        horizon = where;
        invalidate();
    }

    void hour(float fixed) {
        hour = fixed;
    }

    void still(boolean on) {
        still = on;
        invalidate();
    }

    static float now() {
        LocalTime t = LocalTime.now();
        return t.getHour() + t.getMinute() / 60f;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        scene.draw(canvas, getWidth(), getHeight(), hour < 0 ? now() : hour,
                still ? 2 : SystemClock.elapsedRealtime() % 3_600_000 / 1000.0, horizon);
        if (!still && isShown()) postInvalidateDelayed(60);
    }

    @Override
    protected void onVisibilityChanged(View view, int visibility) {
        super.onVisibilityChanged(view, visibility);
        if (visibility == VISIBLE) invalidate();
    }
}
