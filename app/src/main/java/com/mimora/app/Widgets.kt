package com.mimora.app

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

abstract class BaseWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        Engine.readBattery(context)
        Engine.syncWorld(context)
        for (id in appWidgetIds) {
            try {
                Engine.render(context, appWidgetManager, id, true)
            } catch (_: Exception) {
            }
        }
        MimoraService.start(context)
    }

    override fun onEnabled(context: Context) {
        MimoraService.start(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        for (id in appWidgetIds) {
            Store.removeWidget(context, id)
            Engine.forget(id)
        }
    }

    override fun onDisabled(context: Context) {
        if (Engine.widgetCount(context) == 0 && !Engine.appVisible) MimoraService.stop(context)
    }
}

class Widget1x1 : BaseWidget()
class Widget2x2 : BaseWidget()
class Widget3x3 : BaseWidget()
class Widget2x4 : BaseWidget()

class TapReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra("id", -1)
        val slot = intent.getIntExtra("slot", 0)
        if (id >= 0) Engine.tap(context, id, slot)
        MimoraService.start(context)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Engine.widgetCount(context) > 0) MimoraService.start(context)
    }
}
