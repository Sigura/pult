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

        fun show(context: Context, tvName: String?, connected: Boolean) {
            val manager = AppWidgetManager.getInstance(context)
            manager.updateAppWidget(ComponentName(context, RemoteWidget::class.java), views(context, tvName, connected))
            KeyWidget.show(context, manager, connected)
        }

        fun views(context: Context, tvName: String?, connected: Boolean): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_remote)
            val name = tvName ?: context.getString(R.string.widget_no_tv)
            views.setTextViewText(R.id.widget_tv, if (connected) name else context.getString(R.string.widget_not_connected, name))
            views.setFloat(R.id.widget_keys, "setAlpha", if (connected) 1f else 0.5f)
            // The remote activity shows over the lock screen, so the name opens it without an unlock.
            views.setOnClickPendingIntent(R.id.widget_tv, MainActivity.pendingIntent(context))
            for ((id, key) in KEYS) views.setOnClickPendingIntent(id, keyIntent(context, key))
            return views
        }

        fun keyIntent(context: Context, key: RemoteKey): PendingIntent {
            val intent = Intent(context, KeyReceiver::class.java).putExtra(RemoteService.EXTRA_KEY, key.name)
            return PendingIntent.getBroadcast(context, key.ordinal, intent, PendingIntent.FLAG_IMMUTABLE)
        }
    }
}

/**
 * A widget with one key, so the user lays out their own remote from several. The widget picker lists
 * providers, so each key has its own subclass and manifest entry.
 */
abstract class KeyWidget(private val key: RemoteKey, private val text: String) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        RemoteService.running.value?.let { return it.refreshWidget() }
        manager.updateAppWidget(appWidgetIds, views(context, connected = false))
    }

    fun views(context: Context, connected: Boolean) = RemoteViews(context.packageName, R.layout.widget_one_key).apply {
        setTextViewText(R.id.widget_one_key, text)
        setContentDescription(R.id.widget_one_key, key.name.lowercase().replace('_', ' '))
        setFloat(R.id.widget_one_key, "setAlpha", if (connected) 1f else 0.5f)
        setOnClickPendingIntent(R.id.widget_one_key, RemoteWidget.keyIntent(context, key))
    }

    companion object {
        private val ALL = listOf(
            UpKeyWidget(), DownKeyWidget(), LeftKeyWidget(), RightKeyWidget(), OkKeyWidget(), BackKeyWidget(), HomeKeyWidget(),
            VolumeDownKeyWidget(), VolumeUpKeyWidget(), MuteKeyWidget(), PlayPauseKeyWidget(), PowerKeyWidget(),
        )

        fun show(context: Context, manager: AppWidgetManager, connected: Boolean) {
            for (widget in ALL) manager.updateAppWidget(ComponentName(context, widget.javaClass), widget.views(context, connected))
        }
    }
}

class UpKeyWidget : KeyWidget(RemoteKey.UP, "▲")
class DownKeyWidget : KeyWidget(RemoteKey.DOWN, "▼")
class LeftKeyWidget : KeyWidget(RemoteKey.LEFT, "◀")
class RightKeyWidget : KeyWidget(RemoteKey.RIGHT, "▶")
class OkKeyWidget : KeyWidget(RemoteKey.OK, "OK")
class BackKeyWidget : KeyWidget(RemoteKey.BACK, "Back")
class HomeKeyWidget : KeyWidget(RemoteKey.HOME, "Home")
class VolumeDownKeyWidget : KeyWidget(RemoteKey.VOLUME_DOWN, "Vol −")
class VolumeUpKeyWidget : KeyWidget(RemoteKey.VOLUME_UP, "Vol +")
class MuteKeyWidget : KeyWidget(RemoteKey.MUTE, "Mute")
class PlayPauseKeyWidget : KeyWidget(RemoteKey.PLAY_PAUSE, "⏯")
class PowerKeyWidget : KeyWidget(RemoteKey.POWER, "Power")

/** Widget keys. A widget click lets the app start its foreground service from the background. */
class KeyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val key = RemoteService.keyOf(intent) ?: return
        AppLog.info("widget key $key")
        RemoteService.start(context, key)
    }
}
