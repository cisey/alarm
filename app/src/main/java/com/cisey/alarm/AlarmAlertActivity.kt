package com.cisey.alarm

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowInsets
import android.view.WindowManager
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.cisey.alarm.databinding.ActivityAlarmAlertBinding

/**
 * Full-screen lock-screen alarm UI shown when an alarm rings.
 * Prevents accidental Back dismissal while the alarm is active.
 */
class AlarmAlertActivity : Activity() {
    private lateinit var binding: ActivityAlarmAlertBinding
    private var backCallback: Any? = null

    private val ringListener: (ActiveRingInfo?) -> Unit = { info ->
        runOnUiThread {
            if (info == null) {
                if (!isFinishing) finish()
            } else {
                bindInfo(info)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockScreen()
        configureWindow()
        binding = ActivityAlarmAlertBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets()
        registerBackBlock()

        binding.snoozeButton.setOnClickListener {
            val current = RingingStateRegistry.current
            AlarmRingingService.snooze(this, current?.sessionToken)
            // The listener closes the window only after the service actually stops.
        }
        binding.dismissButton.setOnClickListener {
            AlarmRingingService.dismiss(this, RingingStateRegistry.current?.sessionToken)
        }
        RingingStateRegistry.addListener(ringListener)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureLockScreen()
        RingingStateRegistry.current?.let(::bindInfo)
    }

    override fun onDestroy() {
        RingingStateRegistry.removeListener(ringListener)
        unregisterBackBlock()
        super.onDestroy()
    }

    private fun bindInfo(info: ActiveRingInfo) {
        binding.alertTitle.text = if (info.label.isNotBlank()) {
            info.label
        } else {
            getString(R.string.alarm_ringing_title)
        }
        val mode = buildList {
            if (info.gentleWake) add(getString(R.string.gentle_wake_short))
            if (info.vibrate) add(getString(R.string.vibration))
        }.joinToString(" • ")
        binding.alertSubtitle.text = mode.ifBlank { getString(R.string.alarm_ringing_body) }
        binding.snoozeButton.text = if (info.memberCount > 1)
            getString(R.string.snooze_all) else getString(R.string.snooze_minutes, info.snoozeMinutes)
    }

    private fun configureLockScreen() {
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @Suppress("DEPRECATION") // API 30–34 only: target 35+ enforces edge-to-edge on Android 15+.
    private fun configureWindow() {
        if (Build.VERSION.SDK_INT in 30..34) window.setDecorFitsSystemWindows(false)
    }

    private fun applyInsets() {
        binding.alertRoot.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                view.setPadding(0, 0, 0, 0)
            }
            insets
        }
        binding.alertRoot.requestApplyInsets()
    }

    private fun registerBackBlock() {
        if (Build.VERSION.SDK_INT >= 33) {
            val callback = OnBackInvokedCallback { /* Require explicit Dismiss tap. */ }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                callback
            )
            backCallback = callback
        }
    }

    private fun unregisterBackBlock() {
        if (Build.VERSION.SDK_INT >= 33) {
            (backCallback as? OnBackInvokedCallback)?.let {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it)
            }
            backCallback = null
        }
    }

    // API 33+ uses OnBackInvokedCallback above; this fallback blocks Back only on API 23–32.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        // Require explicit Dismiss tap while ringing on API 23–32.
    }
}
