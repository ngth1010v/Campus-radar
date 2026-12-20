package io.github.ngth1010v.campusradar.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.ngth1010v.campusradar.R
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Height of the one-line inputs (text, picker, switch), as in Outgo. */
val FieldHeight = 48.dp

/** Space above each stacked input; callers pass Modifier to drop it. */
private val FieldGap = Modifier.padding(top = 8.dp)

/**
 * Screen/tab choice: one pill holding every option; the selected one is tinted and ticked.
 * Outgo's tweak: the tick sits 4dp from its label and the pair is nudged left so it reads centred.
 */
@Composable
fun SegmentedTabs(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val shift by animateDpAsState(if (on) (-3).dp else 0.dp, label = "segmentShift")
            SegmentedButton(
                selected = on,
                onClick = { onSelect(i) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                icon = {
                    SegmentedButtonDefaults.Icon(
                        active = on,
                        activeContent = {
                            Box(Modifier.fillMaxHeight().offset { IntOffset((4.dp + shift).roundToPx(), 0) }, contentAlignment = Alignment.Center) {
                                SegmentedButtonDefaults.ActiveIcon()
                            }
                        },
                    )
                },
                label = { Box(Modifier.offset { IntOffset(shift.roundToPx(), 0) }) { Text(label, maxLines = 1) } },
            )
        }
    }
}

/** An on/off input: [label] on the left, a switch on the right, in a box ([bordered] or plain, like a settings row); the whole box toggles. */
@Composable
fun SwitchField(label: String, checked: Boolean, modifier: Modifier = FieldGap, enabled: Boolean = true, bordered: Boolean = true, onCheckedChange: (Boolean) -> Unit) {
    val shape = if (bordered) OutlinedTextFieldDefaults.shape else MaterialTheme.shapes.small
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().heightIn(min = FieldHeight).clip(shape)
            .then(if (bordered) Modifier.border(OutlinedTextFieldDefaults.UnfocusedBorderThickness, MaterialTheme.colorScheme.outline, shape) else Modifier)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(start = if (bordered) 16.dp else 0.dp, end = if (bordered) 12.dp else 0.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        // Drawn at 75% (Outgo's editor switch); the box handles the toggle and its semantics.
        Switch(checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.size(39.dp, 24.dp).scale(0.75f))
    }
}

/** A one-line outlined text field [FieldHeight] tall; the label sits inside while empty and floats onto the border. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = FieldGap,
    readOnly: Boolean = false,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = OutlinedTextFieldDefaults.colors()
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().height(FieldHeight),
        readOnly = readOnly,
        singleLine = true,
        textStyle = LocalTextStyle.current.merge(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = keyboardOptions,
        visualTransformation = visualTransformation,
        interactionSource = interaction,
        decorationBox = { inner ->
            OutlinedTextFieldDefaults.DecorationBox(
                value = value, innerTextField = inner, enabled = true, singleLine = true,
                visualTransformation = visualTransformation, interactionSource = interaction, isError = isError,
                label = { Text(label, maxLines = 1) }, trailingIcon = trailingIcon,
                // 12dp above and below a 24dp line: 48dp in all.
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                container = { OutlinedTextFieldDefaults.ContainerBox(true, isError, interaction, colors) },
            )
        },
    )
}

/** A bordered row with a small [label] on its top-left border showing [value]; a tap calls [onClick]. */
@Composable
fun PickerField(label: String, value: String, onClick: () -> Unit, modifier: Modifier = FieldGap, icon: Int = R.drawable.ph_caret_down, enabled: Boolean = true) {
    // ModulateAlpha: an offscreen layer would clip the label sitting on the top border.
    Box(modifier.graphicsLayer(alpha = if (enabled) 1f else 0.38f, compositingStrategy = CompositingStrategy.ModulateAlpha)) {
        InputField(value, {}, label, Modifier, readOnly = true, trailingIcon = {
            Icon(painterResource(icon), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        })
        // Over the field: the read-only text would otherwise take the tap and show a cursor.
        Box(Modifier.matchParentSize().clip(OutlinedTextFieldDefaults.shape).clickable(enabled = enabled, onClick = onClick))
    }
}

/** Radio-style choice: a [PickerField] that opens a bottom sheet of the [options]. */
@Composable
fun <T> ChoiceField(label: String, options: List<T>, selected: T, optionLabel: @Composable (T) -> String, modifier: Modifier = FieldGap, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    PickerField(label, optionLabel(selected), { open = true }, modifier)
    if (open) OptionSheet(label, options, selected, optionLabel, onSelect = { open = false; onSelect(it) }, onDismiss = { open = false })
}

/** A bottom sheet of radio rows; picking one calls [onSelect]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> OptionSheet(title: String, options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
            options.forEach { o ->
                Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable { onSelect(o) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(o == selected, onClick = { onSelect(o) })
                    Text(label(o), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

private val dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy")
private val dateTimeFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")

/**
 * A date (and, with [withTime], time) input: the system date picker, then the time picker.
 * [clearable] adds an × that sets it back to null. While empty, the pickers open at [from] (default: now).
 */
@Composable
fun DateTimeField(
    label: String, value: LocalDateTime?, withTime: Boolean, modifier: Modifier = FieldGap, clearable: Boolean = true,
    from: LocalDateTime? = null, onChange: (LocalDateTime?) -> Unit,
) {
    val ctx = LocalContext.current
    val shown = value?.format(if (withTime) dateTimeFormat else dateFormat).orEmpty()
    fun pick() {
        val base = value ?: from ?: LocalDateTime.now().withMinute(0)
        DatePickerDialog(ctx, { _, y, m, d ->
            val date = base.withYear(y).withMonth(m + 1).withDayOfMonth(d)
            if (!withTime) onChange(date.toLocalDate().atStartOfDay())
            else TimePickerDialog(ctx, { _, h, min -> onChange(date.withHour(h).withMinute(min)) }, base.hour, base.minute, true).show()
        }, base.year, base.monthValue - 1, base.dayOfMonth).show()
    }
    Box(modifier) {
        InputField(shown, {}, label, Modifier, readOnly = true)
        Box(Modifier.matchParentSize().clip(OutlinedTextFieldDefaults.shape).clickable(onClick = ::pick))
        if (clearable && value != null) {
            IconButton(onClick = { onChange(null) }, modifier = Modifier.align(Alignment.CenterEnd)) {
                Icon(painterResource(R.drawable.ph_x), stringResource(R.string.clear), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A settings section title: small, in the theme color. */
@Composable
fun SectionLabel(text: String) =
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 4.dp).semantics { heading() })

/** A tappable settings row: title, a gray subtitle under it, and a chevron when it opens something. */
@Composable
fun SettingRow(title: String, subtitle: String?, onClick: (() -> Unit)?, titleColor: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = titleColor)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onClick != null) Icon(painterResource(R.drawable.ph_caret_right), null, Modifier.padding(start = 8.dp).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
