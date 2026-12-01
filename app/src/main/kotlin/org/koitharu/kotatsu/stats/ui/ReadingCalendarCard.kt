package org.koitharu.kotatsu.stats.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.dimensionResource
import org.koitharu.kotatsu.core.ui.dialog.LibrarySectionHeader
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.os.ConfigurationCompat
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.stats.domain.ReadingCalendar
import java.time.DayOfWeek
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

@Composable
internal fun ReadingCalendarCard(
    calendar: ReadingCalendarUiState,
    goal: ReadingGoalUiState,
    onMonth: (Long) -> Unit,
    onRefresh: () -> Unit,
    onGoal: (Int) -> Unit,
) {
    var edit by remember { mutableStateOf(false) }
    StatsCard {
        LibrarySectionHeader(
            title = stringResource(R.string.tsubaki_stats_unified),
            supportingText = stringResource(R.string.tsubaki_stats_coverage),
        )
        Spacer(Modifier.height(12.dp))
        if (!calendar.loading && !calendar.failed) {
            Text(stringResource(R.string.tsubaki_stats_today, durationLabel(calendar.todayMillis)),
                style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.tsubaki_stats_week, durationLabel(calendar.weekMillis)))
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.tsubaki_stats_goal), Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { edit = true }, enabled = !goal.saving) {
                Text(stringResource(R.string.tsubaki_stats_edit_goal))
            }
        }
        if (goal.minutes == 0) {
            Text(stringResource(R.string.tsubaki_stats_goal_off))
        } else {
            Text(stringResource(R.string.tsubaki_stats_goal_minutes, goal.minutes))
            if (!calendar.loading && !calendar.failed) {
                Text(stringResource(R.string.tsubaki_stats_goal_progress,
                    durationLabel(calendar.todayMillis), goal.minutes))
                LinearProgressIndicator(
                    progress = { (calendar.todayMillis.toDouble() / (goal.minutes * 60_000L)).coerceIn(0.0, 1.0).toFloat() },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (ReadingCalendar.goalReached(calendar.todayMillis, goal.minutes)) {
                    Text(stringResource(R.string.tsubaki_stats_goal_reached), color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        if (goal.failed) Text(stringResource(R.string.tsubaki_stats_save_failed), color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(dimensionResource(R.dimen.library_space_section)))
        LibrarySectionHeader(stringResource(R.string.tsubaki_stats_calendar))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = { onMonth(-1L) }, enabled = calendar.month > YearMonth.of(1970, 1)) {
                Text(stringResource(R.string.tsubaki_stats_previous))
            }
            Text(stringResource(R.string.tsubaki_stats_month, calendar.month.year, calendar.month.monthValue),
                modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            TextButton(onClick = { onMonth(1L) }, enabled = calendar.month < YearMonth.from(calendar.today)) {
                Text(stringResource(R.string.tsubaki_stats_next))
            }
        }
        when {
            calendar.loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            calendar.failed -> {
                Text(stringResource(R.string.tsubaki_stats_load_failed), color = MaterialTheme.colorScheme.error)
            }
            else -> CalendarGrid(calendar)
        }
        TextButton(onClick = onRefresh, enabled = !calendar.loading) {
            Text(stringResource(R.string.tsubaki_stats_refresh))
        }
        Text(stringResource(R.string.tsubaki_stats_retention), style = MaterialTheme.typography.bodySmall)
    }
    if (edit) {
        var input by remember(goal.minutes) { mutableStateOf(goal.minutes.toString()) }
        val value = input.toIntOrNull()
        val valid = value != null && value in 0..600
        AlertDialog(
            onDismissRequest = { edit = false },
            title = { Text(stringResource(R.string.tsubaki_stats_goal)) },
            text = {
                Column {
                    Text(stringResource(R.string.tsubaki_stats_goal_hint))
                    OutlinedTextField(value = input,
                        onValueChange = { input = it.filter(Char::isDigit).take(3) },
                        singleLine = true, isError = !valid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text(stringResource(R.string.tsubaki_stats_minutes)) })
                }
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = {
                    value?.let(onGoal)
                    edit = false
                }) { Text(stringResource(R.string.tsubaki_stats_save)) }
            },
            dismissButton = { TextButton(onClick = { edit = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

@Composable
private fun CalendarGrid(calendar: ReadingCalendarUiState) {
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.ROOT
    val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)
    var selectedDate by remember(calendar.month, calendar.today) { mutableStateOf(calendar.today.takeIf { YearMonth.from(it) == calendar.month } ?: calendar.month.atDay(1)) }
    val firstOffset = calendar.month.atDay(1).dayOfWeek.value - 1
    val rows = (firstOffset + calendar.month.lengthOfMonth() + 6) / 7
    val byDate = remember(calendar.days) { calendar.days.associateBy { it.date } }
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth()) {
        DayOfWeek.values().forEach { weekday ->
            Text(weekday.getDisplayName(TextStyle.NARROW, locale), Modifier.weight(1f),
                textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
        }
    }
    repeat(rows) { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(7) { column ->
                val day = row * 7 + column - firstOffset + 1
                if (day !in 1..calendar.month.lengthOfMonth()) {
                    Spacer(Modifier.weight(1f).height(44.dp))
                } else {
                    val date = calendar.month.atDay(day)
                    val duration = byDate[date]?.durationMillis ?: 0L
                    val isFuture = date > calendar.today
                    val isSelected = date == selectedDate
                    val intensity = if (duration > 0) (duration / 7_200_000f).coerceIn(0.20f, 1f) else 0f
                    val background = when {
                        isSelected -> colors.tertiaryContainer
                        isFuture -> colors.surface
                        else -> lerp(colors.surfaceContainerHighest, colors.primaryContainer, intensity)
                    }
                    val description = if (isFuture) stringResource(R.string.tsubaki_stats_future_day, date.format(formatter))
                        else stringResource(R.string.tsubaki_stats_day_detail, date.format(formatter), durationLabel(duration))
                    Box(Modifier.weight(1f).height(44.dp).padding(vertical = 2.dp)
                        .clip(RoundedCornerShape(8.dp)).background(background)
                        .clickable(enabled = !isFuture) { selectedDate = date }
                        .semantics { contentDescription = description; selected = isSelected },
                        contentAlignment = Alignment.Center) {
                        Text(day.toString(), color = if (isSelected) colors.onTertiaryContainer else if (isFuture) colors.onSurfaceVariant else colors.onSurface,
                            style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    Text(stringResource(R.string.tsubaki_stats_day_detail, selectedDate.format(formatter),
        durationLabel(byDate[selectedDate]?.durationMillis ?: 0L)))
    Text(stringResource(R.string.tsubaki_stats_heatmap_hint), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun durationLabel(millis: Long): String {
    val total = millis.coerceAtLeast(0L) / 60_000L
    return if (millis in 1L..59_999L) stringResource(R.string.tsubaki_stats_under_minute)
    else stringResource(R.string.tsubaki_stats_duration, total / 60, total % 60)
}
