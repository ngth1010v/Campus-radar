package io.github.ngth1010v.campusradar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.ngth1010v.campusradar.CampusRadarApp
import io.github.ngth1010v.campusradar.R
import io.github.ngth1010v.campusradar.data.repo.SettingRepository.Keys
import kotlinx.coroutines.launch
import android.graphics.Color as AndroidColor

/** Outgo's palette: 5 rows of 15 hues, lightest to darkest. */
private val Palette = intArrayOf(
    0xFFFCD0D2.toInt(), 0xFFFFE6C0.toInt(), 0xFFFFFACE.toInt(), 0xFFF2F6CE.toInt(), 0xFFD2EAD3.toInt(),
    0xFFB8E6DE.toInt(), 0xFFC0EEF4.toInt(), 0xFFC0EAFC.toInt(), 0xFFC8DFFC.toInt(), 0xFFCFD4EC.toInt(),
    0xFFD9CEED.toInt(), 0xFFE6C9EC.toInt(), 0xFFFAC7D8.toInt(), 0xFFDED4D2.toInt(), 0xFFE6E6E6.toInt(),
    0xFFFAA1A4.toInt(), 0xFFFFCC80.toInt(), 0xFFFFF59D.toInt(), 0xFFE6EE9C.toInt(), 0xFFA5D6A7.toInt(),
    0xFF70CCBD.toInt(), 0xFF80DEEA.toInt(), 0xFF81D4FA.toInt(), 0xFF90BFF9.toInt(), 0xFF9FA8DA.toInt(),
    0xFFB39DDB.toInt(), 0xFFCE93D8.toInt(), 0xFFF48FB1.toInt(), 0xFFBCAAA4.toInt(), 0xFFCCCCCC.toInt(),
    0xFFF7525F.toInt(), 0xFFFFA726.toInt(), 0xFFFFEE58.toInt(), 0xFFD4E157.toInt(), 0xFF66BB6A.toInt(),
    0xFF22AB94.toInt(), 0xFF26C6DA.toInt(), 0xFF29B6F6.toInt(), 0xFF3179F5.toInt(), 0xFF5C6BC0.toInt(),
    0xFF7E57C2.toInt(), 0xFFAB47BC.toInt(), 0xFFEC407A.toInt(), 0xFF8D6E63.toInt(), 0xFF666666.toInt(),
    0xFFBC3640.toInt(), 0xFFF27C13.toInt(), 0xFFFAB638.toInt(), 0xFFABAC37.toInt(), 0xFF408C45.toInt(),
    0xFF116F5F.toInt(), 0xFF13939F.toInt(), 0xFF1586C8.toInt(), 0xFF1E56C7.toInt(), 0xFF3B479F.toInt(),
    0xFF5839AA.toInt(), 0xFF7A2EA4.toInt(), 0xFFBA2764.toInt(), 0xFF664A43.toInt(), 0xFF333333.toInt(),
    0xFF801922.toInt(), 0xFFE65100.toInt(), 0xFFF57F17.toInt(), 0xFF827717.toInt(), 0xFF1B5E20.toInt(),
    0xFF00332A.toInt(), 0xFF006064.toInt(), 0xFF01579B.toInt(), 0xFF0C3299.toInt(), 0xFF1A237E.toInt(),
    0xFF311B92.toInt(), 0xFF4A148C.toInt(), 0xFF880E4F.toInt(), 0xFF3E2723.toInt(), 0xFF000000.toInt(),
)
private const val COLUMNS = 15
private val SwatchShape = RoundedCornerShape(4.dp)
private val HueColors = (0..6).map { Color.hsv(it * 60f % 360f, 1f, 1f) }

/**
 * Outgo's color sheet: Palette (a [defaultLabel] row that picks null, then the swatch grid) and
 * Custom (hue/saturation/brightness picker with a hex field, applied by OK).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ColorPickerSheet(selected: Int?, onSelect: (Int?) -> Unit, onDismiss: () -> Unit, defaultLabel: String) {
    val settings = LocalAppContainer.current.settingRepository
    // The app's scope for writes: the sheet (and its own scope) closes right after a pick.
    val appScope = (LocalContext.current.applicationContext as CampusRadarApp).appScope
    val saved by remember { settings.observe(Keys.CUSTOM_COLORS) }.collectAsState(initial = null)
    val recent = saved?.split(',')?.mapNotNull { it.toIntOrNull() }.orEmpty()
    fun saveRecent(colors: List<Int>) = appScope.launch { settings.put(Keys.CUSTOM_COLORS, colors.take(COLUMNS).joinToString(",")) }
    var custom by remember { mutableIntStateOf(if (selected != null && selected !in Palette) 1 else 0) }
    var editing by remember { mutableStateOf(false) }
    // The Custom tab's starting color: a tap on "My custom colors" there reloads the picker with it.
    var customStart by remember { mutableIntStateOf(selected ?: Palette[38]) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp).navigationBarsPadding()) {
            Text(stringResource(R.string.choose_color), style = MaterialTheme.typography.titleMedium)
            SegmentedTabs(
                listOf(stringResource(R.string.color_palette), stringResource(R.string.color_custom)), custom, { custom = it },
                Modifier.padding(top = 12.dp, bottom = 12.dp),
            )
            if (custom == 1) {
                key(customStart) {
                    CustomColorPicker(customStart) { color ->
                        if (color !in Palette) saveRecent(listOf(color) + (recent - color))
                        onSelect(color)
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth().clickable { onSelect(null) }.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = selected == null, onClick = { onSelect(null) })
                    Text(defaultLabel, modifier = Modifier.padding(start = 8.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Palette.toList().chunked(COLUMNS).forEach { SwatchRow(it, selected, onSelect = onSelect) }
                }
            }
            if (recent.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.color_recent), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    TextButton(onClick = { editing = !editing }) { Text(stringResource(if (editing) R.string.done else R.string.color_edit), maxLines = 1) }
                }
                SwatchRow(recent, if (editing) null else if (custom == 1) customStart else selected, removing = editing) { color ->
                    when {
                        editing -> { if (recent.size == 1) editing = false; saveRecent(recent - color) }
                        custom == 1 -> customStart = color
                        else -> onSelect(color)
                    }
                }
            }
        }
    }
}

@Composable
private fun SwatchRow(colors: List<Int>, selected: Int?, removing: Boolean = false, onSelect: (Int) -> Unit) {
    val deleteLabel = stringResource(R.string.delete)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        colors.forEach { swatch ->
            val on = swatch == selected
            Box(
                Modifier.weight(1f).aspectRatio(1f)
                    .background(Color(swatch), SwatchShape)
                    .border(if (on) 2.dp else 1.dp, if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant, SwatchShape)
                    .clickable(onClickLabel = if (removing) deleteLabel else null) { onSelect(swatch) },
                contentAlignment = Alignment.Center,
            ) {
                if (on || removing) Icon(
                    painterResource(if (removing) R.drawable.ph_x else R.drawable.ph_check), if (removing) deleteLabel else null, Modifier.fillMaxSize(0.7f),
                    tint = if (Color(swatch).luminance() > 0.5f) Color.Black else Color.White,
                )
            }
        }
        // A short row (custom colors) keeps the grid's swatch size.
        repeat(COLUMNS - colors.size) { Spacer(Modifier.weight(1f)) }
    }
}

private fun hexOf(color: Int): String = "%06X".format(color and 0xFFFFFF)

/** Calls [onPosition] on the press and each move of a drag, consuming them so the sheet behind doesn't drag too. */
private suspend fun PointerInputScope.trackDrag(onPosition: (Offset) -> Unit) = awaitEachGesture {
    val down = awaitFirstDown()
    down.consume()
    onPosition(down.position)
    drag(down.id) { it.consume(); onPosition(it.position) }
}

/** Saturation/brightness square, hue bar, then preview, hex field and OK. The hue is kept apart so a gray doesn't lose it. */
@Composable
private fun CustomColorPicker(initial: Int, onDone: (Int) -> Unit) {
    val start = remember { FloatArray(3).also { AndroidColor.colorToHSV(initial, it) } }
    var hue by remember { mutableFloatStateOf(start[0]) }
    var sat by remember { mutableFloatStateOf(start[1]) }
    var value by remember { mutableFloatStateOf(start[2]) }
    var hex by remember { mutableStateOf(hexOf(initial)) }
    val color = AndroidColor.HSVToColor(floatArrayOf(hue, sat, value))
    val syncHex by rememberUpdatedState({ hex = hexOf(AndroidColor.HSVToColor(floatArrayOf(hue, sat, value))) })
    val hueColor = Color.hsv(hue, 1f, 1f)
    val svLabel = stringResource(R.string.color_saturation_value)
    val hueLabel = stringResource(R.string.color_hue)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f).clip(RoundedCornerShape(8.dp))
                .semantics { contentDescription = svLabel }
                .pointerInput(Unit) {
                    trackDrag { p ->
                        sat = (p.x / size.width).coerceIn(0f, 1f)
                        value = 1f - (p.y / size.height).coerceIn(0f, 1f)
                        syncHex()
                    }
                }
                .drawWithContent {
                    drawRect(Brush.horizontalGradient(listOf(Color.White, hueColor)))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    val c = Offset(sat * size.width, (1f - value) * size.height)
                    drawCircle(Color.Black.copy(alpha = 0.5f), 11.dp.toPx(), c, style = Stroke(1.dp.toPx()))
                    drawCircle(Color.White, 9.dp.toPx(), c, style = Stroke(3.dp.toPx()))
                },
        )
        Box(
            Modifier.fillMaxWidth().height(28.dp)
                .semantics { contentDescription = hueLabel }
                .pointerInput(Unit) {
                    trackDrag { p ->
                        hue = (p.x / size.width).coerceIn(0f, 1f) * 359.99f
                        syncHex()
                    }
                }
                .drawWithContent {
                    drawRoundRect(Brush.horizontalGradient(HueColors), cornerRadius = CornerRadius(6.dp.toPx()))
                    val w = 6.dp.toPx()
                    val x = (hue / 360f * size.width - w / 2).coerceIn(0f, size.width - w)
                    drawRoundRect(Color.White, Offset(x, 0f), Size(w, size.height), CornerRadius(3.dp.toPx()), Stroke(3.dp.toPx()))
                    drawRoundRect(Color.Black.copy(alpha = 0.5f), Offset(x - 2.dp.toPx(), -1f), Size(w + 4.dp.toPx(), size.height + 2f), CornerRadius(4.dp.toPx()), Stroke(1.dp.toPx()))
                },
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).background(Color(color), CircleShape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
            OutlinedTextField(
                value = hex,
                onValueChange = { text ->
                    hex = text.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }.take(6)
                    if (hex.length == 6) {
                        val hsv = FloatArray(3).also { AndroidColor.colorToHSV(hex.toInt(16) or 0xFF000000.toInt(), it) }
                        if (hsv[1] > 0f) hue = hsv[0]
                        sat = hsv[1]
                        value = hsv[2]
                    }
                },
                prefix = { Text("#") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { onDone(color) }),
                modifier = Modifier.weight(1f),
            )
            Button(onClick = { onDone(color) }) { Text(stringResource(R.string.ok), maxLines = 1) }
        }
    }
}
