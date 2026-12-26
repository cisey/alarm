package com.cisey.alarm

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateFormat
import android.view.View
import android.view.WindowInsets
import android.widget.Toast
import com.cisey.alarm.databinding.ActivityMainBinding
import java.util.Calendar

class MainActivity : Activity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var coordinator: AlarmCoordinator
    private lateinit var audioManager: AudioManager
    private lateinit var adapter: AlarmListAdapter
    private val handler = Handler(Looper.getMainLooper())

    private val refreshTick = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, COUNTDOWN_REFRESH_MILLIS)
        }
    }

    private val ringListener: (ActiveRingInfo?) -> Unit = {
        runOnUiThread { render() }
    }

    private val uiPrefs by lazy {
        deviceStorageContext().getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        configureWindow()
        setContentView(binding.root)
        applyInsets()
        coordinator = AlarmSystem.coordinator(this)
        audioManager = getSystemService(AudioManager::class.java)

        adapter = AlarmListAdapter(
            context = this,
            onEdit = { alarm ->
                startActivity(
                    Intent(this, AlarmEditActivity::class.java)
                        .putExtra(AlarmEditActivity.EXTRA_ALARM_ID, alarm.id)
                )
            },
            onToggle = { alarm, enabled ->
                if (!coordinator.setEnabled(alarm.id, enabled)) {
                    Toast.makeText(this, R.string.alarm_save_failed, Toast.LENGTH_LONG).show()
                } else if (coordinator.scheduleStatus() == ScheduleOutcome.FAILED) {
                    Toast.makeText(this, R.string.alarm_saved_schedule_failed, Toast.LENGTH_LONG).show()
                }
                render()
            }
        )
        binding.alarmListView.adapter = adapter
        binding.alarmListView.emptyView = binding.emptyAlarmsText

        binding.addAlarmButton.setOnClickListener {
            startActivity(Intent(this, AlarmEditActivity::class.java))
        }
        binding.exactButton.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 31) {
                openSettings(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            }
        }
        binding.notificationButton.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                !uiPrefs.getBoolean(PREF_ASKED_NOTIFICATIONS, false)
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
        binding.retryScheduleButton.setOnClickListener {
            val outcome = coordinator.reconcile(ReconcileReason.APP_OPEN)
            if (outcome == ScheduleOutcome.FAILED || outcome == ScheduleOutcome.STORAGE_ERROR) {
                Toast.makeText(this, R.string.alarm_saved_schedule_failed, Toast.LENGTH_LONG).show()
            }
            render()
        }
        binding.fullScreenButton.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 34) {
                openSettings(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
            }
        }
        binding.snoozeRingingButton.setOnClickListener {
            val current = RingingStateRegistry.current
            AlarmRingingService.snooze(this, current?.sessionToken)
            render()
        }
        binding.stopRingingButton.setOnClickListener {
            AlarmRingingService.dismiss(this, RingingStateRegistry.current?.sessionToken)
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
            uiPrefs.edit().putBoolean(PREF_ASKED_NOTIFICATIONS, true).apply()
        }
        render()
    }

    override fun onResume() {
        super.onResume()
        coordinator.reconcile(ReconcileReason.APP_OPEN)
        RingingStateRegistry.addListener(ringListener)
        handler.removeCallbacks(refreshTick)
        refreshTick.run()
    }

    override fun onPause() {
        handler.removeCallbacks(refreshTick)
        RingingStateRegistry.removeListener(ringListener)
        super.onPause()
    }

    @Suppress("DEPRECATION") // API 30–34 only: target 35+ enforces edge-to-edge on Android 15+.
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

    private fun render() {
        val exact = AlarmSystem.canScheduleExactAlarms(this)
        val notify = AlarmSystem.notificationsAllowed(this)
        val channelLow = AlarmSystem.ringingChannelLow(this)
        val planFailed = coordinator.scheduleStatus() == ScheduleOutcome.FAILED
        val fullScreen = AlarmSystem.canUseFullScreenIntent(this)
        val muted = audioManager.getStreamVolume(AudioManager.STREAM_ALARM) == 0

        binding.exactButton.visibility = if (exact) View.GONE else View.VISIBLE
        binding.notificationButton.visibility = if (notify && !channelLow) View.GONE else View.VISIBLE
        binding.notificationButton.setText(if (channelLow) R.string.open_high_importance else R.string.open_notifications)
        binding.retryScheduleButton.visibility = if (planFailed) View.VISIBLE else View.GONE
        binding.fullScreenButton.visibility = if (fullScreen) View.GONE else View.VISIBLE
        binding.volumeWarning.visibility = if (muted) View.VISIBLE else View.GONE
        binding.setupCard.visibility = if (!exact || !notify || channelLow || !fullScreen || muted || planFailed) View.VISIBLE else View.GONE

        val ringing = RingingStateRegistry.current
        binding.ringingBanner.visibility = if (ringing != null) View.VISIBLE else View.GONE
        if (ringing != null) {
            binding.ringingBannerTitle.text = ringing.label.ifBlank { getString(R.string.alarm_ringing_title) }
            binding.snoozeRingingButton.text = if (ringing.memberCount > 1)
                getString(R.string.snooze_all) else getString(R.string.snooze_minutes, ringing.snoozeMinutes)
        }

        val now = System.currentTimeMillis()
        val next = coordinator.nextScheduledAlarm()
        binding.nextAlarmText.text = if (next != null) {
            val due = next.effectiveDueUtc()
            val cal = Calendar.getInstance().apply { timeInMillis = due }
            val clock = NextAlarmFormatter.formatClockTime(
                cal.get(Calendar.HOUR_OF_DAY),
                cal.get(Calendar.MINUTE),
                DateFormat.is24HourFormat(this),
                getString(R.string.am_label),
                getString(R.string.pm_label)
            )
            if (exact && !planFailed) {
                binding.nextAlarmText.setTextColor(getColor(R.color.text_secondary))
                getString(R.string.next_alarm_summary, clock, formatCountdown(due, now))
            } else if (exact) {
                binding.nextAlarmText.setTextColor(getColor(R.color.text_warning))
                getString(R.string.next_alarm_schedule_failed, clock)
            } else {
                binding.nextAlarmText.setTextColor(getColor(R.color.text_warning))
                getString(R.string.next_alarm_waiting_permission, clock)
            }
        } else {
            binding.nextAlarmText.setTextColor(getColor(R.color.text_secondary))
            getString(R.string.next_alarm_none)
        }

        adapter.submit(coordinator.listAlarms())
    }

    private fun formatCountdown(dueUtc: Long, nowUtc: Long): String {
        val parts = NextAlarmFormatter.computeCountdown(dueUtc, nowUtc)
        return when {
            parts.lessThanOneMinute -> getString(R.string.countdown_less_than_min)
            parts.days > 0 && parts.hours > 0 -> getString(R.string.countdown_days_hours, parts.days, parts.hours)
            parts.days > 0 -> getString(R.string.countdown_days, parts.days)
            parts.hours > 0 && parts.minutes > 0 -> getString(R.string.countdown_hours_minutes, parts.hours, parts.minutes)
            parts.hours > 0 -> getString(R.string.countdown_hours, parts.hours)
            else -> getString(R.string.countdown_minutes, parts.minutes)
        }
    }

    companion object {
        private const val REQ_POST_NOTIFICATIONS = 1
        private const val UI_PREFS_NAME = "ui_prefs"
        private const val PREF_ASKED_NOTIFICATIONS = "asked"
        private const val COUNTDOWN_REFRESH_MILLIS = 15_000L
    }
}
