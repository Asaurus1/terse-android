package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.domain.TaskDestination
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

@Composable
fun rememberShimmerTextBrush(baseColor: Color, highlightColor: Color = baseColor.copy(alpha = 1f)): Brush {
    val transition = rememberInfiniteTransition(label = "previewShimmer")
    val shift by transition.animateFloat(
        initialValue = -220f,
        targetValue = 420f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmerShift",
    )
    return Brush.linearGradient(
        colors = listOf(baseColor.copy(alpha = 0.42f), highlightColor, baseColor.copy(alpha = 0.42f)),
        start = Offset(shift, 0f),
        end = Offset(shift + 150f, 32f),
    )
}

@Composable
fun TokenChip(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    isShimmering: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val textStyle: TextStyle = if (isShimmering) {
        MaterialTheme.typography.labelMedium.copy(
            brush = rememberShimmerTextBrush(
                baseColor = contentColor,
                highlightColor = contentColor,
            ),
        )
    } else {
        MaterialTheme.typography.labelMedium.copy(color = contentColor)
    }

    val content: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isShimmering) contentColor.copy(alpha = 0.72f) else contentColor,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = textStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(10.dp),
            color = containerColor,
            modifier = modifier.minimumInteractiveComponentSize(),
        ) {
            content()
        }
    } else {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = containerColor,
            modifier = modifier,
        ) {
            content()
        }
    }
}

@Composable
fun DestinationSegmentToggle(
    selected: TaskDestination,
    onSelect: (TaskDestination) -> Unit,
    modifier: Modifier = Modifier,
    tasksLabel: String = "Tasks",
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        DestinationOption(
            label = "Calendar",
            icon = if (selected == TaskDestination.CALENDAR) Icons.Rounded.CalendarMonth else Icons.Outlined.CalendarMonth,
            isSelected = selected == TaskDestination.CALENDAR,
            selectedContainer = MaterialTheme.colorScheme.primary,
            selectedContent = MaterialTheme.colorScheme.onPrimary,
            onClick = { onSelect(TaskDestination.CALENDAR) },
            modifier = Modifier
                .weight(1f)
                .testTag("dest_toggle_calendar"),
        )
        DestinationOption(
            label = tasksLabel,
            icon = if (selected == TaskDestination.TASKS) Icons.Rounded.TaskAlt else Icons.Outlined.TaskAlt,
            isSelected = selected == TaskDestination.TASKS,
            selectedContainer = MaterialTheme.colorScheme.secondary,
            selectedContent = MaterialTheme.colorScheme.onSecondary,
            onClick = { onSelect(TaskDestination.TASKS) },
            modifier = Modifier
                .weight(1f)
                .testTag("dest_toggle_tasks"),
        )
    }
}

@Composable
private fun DestinationOption(
    label: String,
    icon: ImageVector,
    isSelected: Boolean,
    selectedContainer: Color,
    selectedContent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg by animateColorAsState(
        targetValue = if (isSelected) selectedContainer else Color.Transparent,
        label = "destBg",
    )
    val fg by animateColorAsState(
        targetValue = if (isSelected) selectedContent else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "destFg",
    )
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(11.dp),
        color = bg,
        modifier = modifier.minimumInteractiveComponentSize(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = fg,
                maxLines = 1,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TempoDatePickerDialog(
    initialDate: LocalDate?,
    onDismiss: () -> Unit,
    onDateSelected: (LocalDate) -> Unit,
) {
    val initialMillis = (initialDate ?: LocalDate.now())
        .atStartOfDay(ZoneOffset.UTC)
        .toInstant()
        .toEpochMilli()
    val state = rememberDatePickerState(initialSelectedDateMillis = initialMillis)

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = state.selectedDateMillis
                    if (millis != null) {
                        val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        onDateSelected(picked)
                    }
                    onDismiss()
                },
            ) { Text("Set date") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    ) {
        DatePicker(state = state)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TempoTimePickerDialog(
    initialTime: LocalTime?,
    onDismiss: () -> Unit,
    onTimeSelected: (LocalTime) -> Unit,
) {
    val seed = initialTime ?: LocalTime.of(9, 0)
    val state = rememberTimePickerState(
        initialHour = seed.hour,
        initialMinute = seed.minute,
        is24Hour = false,
    )

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Pick time",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp),
                )
                TimePicker(state = state)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Spacer(modifier = Modifier.width(8.dp))
                    TextButton(
                        onClick = {
                            onTimeSelected(LocalTime.of(state.hour, state.minute))
                            onDismiss()
                        },
                    ) { Text("Set time") }
                }
            }
        }
    }
}
