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
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.cisey.alarm.databinding.ActivityMainBinding
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var coordinator: AlarmCoordinator
    private lateinit var audioManager: AudioManager
    private val ringListener: (ActiveRingInfo?) -> Unit = {
        runOnUiThread { render() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        configureWindow()
        setContentView(binding.root)
        applyInsets()
        coordinator = AlarmSystem.coordinator(this)
        audioManager = getSystemService(AudioManager::class.java)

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
        binding.addQuickButton.setOnClickListener {
            if (!AlarmSystem.canScheduleExactAlarms(this) || !AlarmSystem.notificationsAllowed(this)) {
                Toast.makeText(this, R.string.permissions_required, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val cal = Calendar.getInstance().apply { add(Calendar.MINUTE, 1) }
            val saved = coordinator.saveAndSchedule(
                AlarmEntry(
                    hour = cal.get(Calendar.HOUR_OF_DAY),
                    minute = cal.get(Calendar.MINUTE),
                    enabled = true
                )
            )
            Toast.makeText(
                this,
                getString(R.string.alarm_saved_quick, formatTime(saved.hour, saved.minute)),
                Toast.LENGTH_SHORT
            ).show()
            render()
        }
        binding.snoozeRingingButton.setOnClickListener {
            val current = RingingStateRegistry.current
            AlarmRingingService.snooze(
                this,
                current?.alarmId ?: 0L,
                current?.snoozeMinutes ?: AlarmEntry.DEFAULT_SNOOZE_MINUTES
            )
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

    override fun onResume() {
        super.onResume()
        coordinator.reconcile(ReconcileReason.APP_OPEN)
        RingingStateRegistry.addListener(ringListener)
        render()
    }

    override fun onPause() {
        RingingStateRegistry.removeListener(ringListener)
        super.onPause()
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

    private fun render() {
        val exact = AlarmSystem.canScheduleExactAlarms(this)
        val notify = AlarmSystem.notificationsAllowed(this)
        val fullScreen = AlarmSystem.canUseFullScreenIntent(this)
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

        val ringing = RingingStateRegistry.current
        binding.ringingBanner.visibility = if (ringing != null) View.VISIBLE else View.GONE
        if (ringing != null) {
            binding.snoozeRingingButton.text = getString(R.string.snooze_minutes, ringing.snoozeMinutes)
        }

        val next = coordinator.nextScheduledAlarm()
        binding.nextAlarmText.text = if (next != null) {
            val formatted = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(next.effectiveDueUtc()))
            getString(R.string.next_alarm_summary, formatted)
        } else {
            getString(R.string.next_alarm_none)
        }

        val alarms = coordinator.listAlarms()
        binding.emptyAlarmsText.visibility = if (alarms.isEmpty()) View.VISIBLE else View.GONE
        binding.alarmContainer.removeAllViews()
        for (alarm in alarms) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 8, 0, 8)
            }
            val label = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                textSize = 18f
                val timeLabel = formatTime(alarm.hour, alarm.minute)
                text = if (alarm.snoozeUntilUtc > System.currentTimeMillis()) {
                    val snoozeLabel = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(alarm.snoozeUntilUtc))
                    getString(R.string.alarm_row_snoozed, timeLabel, snoozeLabel)
                } else {
                    timeLabel
                }
            }
            val toggle = Button(this).apply {
                isAllCaps = false
                text = getString(if (alarm.enabled) R.string.alarm_row_enabled else R.string.alarm_row_disabled)
                setOnClickListener {
                    coordinator.setEnabled(alarm.id, !alarm.enabled)
                    render()
                }
            }
            val delete = Button(this).apply {
                isAllCaps = false
                text = getString(R.string.alarm_row_delete)
                setOnClickListener {
                    coordinator.delete(alarm.id)
                    render()
                }
            }
            row.addView(label)
            row.addView(toggle)
            row.addView(delete)
            binding.alarmContainer.addView(row)
        }
    }

    private fun formatTime(hour: Int, minute: Int): String =
        String.format(Locale.getDefault(), "%02d:%02d", hour, minute)

    companion object {
        private const val REQ_POST_NOTIFICATIONS = 1
        private const val PREF_ASKED_NOTIFICATIONS = "asked"
    }
}
