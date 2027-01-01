package com.tvcontrol

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings.ACTION_AIRPLANE_MODE_SETTINGS
import android.provider.Settings.ACTION_BLUETOOTH_SETTINGS
import android.provider.Settings.Panel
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
 * providers, so each key has its own subclass and manifest entry, and its own layout, which is also
 * its picker preview.
 */
abstract class KeyWidget(private val key: RemoteKey, private val layout: Int) : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        RemoteService.running.value?.let { return it.refreshWidget() }
        manager.updateAppWidget(appWidgetIds, views(context, connected = false))
    }

    fun views(context: Context, connected: Boolean) = RemoteViews(context.packageName, layout).apply {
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

class UpKeyWidget : KeyWidget(RemoteKey.UP, R.layout.widget_key_up)
class DownKeyWidget : KeyWidget(RemoteKey.DOWN, R.layout.widget_key_down)
class LeftKeyWidget : KeyWidget(RemoteKey.LEFT, R.layout.widget_key_left)
class RightKeyWidget : KeyWidget(RemoteKey.RIGHT, R.layout.widget_key_right)
class OkKeyWidget : KeyWidget(RemoteKey.OK, R.layout.widget_key_ok)
class BackKeyWidget : KeyWidget(RemoteKey.BACK, R.layout.widget_key_back)
class HomeKeyWidget : KeyWidget(RemoteKey.HOME, R.layout.widget_key_home)
class VolumeDownKeyWidget : KeyWidget(RemoteKey.VOLUME_DOWN, R.layout.widget_key_volume_down)
class VolumeUpKeyWidget : KeyWidget(RemoteKey.VOLUME_UP, R.layout.widget_key_volume_up)
class MuteKeyWidget : KeyWidget(RemoteKey.MUTE, R.layout.widget_key_mute)
class PlayPauseKeyWidget : KeyWidget(RemoteKey.PLAY_PAUSE, R.layout.widget_key_play_pause)
class PowerKeyWidget : KeyWidget(RemoteKey.POWER, R.layout.widget_key_power)

/**
 * Bluetooth, Wi-Fi, Cell and Cell data keys for a home or cover screen. Apps may not switch these
 * themselves, so each key opens Android's own switch: a panel where there is one, else the settings page.
 * Cell opens the airplane mode page, which on Samsung also holds the SIM manager.
 */
class ConnectivityWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val views = RemoteViews(context.packageName, R.layout.widget_connectivity)
        for ((id, action) in ACTIONS) {
            val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            views.setOnClickPendingIntent(id, PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_IMMUTABLE))
        }
        manager.updateAppWidget(appWidgetIds, views)
    }

    private companion object {
        val ACTIONS = mapOf(
            R.id.widget_bluetooth to ACTION_BLUETOOTH_SETTINGS,
            R.id.widget_wifi to Panel.ACTION_WIFI,
            R.id.widget_cell to ACTION_AIRPLANE_MODE_SETTINGS,
            R.id.widget_cell_data to Panel.ACTION_INTERNET_CONNECTIVITY,
        )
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
