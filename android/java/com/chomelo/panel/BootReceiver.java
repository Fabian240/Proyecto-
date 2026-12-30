package com.chomelo.panel;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Al encender el teléfono o actualizar la app retoma todo; también recibe los botones de música. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = String.valueOf(intent.getAction());
        if (action.startsWith("music.")) {
            Music.order(context, action.substring(6));
            return;
        }
        WatchService.unquiet(context);
        WatchService.resume(context);
        Alarm.plan(context);
        Widgets.update(context);
    }
}
