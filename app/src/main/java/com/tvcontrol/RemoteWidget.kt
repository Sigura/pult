package com.tvcontrol

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Home screen and Flip cover screen (Flex Window) remote. Keys are broadcasts to [KeyReceiver], never
 * activities, so a locked phone needs no unlock. [RemoteService] pushes the TV name and connection state.
 */
class RemoteWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        RemoteService.running.value?.let { return it.refreshWidget() }
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                show(context, Settings(context).currentTv.first()?.name, connected = false)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private val KEYS = mapOf(
            R.id.widget_up to RemoteKey.UP,
            R.id.widget_down to RemoteKey.DOWN,
            R.id.widget_left to RemoteKey.LEFT,
            R.id.widget_right to RemoteKey.RIGHT,
            R.id.widget_ok to RemoteKey.OK,
            R.id.widget_back to RemoteKey.BACK,
            R.id.widget_home to RemoteKey.HOME,
            R.id.widget_volume_down to RemoteKey.VOLUME_DOWN,
            R.id.widget_volume_up to RemoteKey.VOLUME_UP,
            R.id.widget_mute to RemoteKey.MUTE,
            R.id.widget_play to RemoteKey.PLAY_PAUSE,
            R.id.widget_power to RemoteKey.POWER,
        )

        fun show(context: Context, tvName: String?, connected: Boolean) =
            AppWidgetManager.getInstance(context).updateAppWidget(ComponentName(context, RemoteWidget::class.java), views(context, tvName, connected))

        fun views(context: Context, tvName: String?, connected: Boolean): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_remote)
            val name = tvName ?: context.getString(R.string.widget_no_tv)
            views.setTextViewText(R.id.widget_tv, if (connected) name else context.getString(R.string.widget_not_connected, name))
            views.setFloat(R.id.widget_keys, "setAlpha", if (connected) 1f else 0.5f)
            // The remote activity shows over the lock screen, so the name opens it without an unlock.
            views.setOnClickPendingIntent(R.id.widget_tv, MainActivity.pendingIntent(context))
            for ((id, key) in KEYS) {
                val intent = Intent(context, KeyReceiver::class.java).putExtra(RemoteService.EXTRA_KEY, key.name)
                views.setOnClickPendingIntent(id, PendingIntent.getBroadcast(context, key.ordinal, intent, PendingIntent.FLAG_IMMUTABLE))
            }
            return views
        }
    }
}

/** Widget keys. A widget click lets the app start its foreground service from the background. */
class KeyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = RemoteService.keyOf(intent) ?: return
        AppLog.info("widget key $key")
        RemoteService.start(context, key)
    }
}
