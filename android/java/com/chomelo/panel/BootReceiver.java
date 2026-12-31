package com.chomelo.panel;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Al encender el teléfono o actualizar la app retoma todo; también recibe los botones de música y TV. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = String.valueOf(intent.getAction());
        if (action.startsWith("music.")) {
            Music.order(context, action.substring(6));
            return;
        }
        if (action.startsWith("tv.")) {
            boolean timer = action.equals("tv.timer");
            if (timer) WatchService.preferences(context).edit().remove("tvoff").apply();
            PendingResult pending = goAsync();
            new Thread(() -> {
                try {
                    Phone.get(context).local.tv(timer ? "off" : action.substring(3), "");
                } catch (Exception e) {
                    // Sin pantalla donde decirlo: solo el apagado que se programó merece un aviso.
                    if (timer) Notices.house(context, new Home.Notice("No pude apagar el televisor", "No contestó por el wifi."));
                } finally {
                    if (pending != null) pending.finish();
                }
            }).start();
            return;
        }
        // Un apagado que ya pasó con el teléfono apagado no se cumple tarde.
        long off = tvOff(context);
        if (off > 0) plan(context, off > Local.now() ? off : 0);
        WatchService.unquiet(context);
        WatchService.resume(context);
        Alarm.plan(context);
        Widgets.update(context);
    }

    static PendingIntent tv(Context context, String what) {
        return PendingIntent.getBroadcast(context, 21, new Intent(context, BootReceiver.class)
                .setAction("tv." + what), PendingIntent.FLAG_IMMUTABLE);
    }

    /** Cuándo se apagará el TV, o 0. */
    static long tvOff(Context context) {
        return WatchService.preferences(context).getLong("tvoff", 0);
    }

    static void tvOff(Context context, int minutes) {
        plan(context, minutes == 0 ? 0 : Local.now() + minutes * 60L);
    }

    private static void plan(Context context, long at) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        PendingIntent order = tv(context, "timer");
        alarms.cancel(order);
        if (at == 0) WatchService.preferences(context).edit().remove("tvoff").apply();
        else WatchService.preferences(context).edit().putLong("tvoff", at).apply();
        if (at == 0) return;
        if (android.os.Build.VERSION.SDK_INT >= 31 && !alarms.canScheduleExactAlarms()) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at * 1000, order);
        } else {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at * 1000, order);
        }
    }
}
