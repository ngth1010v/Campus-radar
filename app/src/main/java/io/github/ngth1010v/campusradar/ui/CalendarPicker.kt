package io.github.ngth1010v.campusradar.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ngth1010v.campusradar.R
import io.github.ngth1010v.campusradar.calendar.CalendarInfo
import io.github.ngth1010v.campusradar.data.repo.SettingRepository.Keys
import kotlinx.coroutines.launch

/**
 * Calendar permission (asked in context, with a one-line rationale) then the calendar choice.
 * Calls [onReady] once a calendar is chosen, [onDenied] if the user says no.
 */
@Composable
fun CalendarSetupFlow(onReady: () -> Unit, onDenied: () -> Unit, onDismiss: () -> Unit) {
    val c = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(if (c.calendarGateway.hasPermission()) 1 else 0) }
    var calendars by remember { mutableStateOf<List<CalendarInfo>?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.all { it }) step = 1 else onDenied()
    }
    when (step) {
        0 -> AlertDialog(
            onDismissRequest = onDismiss,
            text = { Text(stringResource(R.string.calendar_rationale)) },
            confirmButton = {
                TextButton(onClick = { launcher.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)) }) {
                    Text(stringResource(R.string.next))
                }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        )
        else -> {
            LaunchedEffect(Unit) { calendars = c.calendarGateway.writableCalendars() }
            val list = calendars ?: return
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(stringResource(R.string.calendar_pick_title)) },
                text = {
                    Column {
                        if (list.isEmpty()) Text(stringResource(R.string.calendar_none))
                        list.forEach { cal ->
                            Column(
                                Modifier.fillMaxWidth().clickable {
                                    scope.launch {
                                        c.settingRepository.put(Keys.CALENDAR_ID, cal.id)
                                        onReady()
                                    }
                                }.padding(vertical = 10.dp),
                            ) {
                                Text(cal.name, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    if (cal.isGoogle) cal.account + " · " + stringResource(R.string.calendar_pick_google) else cal.account,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
            )
        }
    }
}
