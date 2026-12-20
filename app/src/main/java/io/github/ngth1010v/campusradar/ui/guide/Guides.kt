package io.github.ngth1010v.campusradar.ui.guide

import android.content.Intent
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.ImageView
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.ngth1010v.campusradar.BuildConfig
import io.github.ngth1010v.campusradar.R
import io.github.ngth1010v.campusradar.llm.ProviderId
import io.github.ngth1010v.campusradar.ui.LocalAppContainer
import io.github.ngth1010v.campusradar.ui.SettingRow
import io.github.ngth1010v.campusradar.ui.openUrl
import io.github.ngth1010v.campusradar.ui.settings.AiSettings
import io.github.ngth1010v.campusradar.ui.settings.selectProvider
import kotlinx.coroutines.launch

/** Every guide, in the order "How to use the app" lists them. The question doubles as the popup title. */
enum class Guide(@StringRes val question: Int) {
    AI(R.string.guide_q_ai),
    BATTERY(R.string.guide_q_battery),
    CALENDAR(R.string.guide_q_calendar),
    BACKUP(R.string.guide_q_backup),
    WHAT_SENT(R.string.settings_what_sent),
}

/**
 * One step: a phone screenshot or GIF from assets/guide/<media>.(gif|webp|png), then text, then extra UI.
 * Missing media shows a labelled placeholder in debug builds and nothing in release.
 */
private class Step(val media: String?, @StringRes val text: Int?, val extra: (@Composable () -> Unit)? = null)

private fun steps(guide: Guide): List<Step> = when (guide) {
    Guide.AI -> error("AI has its own flow")
    Guide.BATTERY -> listOf(Step("battery_1", null) { OemTips() })
    Guide.CALENDAR -> listOf(
        Step("calendar_1", R.string.guide_cal_1),
        Step("calendar_2", R.string.guide_cal_2),
        Step("calendar_3", R.string.guide_cal_3),
    )
    Guide.BACKUP -> listOf(Step("backup_1", R.string.guide_backup_1), Step("backup_2", R.string.guide_backup_2))
    Guide.WHAT_SENT -> listOf(Step(null, R.string.sent_body))
}

/** The question list from Settings > About. Closing a guide comes back here. */
@Composable
fun GuideMenuDialog(onDismiss: () -> Unit) {
    var open by remember { mutableStateOf<Guide?>(null) }
    open?.let { GuideDialog(it) { open = null }; return }
    GuideShell(stringResource(R.string.guide_menu_title), onDismiss, buttons = {
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
    }) {
        Guide.entries.forEach { g -> SettingRow(stringResource(g.question), null, onClick = { open = g }) }
    }
}

@Composable
fun GuideDialog(guide: Guide, onDismiss: () -> Unit) {
    if (guide == Guide.AI) { AiGuide(onDismiss); return }
    val steps = remember(guide) { steps(guide) }
    var i by remember(guide) { mutableIntStateOf(0) }
    val step = steps[i]
    GuideShell(stringResource(guide.question), onDismiss, counter = if (steps.size > 1) "${i + 1}/${steps.size}" else null, buttons = {
        TextButton(onClick = { if (i == 0) onDismiss() else i-- }) { Text(stringResource(R.string.back)) }
        Button(onClick = { if (i == steps.lastIndex) onDismiss() else i++ }) {
            Text(stringResource(if (i == steps.lastIndex) R.string.done else R.string.next))
        }
    }) {
        step.media?.let { GuideMedia(it) }
        step.text?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
        step.extra?.invoke()
    }
}

/** Step 1 shows how to get a free Gemini key; step 2 is the AI settings. "I have other key" lands on step 2 with Claude picked. */
@Composable
private fun AiGuide(onDismiss: () -> Unit) {
    val c = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    var i by remember { mutableIntStateOf(0) }
    fun goTo(p: ProviderId) = scope.launch { c.selectProvider(p); i = 1 }
    if (i == 0) GuideShell(stringResource(Guide.AI.question), onDismiss, counter = "1/2", buttons = {
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.back)) }
        TextButton(onClick = { goTo(ProviderId.ANTHROPIC) }) { Text(stringResource(R.string.guide_ai_other_key)) }
        Button(onClick = { goTo(ProviderId.GEMINI) }) { Text(stringResource(R.string.next)) }
    }) {
        GuideMedia("ai_1")
        Text(stringResource(R.string.guide_key_1), style = MaterialTheme.typography.bodyMedium)
        listOf(R.string.guide_key_2, R.string.guide_key_3, R.string.guide_key_4, R.string.guide_key_5).forEachIndexed { n, s ->
            Text("${n + 1}. ${stringResource(s)}", style = MaterialTheme.typography.bodyMedium)
        }
    } else GuideShell(stringResource(Guide.AI.question), onDismiss, counter = "2/2", buttons = {
        TextButton(onClick = { i = 0 }) { Text(stringResource(R.string.back)) }
        Button(onClick = onDismiss) { Text(stringResource(R.string.done)) }
    }) {
        AiSettings(compact = true, intro = { ProviderIntro(it) })
        Text(stringResource(R.string.guide_key_6), style = MaterialTheme.typography.bodySmall)
    }
}

/** A short "where do I get a key" line for the picked service, with a link to its key page. */
@Composable
private fun ProviderIntro(p: ProviderId) {
    val ctx = LocalContext.current
    val (text, url) = when (p) {
        ProviderId.GEMINI -> R.string.guide_intro_gemini to "https://aistudio.google.com/apikey"
        ProviderId.ANTHROPIC -> R.string.guide_intro_anthropic to "https://console.anthropic.com/settings/keys"
        ProviderId.OPENAI -> R.string.guide_intro_openai to "https://platform.openai.com/api-keys"
        ProviderId.DEMO -> return
    }
    Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
    OutlinedButton(onClick = { openUrl(ctx, url) }) { Text(url.removePrefix("https://").substringBefore('/')) }
}

/** Centered popup: title (+ step counter), scrolling body, button row at the bottom. */
@Composable
private fun GuideShell(
    title: String,
    onDismiss: () -> Unit,
    counter: String? = null,
    buttons: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.fillMaxWidth(0.92f).heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.9f),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    counter?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) { content() }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) { buttons() }
            }
        }
    }
}

private val MEDIA_EXTS = listOf("gif", "webp", "png")

/** A phone screenshot or GIF. GIFs animate on Android 9+; older phones show the first frame. */
@Composable
private fun GuideMedia(name: String) {
    val ctx = LocalContext.current
    // ponytail: decoded on the main thread; fine for small assets, move to a coroutine if GIFs get big.
    val drawable = remember(name) {
        MEDIA_EXTS.firstNotNullOfOrNull { ext ->
            val path = "guide/$name.$ext"
            runCatching<Drawable> {
                if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeDrawable(ImageDecoder.createSource(ctx.assets, path))
                else ctx.assets.open(path).use { Drawable.createFromStream(it, path)!! }
            }.getOrNull()
        }
    }
    if (drawable == null) {
        if (BuildConfig.DEBUG) Box(Modifier.fillMaxWidth().height(300.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            Text("assets/guide/$name.gif", style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { MediaView(drawable) }
}

@Composable
private fun MediaView(drawable: Drawable) {
    AndroidView(
        factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
        update = { iv ->
            iv.setImageDrawable(drawable)
            if (Build.VERSION.SDK_INT >= 28) (drawable as? AnimatedImageDrawable)?.start()
        },
        // As big as the popup allows: full width at the media's own shape, at most 65% of the screen tall.
        modifier = Modifier
            .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.65f)
            .aspectRatio(drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight)
            .clip(MaterialTheme.shapes.medium),
    )
}

@Composable
fun OemTips() {
    val ctx = LocalContext.current
    Text(stringResource(R.string.oem_intro), style = MaterialTheme.typography.bodyMedium)
    val tip = when (Build.MANUFACTURER.lowercase()) {
        "xiaomi", "redmi", "poco" -> R.string.oem_xiaomi
        "oppo", "realme", "oneplus" -> R.string.oem_oppo
        "samsung" -> R.string.oem_samsung
        "vivo" -> R.string.oem_vivo
        "huawei", "honor" -> R.string.oem_huawei
        else -> R.string.oem_other
    }
    Text(stringResource(tip), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 12.dp))
    OutlinedButton(onClick = { runCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } }) {
        Text(stringResource(R.string.oem_open_battery))
    }
    TextButton(onClick = {
        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))
    }) { Text(stringResource(R.string.oem_open_app)) }
    TextButton(onClick = { openUrl(ctx, "https://dontkillmyapp.com/" + Build.MANUFACTURER.lowercase()) }) { Text(stringResource(R.string.oem_more)) }
}
