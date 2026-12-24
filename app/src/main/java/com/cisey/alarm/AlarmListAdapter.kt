package com.cisey.alarm

import android.content.Context
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import com.cisey.alarm.databinding.ItemAlarmBinding
import java.util.Calendar

internal class AlarmListAdapter(
    private val context: Context,
    private val onEdit: (AlarmEntry) -> Unit,
    private val onToggle: (AlarmEntry, Boolean) -> Unit
) : BaseAdapter() {
    private val inflater = LayoutInflater.from(context)
    private var items: List<AlarmEntry> = emptyList()

    private val dayShorts = listOf(
        context.getString(R.string.day_mon_short),
        context.getString(R.string.day_tue_short),
        context.getString(R.string.day_wed_short),
        context.getString(R.string.day_thu_short),
        context.getString(R.string.day_fri_short),
        context.getString(R.string.day_sat_short),
        context.getString(R.string.day_sun_short)
    )

    fun submit(newItems: List<AlarmEntry>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun getCount(): Int = items.size

    override fun getItem(position: Int): AlarmEntry = items[position]

    override fun getItemId(position: Int): Long = items[position].id

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val binding = if (convertView == null) {
            ItemAlarmBinding.inflate(inflater, parent, false).also { it.root.tag = it }
        } else {
            convertView.tag as ItemAlarmBinding
        }

        val alarm = getItem(position)
        val is24Hour = DateFormat.is24HourFormat(context)
        val amLabel = context.getString(R.string.am_label)
        val pmLabel = context.getString(R.string.pm_label)
        val timeText = NextAlarmFormatter.formatClockTime(alarm.hour, alarm.minute, is24Hour, amLabel, pmLabel)
        val daysText = NextAlarmFormatter.formatDaysSummary(
            daysMask = alarm.daysMask,
            dayShortNames = dayShorts,
            onceLabel = context.getString(R.string.alarm_once),
            everyDayLabel = context.getString(R.string.alarm_every_day),
            weekdaysLabel = context.getString(R.string.alarm_weekdays),
            weekendsLabel = context.getString(R.string.alarm_weekends)
        )
        val metaText = if (alarm.label.isNotBlank()) {
            context.getString(R.string.alarm_meta_with_label, alarm.label, daysText)
        } else {
            daysText
        }

        binding.alarmTimeText.text = timeText
        binding.alarmTimeText.setTextColor(
            context.getColor(if (alarm.enabled) R.color.text_primary else R.color.text_secondary)
        )
        binding.alarmMetaText.text = metaText
        binding.alarmDetailsArea.contentDescription =
            context.getString(R.string.alarm_details_cd, timeText, metaText)
        binding.alarmDetailsArea.setOnClickListener { onEdit(alarm) }

        val now = System.currentTimeMillis()
        if (alarm.enabled && alarm.snoozeUntilUtc > now) {
            val cal = Calendar.getInstance().apply { timeInMillis = alarm.snoozeUntilUtc }
            val snoozeClock = NextAlarmFormatter.formatClockTime(
                cal.get(Calendar.HOUR_OF_DAY),
                cal.get(Calendar.MINUTE),
                is24Hour,
                amLabel,
                pmLabel
            )
            binding.alarmSnoozeBadge.text = context.getString(R.string.alarm_row_snoozed, snoozeClock)
            binding.alarmSnoozeBadge.visibility = View.VISIBLE
        } else {
            binding.alarmSnoozeBadge.visibility = View.GONE
        }

        binding.alarmToggleSwitch.setOnCheckedChangeListener(null)
        binding.alarmToggleSwitch.isChecked = alarm.enabled
        binding.alarmToggleSwitch.contentDescription = context.getString(R.string.alarm_switch_cd, timeText)
        binding.alarmToggleSwitch.setOnCheckedChangeListener { _, checked ->
            onToggle(alarm, checked)
        }

        return binding.root
    }
}
