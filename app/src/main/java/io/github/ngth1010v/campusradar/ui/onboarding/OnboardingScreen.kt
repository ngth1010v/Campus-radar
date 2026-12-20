package io.github.ngth1010v.campusradar.ui.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ngth1010v.campusradar.R
import io.github.ngth1010v.campusradar.data.repo.SettingRepository.Defaults
import io.github.ngth1010v.campusradar.data.repo.SettingRepository.Keys
import io.github.ngth1010v.campusradar.ui.LocalAppContainer
import io.github.ngth1010v.campusradar.ui.guide.Guide
import io.github.ngth1010v.campusradar.ui.guide.GuideDialog
import io.github.ngth1010v.campusradar.ui.guide.OemTips
import io.github.ngth1010v.campusradar.ui.openUrl
import io.github.ngth1010v.campusradar.ui.settings.AiSettings
import io.github.ngth1010v.campusradar.ui.settings.PRIVACY_URL
import io.github.ngth1010v.campusradar.ui.sources.AddSourceContent
import kotlinx.coroutines.launch

/** Six steps: welcome, consent, first page, AI key, notifications, battery. Only consent is required. */
@Composable
fun OnboardingScreen() {
    val c = LocalAppContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableIntStateOf(0) }
    var keyGuide by remember { mutableStateOf(false) }
    val sourceCount by remember { c.sourceRepository.observeAll() }.collectAsState(initial = emptyList())
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { step++ }

    BackHandler(enabled = step > 0) { step-- }
    if (keyGuide) GuideDialog(Guide.AI) { keyGuide = false }

    fun finish() = scope.launch {
        c.settingRepository.put(Keys.ONBOARDING_DONE, true)
        c.syncScheduler.ensurePeriodic()
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // Six short dashes; the ones done and the current one are filled.
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            repeat(STEPS) { i ->
                Box(
                    Modifier.weight(1f).height(4.dp).background(
                        if (i <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape,
                    ),
                )
            }
        }
        when (step) {
            0 -> {
                Spacer(Modifier.padding(top = 40.dp))
                Title(stringResource(R.string.onb_welcome_title))
                Text(stringResource(R.string.onb_welcome_body), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.not_official), style = MaterialTheme.typography.bodySmall)
                Button(onClick = { step = 1 }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.next)) }
            }
            1 -> {
                Title(stringResource(R.string.onb_consent_title))
                Text(stringResource(R.string.onb_consent_body), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { openUrl(ctx, PRIVACY_URL) }) { Text(stringResource(R.string.onb_read_policy)) }
                Button(onClick = {
                    scope.launch {
                        c.settingRepository.put(Keys.CONSENT_VERSION, Defaults.CONSENT_VERSION)
                        c.settingRepository.put(Keys.CONSENT_AT, System.currentTimeMillis().toString())
                        step = 2
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.onb_agree)) }
            }
            2 -> {
                Title(stringResource(R.string.onb_add_title))
                Text(stringResource(R.string.onb_add_body))
                if (sourceCount.isEmpty()) AddSourceContent("", onAdded = { step = 3 })
                else sourceCount.forEach { Text("✓ " + it.label) }
                Nav(onSkip = { step = 3 }, onNext = if (sourceCount.isNotEmpty()) ({ step = 3 }) else null)
            }
            3 -> {
                Title(stringResource(R.string.onb_ai_title))
                AiSettings(compact = true)
                TextButton(onClick = { keyGuide = true }) { Text(stringResource(R.string.guide_q_ai)) }
                Nav(onSkip = { step = 4 }, onNext = { step = 4 })
            }
            4 -> {
                Title(stringResource(R.string.onb_notif_title))
                Text(stringResource(R.string.onb_notif_body))
                Button(onClick = {
                    if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else step = 5
                }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.onb_notif_allow)) }
                Nav(onSkip = { step = 5 }, onNext = null)
            }
            else -> {
                Title(stringResource(R.string.onb_battery_title))
                Text(stringResource(R.string.onb_battery_body))
                OemTips()
                Button(onClick = { finish() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.onb_finish)) }
            }
        }
    }
}

private const val STEPS = 6

@Composable
private fun Title(text: String) = Text(text, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })

@Composable
private fun Nav(onSkip: () -> Unit, onNext: (() -> Unit)?) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        TextButton(onClick = onSkip) { Text(stringResource(R.string.skip)) }
        Spacer(Modifier.weight(1f))
        if (onNext != null) Button(onClick = onNext) { Text(stringResource(R.string.next)) }
    }
}
