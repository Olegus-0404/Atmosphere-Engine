package com.atmosphere.engine

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.atmosphere.engine.core.WidgetMediaStore

class WidgetPinReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        )
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
        WidgetMediaStore.assignPendingToWidget(context, id)
        BaseAtmosfiksWidgetProvider().refresh(context, id)
    }
}
