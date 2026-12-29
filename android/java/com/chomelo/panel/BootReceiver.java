package com.chomelo.panel;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Al encender el teléfono o actualizar la app, retoma el aviso inmediato. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        WatchService.preferences(context).edit().putBoolean(WatchService.GAMER, false).apply();
        if (WatchService.instant(context)) WatchService.send(context, WatchService.INSTANT);
        Widgets.update(context);
    }
}
