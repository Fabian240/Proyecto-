package com.chomelo.panel;

import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.wallpaper.WallpaperService;
import android.view.SurfaceHolder;

/** El mismo paisaje como fondo de pantalla. Se queda quieto cuando no se ve. */
public class Wall extends WallpaperService {
    @Override
    public Engine onCreateEngine() {
        return new Picture();
    }

    private final class Picture extends Engine {
        private final Handler clock = new Handler(Looper.getMainLooper());
        private final Scene scene = new Scene();
        private final Runnable next = this::paint;
        private long read = -60_000;
        private boolean shown;

        @Override
        public void onVisibilityChanged(boolean visible) {
            shown = visible;
            clock.removeCallbacks(next);
            if (visible) paint();
        }

        @Override
        public void onSurfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            super.onSurfaceChanged(holder, format, width, height);
            paint();
        }

        @Override
        public void onSurfaceDestroyed(SurfaceHolder holder) {
            shown = false;
            clock.removeCallbacks(next);
            super.onSurfaceDestroyed(holder);
        }

        private void paint() {
            clock.removeCallbacks(next);
            long now = SystemClock.elapsedRealtime();
            if (now - read > 20_000) {
                read = now;
                try {
                    scene.set(Phone.get(Wall.this).home.scene(Local.now()));
                } catch (Exception ignored) {
                    // se queda el último paisaje bueno
                }
            }
            SurfaceHolder holder = getSurfaceHolder();
            Canvas canvas = null;
            try {
                canvas = holder.lockHardwareCanvas();
                if (canvas != null) {
                    scene.draw(canvas, canvas.getWidth(), canvas.getHeight(), now(),
                            now % 3_600_000 / 1000.0, .66f);
                }
            } catch (IllegalStateException ignored) {
                // la superficie se fue mientras se pintaba
            } finally {
                if (canvas != null) holder.unlockCanvasAndPost(canvas);
            }
            if (shown) clock.postDelayed(next, 80);
        }

        @Override
        public void onDestroy() {
            clock.removeCallbacks(next);
            super.onDestroy();
        }
    }

    private static float now() {
        java.time.LocalTime t = java.time.LocalTime.now();
        return t.getHour() + t.getMinute() / 60f;
    }
}
