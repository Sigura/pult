package com.tvcontrol

import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import com.tvcontrol.ui.App

/** Also the lock-screen remote (showWhenLocked, turnScreenOn): TVs and settings need an unlock first. */
class MainActivity : ComponentActivity() {
    private val viewModel: RemoteViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A crash whose screen Android blocked shows now; over the lock screen the remote comes first.
        if (CrashHandler.hasPending(this) && !getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            startActivity(Intent(this, CrashActivity::class.java))
            finish()
            return
        }
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                App(viewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // The phone may have locked while TVs or settings were open; this activity shows over the lock screen.
        if (getSystemService(KeyguardManager::class.java).isKeyguardLocked && viewModel.screen.value != Screen.REMOTE) {
            AppLog.info("locked, leaving ${viewModel.screen.value.name.lowercase()} screen")
            viewModel.show(Screen.REMOTE)
        }
        RemoteService.setActivityStarted(true)
        RemoteService.start(this)
    }

    override fun onStop() {
        RemoteService.setActivityStarted(false)
        super.onStop()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val key = volumeKey(keyCode) ?: return super.onKeyDown(keyCode, event)
        viewModel.sendKey(key)
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        volumeKey(keyCode) != null || super.onKeyUp(keyCode, event)

    private fun volumeKey(keyCode: Int): RemoteKey? {
        if (viewModel.screen.value != Screen.REMOTE) return null
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> RemoteKey.VOLUME_UP
            KeyEvent.KEYCODE_VOLUME_DOWN -> RemoteKey.VOLUME_DOWN
            else -> null
        }
    }

    companion object {
        /** Opens the remote, over the lock screen if locked. For the tile and the notification. */
        fun pendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        }
    }
}
