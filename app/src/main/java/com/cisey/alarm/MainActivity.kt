package com.cisey.alarm

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.widget.Toast
import com.cisey.alarm.databinding.ActivityMainBinding

class MainActivity : Activity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var alarm: TestAlarm
    private lateinit var audioManager: AudioManager
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, 1000)
        }
    }
    private val ringListener: (ActiveRingInfo?) -> Unit = {
        runOnUiThread { render() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        configureWindow()
        setContentView(binding.root)
        applyInsets()
        alarm = TestAlarm(this)
        audioManager = getSystemService(AudioManager::class.java)

        binding.gentleWakeSwitch.isChecked = alarm.isGentleWakeEnabled()
        binding.vibrateSwitch.isChecked = alarm.isVibrateEnabled()
        binding.gentleWakeSwitch.setOnCheckedChangeListener { _, checked ->
            alarm.setGentleWakeEnabled(checked)
        }
        binding.vibrateSwitch.setOnCheckedChangeListener { _, checked ->
            alarm.setVibrateEnabled(checked)
        }

        binding.exactButton.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 31) {
                openSettings(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            }
        }
        binding.notificationButton.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                !getPreferences(MODE_PRIVATE).getBoolean(PREF_ASKED_NOTIFICATIONS, false)
            ) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_POST_NOTIFICATIONS)
            } else if (Build.VERSION.SDK_INT >= 33 &&
                shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
            ) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_POST_NOTIFICATIONS)
            } else if (Build.VERSION.SDK_INT >= 26) {
                val manager = getSystemService(NotificationManager::class.java)
                val settingsIntent = if (manager.areNotificationsEnabled()) {
                    Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                        .putExtra(Settings.EXTRA_CHANNEL_ID, AlarmRingingService.CHANNEL_RINGING)
                } else {
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                }
                openSettings(settingsIntent)
            } else {
                openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
        }
        binding.fullScreenButton.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 34) {
                openSettings(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
            }
        }
        binding.scheduleButton.setOnClickListener {
            if (!alarm.exactAllowed() || !alarm.notificationsAllowed()) {
                Toast.makeText(this, R.string.permissions_required, Toast.LENGTH_LONG).show()
            } else if (!alarm.schedule()) {
                Toast.makeText(this, R.string.schedule_failed, Toast.LENGTH_LONG).show()
            }
            render()
        }
        binding.cancelButton.setOnClickListener {
            alarm.cancelIfPending()
            render()
        }
        binding.stopRingingButton.setOnClickListener {
            AlarmRingingService.dismiss(this)
            render()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        render()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_POST_NOTIFICATIONS && grantResults.isNotEmpty()) {
            getPreferences(MODE_PRIVATE).edit().putBoolean(PREF_ASKED_NOTIFICATIONS, true).apply()
        }
        render()
    }

    @Suppress("DEPRECATION") // API 30–34 only: target 35+ already enforces edge-to-edge on Android 15+.
    private fun configureWindow() {
        if (Build.VERSION.SDK_INT in 30..34) window.setDecorFitsSystemWindows(false)
    }

    private fun applyInsets() {
        binding.root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                view.setPadding(0, 0, 0, 0)
            }
            insets
        }
        binding.root.requestApplyInsets()
    }

    private fun openSettings(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.settings_unavailable, Toast.LENGTH_LONG).show()
        } catch (_: SecurityException) {
            Toast.makeText(this, R.string.settings_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() {
        super.onResume()
        RingingStateRegistry.addListener(ringListener)
        handler.removeCallbacks(refresh)
        refresh.run()
    }

    override fun onPause() {
        RingingStateRegistry.removeListener(ringListener)
        handler.removeCallbacks(refresh)
        super.onPause()
    }

    private fun render() {
        alarm.invalidateIfPermissionLost()
        val exact = alarm.exactAllowed()
        val notify = alarm.notificationsAllowed()
        val fullScreen = alarm.fullScreenIntentAllowed()
        binding.exactStatus.text = getString(
            R.string.permission_status,
            getString(R.string.exact_permission),
            getString(if (exact) R.string.allowed else R.string.blocked)
        )
        binding.notificationStatus.text = getString(
            R.string.permission_status,
            getString(R.string.notification_permission),
            getString(if (notify) R.string.allowed else R.string.blocked)
        )
        binding.fullScreenStatus.text = getString(
            R.string.permission_status,
            getString(R.string.full_screen_permission),
            getString(if (fullScreen) R.string.allowed else R.string.blocked)
        )
        binding.exactButton.isEnabled = !exact
        binding.notificationButton.isEnabled = !notify
        binding.fullScreenButton.isEnabled = !fullScreen
        binding.volumeWarning.visibility =
            if (audioManager.getStreamVolume(AudioManager.STREAM_ALARM) == 0) View.VISIBLE else View.GONE
        binding.stopRingingButton.visibility =
            if (RingingStateRegistry.current != null) View.VISIBLE else View.GONE
        val prefs = alarm.prefs
        val planned = prefs.getLong("planned", 0)
        val state = prefs.getString("state", TestAlarmEngine.STATE_IDLE)
        binding.cancelButton.isEnabled = state == TestAlarmEngine.STATE_PENDING
        binding.result.text = when (state) {
            TestAlarmEngine.STATE_PENDING -> getString(
                if (System.currentTimeMillis() > planned) R.string.overdue else R.string.scheduled,
                TestAlarm.format(planned)
            )
            TestAlarmEngine.STATE_CANCELLED -> getString(R.string.cancelled)
            TestAlarmEngine.STATE_ERROR -> getString(R.string.schedule_failed)
            TestAlarmEngine.STATE_LOST -> getString(R.string.permission_lost)
            TestAlarmEngine.STATE_FIRED -> getString(R.string.fired, TestAlarm.format(prefs.getLong("fired", 0)))
            TestAlarmEngine.STATE_BLOCKED -> getString(R.string.fired_blocked, TestAlarm.format(prefs.getLong("fired", 0)))
            else -> getString(R.string.initial)
        }
    }

    companion object {
        private const val REQ_POST_NOTIFICATIONS = 1
        private const val PREF_ASKED_NOTIFICATIONS = "asked"
    }
}
