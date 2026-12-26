package com.cisey.alarm

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.UserManager
import android.provider.Settings
import android.text.format.DateFormat
import android.view.View
import android.view.WindowInsets
import android.widget.TextView
import android.widget.Toast
import com.cisey.alarm.databinding.ActivityAlarmEditBinding
import java.util.Calendar

class AlarmEditActivity : Activity() {
    private lateinit var binding: ActivityAlarmEditBinding
    private lateinit var coordinator: AlarmCoordinator
    private lateinit var previewKlaxon: AlarmKlaxon
    private lateinit var dayChips: List<TextView>
    private lateinit var dayFullNames: List<String>

    private var editingId = 0L
    private var daysMask = 0
    private var selectedRingtoneUri: String? = null
    private var snoozeMinutes = AlarmEntry.DEFAULT_SNOOZE_MINUTES
    private var previewing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAlarmEditBinding.inflate(layoutInflater)
        configureWindow()
        setContentView(binding.root)
        applyInsets()

        coordinator = AlarmSystem.coordinator(this)
        previewKlaxon = AlarmKlaxon(this)
        binding.timePicker.setIs24HourView(DateFormat.is24HourFormat(this))

        dayChips = listOf(
            binding.dayMon,
            binding.dayTue,
            binding.dayWed,
            binding.dayThu,
            binding.dayFri,
            binding.daySat,
            binding.daySun
        )
        dayFullNames = listOf(
            getString(R.string.day_mon_full),
            getString(R.string.day_tue_full),
            getString(R.string.day_wed_full),
            getString(R.string.day_thu_full),
            getString(R.string.day_fri_full),
            getString(R.string.day_sat_full),
            getString(R.string.day_sun_full)
        )

        editingId = intent.getLongExtra(EXTRA_ALARM_ID, 0L)
        val existing = if (editingId > 0L) coordinator.getAlarm(editingId) else null
        if (existing != null) {
            binding.editHeading.text = getString(R.string.edit_alarm_title)
            binding.timePicker.hour = existing.hour
            binding.timePicker.minute = existing.minute
            daysMask = existing.daysMask
            binding.labelInput.setText(existing.label)
            selectedRingtoneUri = existing.ringtoneUri
            binding.vibrateSwitch.isChecked = existing.vibrate
            binding.gentleWakeSwitch.isChecked = existing.gentleWake
            snoozeMinutes = existing.snoozeMinutes
            binding.deleteAlarmButton.visibility = View.VISIBLE
        } else {
            editingId = 0L
            val nextMinute = Calendar.getInstance().apply { add(Calendar.MINUTE, 1) }
            binding.editHeading.text = getString(R.string.new_alarm_title)
            binding.timePicker.hour = nextMinute.get(Calendar.HOUR_OF_DAY)
            binding.timePicker.minute = nextMinute.get(Calendar.MINUTE)
            daysMask = 0
            selectedRingtoneUri = null
            binding.vibrateSwitch.isChecked = true
            binding.gentleWakeSwitch.isChecked = true
            snoozeMinutes = AlarmEntry.DEFAULT_SNOOZE_MINUTES
            binding.deleteAlarmButton.visibility = View.GONE
        }

        if (savedInstanceState != null && savedInstanceState.containsKey(STATE_HOUR)) {
            editingId = savedInstanceState.getLong(STATE_EDITING_ID, editingId)
            binding.timePicker.hour = savedInstanceState.getInt(STATE_HOUR)
            binding.timePicker.minute = savedInstanceState.getInt(STATE_MINUTE)
            daysMask = savedInstanceState.getInt(STATE_DAYS_MASK, daysMask)
            binding.labelInput.setText(savedInstanceState.getString(STATE_LABEL, ""))
            selectedRingtoneUri = if (savedInstanceState.getBoolean(STATE_HAS_RINGTONE_URI, false)) {
                savedInstanceState.getString(STATE_RINGTONE_URI)
            } else {
                null
            }
            binding.vibrateSwitch.isChecked = savedInstanceState.getBoolean(STATE_VIBRATE, true)
            binding.gentleWakeSwitch.isChecked = savedInstanceState.getBoolean(STATE_GENTLE_WAKE, true)
            snoozeMinutes = savedInstanceState.getInt(STATE_SNOOZE_MINUTES, AlarmEntry.DEFAULT_SNOOZE_MINUTES)
            binding.editHeading.text = getString(
                if (editingId > 0L) R.string.edit_alarm_title else R.string.new_alarm_title
            )
            binding.deleteAlarmButton.visibility = if (editingId > 0L) View.VISIBLE else View.GONE
        }

        dayChips.forEachIndexed { index, chip ->
            chip.setOnClickListener {
                daysMask = DaysOfWeek.toggle(daysMask, index)
                renderDayChips()
            }
        }
        renderDayChips()
        renderRingtone()
        renderSnoozeDuration()

        binding.pickRingtoneButton.setOnClickListener {
            stopPreview()
            openRingtonePicker()
        }
        binding.previewRingtoneButton.setOnClickListener {
            togglePreview()
        }
        binding.snoozeDurationButton.setOnClickListener {
            showSnoozePicker()
        }
        binding.cancelEditButton.setOnClickListener {
            stopPreview()
            finish()
        }
        binding.saveAlarmButton.setOnClickListener {
            stopPreview()
            saveAlarm()
        }
        binding.deleteAlarmButton.setOnClickListener {
            stopPreview()
            if (editingId > 0L) {
                if (!coordinator.delete(editingId)) {
                    Toast.makeText(this, R.string.alarm_save_failed, Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
            }
            finish()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(STATE_EDITING_ID, editingId)
        outState.putInt(STATE_HOUR, binding.timePicker.hour)
        outState.putInt(STATE_MINUTE, binding.timePicker.minute)
        outState.putInt(STATE_DAYS_MASK, daysMask)
        outState.putString(STATE_LABEL, binding.labelInput.text.toString())
        outState.putBoolean(STATE_HAS_RINGTONE_URI, selectedRingtoneUri != null)
        outState.putString(STATE_RINGTONE_URI, selectedRingtoneUri)
        outState.putBoolean(STATE_VIBRATE, binding.vibrateSwitch.isChecked)
        outState.putBoolean(STATE_GENTLE_WAKE, binding.gentleWakeSwitch.isChecked)
        outState.putInt(STATE_SNOOZE_MINUTES, snoozeMinutes)
    }

    override fun onPause() {
        stopPreview()
        super.onPause()
    }

    override fun onDestroy() {
        stopPreview()
        super.onDestroy()
    }

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_RINGTONE || resultCode != RESULT_OK || data == null) return
        val picked: Uri? = if (Build.VERSION.SDK_INT >= 33) {
            data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        } else {
            data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        }
        selectedRingtoneUri = when (picked) {
            null -> AlarmKlaxon.SILENT_URI
            Settings.System.DEFAULT_ALARM_ALERT_URI,
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) -> null
            else -> picked.toString()
        }
        renderRingtone()
    }

    private fun openRingtonePicker() {
        val unlocked = if (Build.VERSION.SDK_INT >= 24) {
            getSystemService(UserManager::class.java)?.isUserUnlocked != false
        } else {
            true
        }
        if (!unlocked) {
            showFallbackToneDialog()
            return
        }
        val existingUri: Uri? = when (selectedRingtoneUri) {
            null -> Settings.System.DEFAULT_ALARM_ALERT_URI
            AlarmKlaxon.SILENT_URI, SynthesizedAlarmTone.SYNTH_URI -> null
            else -> Uri.parse(selectedRingtoneUri)
        }
        val pickerIntent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, getString(R.string.ringtone_picker_title))
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, Settings.System.DEFAULT_ALARM_ALERT_URI)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existingUri)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(pickerIntent, REQ_RINGTONE)
        } catch (_: ActivityNotFoundException) {
            showFallbackToneDialog()
        } catch (_: SecurityException) {
            showFallbackToneDialog()
        }
    }

    private fun showFallbackToneDialog() {
        val labels = arrayOf(
            getString(R.string.ringtone_default),
            getString(R.string.ringtone_builtin),
            getString(R.string.ringtone_silent)
        )
        val values = arrayOf<String?>(null, SynthesizedAlarmTone.SYNTH_URI, AlarmKlaxon.SILENT_URI)
        val checked = values.indexOfFirst { it == selectedRingtoneUri }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(R.string.ringtone_picker_title)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                selectedRingtoneUri = values[which]
                renderRingtone()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showSnoozePicker() {
        val labels = SNOOZE_OPTIONS.map { getString(R.string.snooze_option_minutes, it) }.toTypedArray()
        val checked = SNOOZE_OPTIONS.indexOf(snoozeMinutes).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(R.string.snooze_duration_label)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                snoozeMinutes = SNOOZE_OPTIONS[which]
                renderSnoozeDuration()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun togglePreview() {
        if (previewing) {
            stopPreview()
            return
        }
        if (selectedRingtoneUri == AlarmKlaxon.SILENT_URI) {
            Toast.makeText(this, R.string.ringtone_silent, Toast.LENGTH_SHORT).show()
            return
        }
        previewing = true
        previewKlaxon.start(
            ringtoneUri = selectedRingtoneUri,
            vibrate = false,
            gentleWake = false,
            withVibration = false,
            onAudioWarning = { Toast.makeText(this, R.string.audio_warning, Toast.LENGTH_LONG).show() }
        )
        binding.previewRingtoneButton.text = getString(R.string.ringtone_preview_stop)
    }

    private fun stopPreview() {
        if (!previewing) return
        previewing = false
        previewKlaxon.stop()
        binding.previewRingtoneButton.text = getString(R.string.ringtone_preview)
    }

    private fun saveAlarm() {
        if (selectedRingtoneUri == AlarmKlaxon.SILENT_URI && !binding.vibrateSwitch.isChecked) {
            Toast.makeText(this, R.string.silent_and_no_vibration_warning, Toast.LENGTH_LONG).show()
        }
        val entry = AlarmEntry(
            id = editingId,
            hour = binding.timePicker.hour,
            minute = binding.timePicker.minute,
            daysMask = daysMask,
            enabled = true,
            label = binding.labelInput.text.toString().trim(),
            ringtoneUri = selectedRingtoneUri,
            vibrate = binding.vibrateSwitch.isChecked,
            gentleWake = binding.gentleWakeSwitch.isChecked,
            snoozeMinutes = snoozeMinutes
        )
        val result = coordinator.saveAndSchedule(entry)
        val saved = result.alarm
        if (saved == null) {
            Toast.makeText(this, R.string.alarm_save_failed, Toast.LENGTH_LONG).show()
            return
        }
        // Keep the same record id if the user retries after a scheduling failure.
        editingId = saved.id
        val (message, duration) = if (!saved.enabled || saved.nextTriggerUtc <= 0L) {
            getString(R.string.alarm_saved_disabled) to Toast.LENGTH_SHORT
        } else if (result.schedule == ScheduleOutcome.PERMISSION_REQUIRED) {
            getString(R.string.alarm_saved_needs_exact_permission) to Toast.LENGTH_LONG
        } else if (result.schedule != ScheduleOutcome.ARMED) {
            getString(R.string.alarm_saved_schedule_failed) to Toast.LENGTH_LONG
        } else {
            val parts = NextAlarmFormatter.computeCountdown(saved.nextTriggerUtc, System.currentTimeMillis())
            val countdown = when {
                parts.lessThanOneMinute -> getString(R.string.countdown_less_than_min)
                parts.days > 0 && parts.hours > 0 -> getString(R.string.countdown_days_hours, parts.days, parts.hours)
                parts.days > 0 -> getString(R.string.countdown_days, parts.days)
                parts.hours > 0 && parts.minutes > 0 -> getString(R.string.countdown_hours_minutes, parts.hours, parts.minutes)
                parts.hours > 0 -> getString(R.string.countdown_hours, parts.hours)
                else -> getString(R.string.countdown_minutes, parts.minutes)
            }
            getString(R.string.alarm_saved_countdown, countdown) to Toast.LENGTH_SHORT
        }
        Toast.makeText(this, message, duration).show()
        finish()
    }

    private fun renderDayChips() {
        val selectedLabel = getString(R.string.selected)
        val notSelectedLabel = getString(R.string.not_selected)
        dayChips.forEachIndexed { index, chip ->
            val selected = DaysOfWeek.isSelected(daysMask, index)
            chip.setBackgroundResource(if (selected) R.drawable.bg_day_selected else R.drawable.bg_day_unselected)
            chip.setTextColor(getColor(if (selected) R.color.chip_selected_text else R.color.text_primary))
            chip.contentDescription = getString(
                R.string.day_chip_cd,
                dayFullNames[index],
                if (selected) selectedLabel else notSelectedLabel
            )
        }
    }

    private fun renderRingtone() {
        val title = when (selectedRingtoneUri) {
            null -> getString(R.string.ringtone_default)
            AlarmKlaxon.SILENT_URI -> getString(R.string.ringtone_silent)
            SynthesizedAlarmTone.SYNTH_URI -> getString(R.string.ringtone_builtin)
            else -> resolveRingtoneTitle(selectedRingtoneUri!!)
        }
        binding.ringtoneValueText.text = title
    }

    private fun resolveRingtoneTitle(uriText: String): String {
        return try {
            val ringtone = RingtoneManager.getRingtone(this, Uri.parse(uriText))
            ringtone?.getTitle(this)?.takeIf { it.isNotBlank() } ?: getString(R.string.ringtone_default)
        } catch (_: SecurityException) {
            getString(R.string.ringtone_default)
        } catch (_: RuntimeException) {
            getString(R.string.ringtone_default)
        }
    }

    private fun renderSnoozeDuration() {
        binding.snoozeDurationButton.text =
            resources.getQuantityString(R.plurals.snooze_duration_value, snoozeMinutes, snoozeMinutes)
    }

    @Suppress("DEPRECATION") // API 30–34 only: target 35+ enforces edge-to-edge on Android 15+.
    private fun configureWindow() {
        if (Build.VERSION.SDK_INT in 30..34) window.setDecorFitsSystemWindows(false)
    }

    private fun applyInsets() {
        binding.editRoot.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or
                        WindowInsets.Type.displayCutout() or
                        WindowInsets.Type.ime()
                )
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                view.setPadding(0, 0, 0, 0)
            }
            insets
        }
        binding.editRoot.requestApplyInsets()
    }

    companion object {
        const val EXTRA_ALARM_ID = "alarm_id"
        private const val REQ_RINGTONE = 301
        private val SNOOZE_OPTIONS = listOf(5, 10, 15, 20, 30)
        private const val STATE_EDITING_ID = "state_editing_id"
        private const val STATE_HOUR = "state_hour"
        private const val STATE_MINUTE = "state_minute"
        private const val STATE_DAYS_MASK = "state_days_mask"
        private const val STATE_LABEL = "state_label"
        private const val STATE_HAS_RINGTONE_URI = "state_has_ringtone_uri"
        private const val STATE_RINGTONE_URI = "state_ringtone_uri"
        private const val STATE_VIBRATE = "state_vibrate"
        private const val STATE_GENTLE_WAKE = "state_gentle_wake"
        private const val STATE_SNOOZE_MINUTES = "state_snooze_minutes"
    }
}
