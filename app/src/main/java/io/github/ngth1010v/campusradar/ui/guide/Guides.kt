package io.github.ngth1010v.campusradar.ui.guide

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ngth1010v.campusradar.R
import io.github.ngth1010v.campusradar.ui.BackTopBar
import io.github.ngth1010v.campusradar.ui.openUrl
import io.github.ngth1010v.campusradar.ui.settings.AiSettings

@Composable
private fun GuidePage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Scaffold(topBar = { BackTopBar(title, onBack) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) { content() }
    }
}

@Composable
private fun Step(n: Int, text: String) =
    Text("$n. $text", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 6.dp))

/** Text-only walkthrough; ponytail: no screenshots, add them if users get lost on AI Studio. */
@Composable
fun KeyGuideScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    GuidePage(stringResource(R.string.guide_key_title), onBack) {
        Text(stringResource(R.string.guide_key_1), style = MaterialTheme.typography.bodyMedium)
        Step(1, stringResource(R.string.guide_key_2))
        OutlinedButton(onClick = { openUrl(ctx, "https://aistudio.google.com/apikey") }) { Text(stringResource(R.string.guide_key_2_button)) }
        Step(2, stringResource(R.string.guide_key_3))
        Step(3, stringResource(R.string.guide_key_4))
        Step(4, stringResource(R.string.guide_key_5))
        AiSettings(nav = null, compact = true)
        Text(stringResource(R.string.guide_key_6), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp))
    }
}

@Composable
fun OemGuideScreen(onBack: () -> Unit) {
    GuidePage(stringResource(R.string.oem_title), onBack) { OemTips() }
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

@Composable
fun WhatSentScreen(onBack: () -> Unit) {
    GuidePage(stringResource(R.string.sent_title), onBack) {
        Text(stringResource(R.string.sent_body), style = MaterialTheme.typography.bodyMedium)
    }
}
