// ANK -->
package eu.kanade.presentation.more.settings.screen.data

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.presentation.more.settings.Preference
import eu.kanade.presentation.more.settings.widget.SwitchPreferenceWidget
import eu.kanade.tachiyomi.data.sync.SyncDataJob
import eu.kanade.tachiyomi.util.system.toast
import tachiyomi.i18n.MR
import tachiyomi.i18n.ank.AMR
import tachiyomi.i18n.sy.SYMR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState

/**
 * SyncYomi protocol v2 settings. Turning it on asks the user to confirm that the account is used by
 * Anikku alone, because v2 stores anime as the server's library entries. Until then sync stays on v1.
 */
@Composable
internal fun syncYomiV2Preferences(syncPreferences: SyncPreferences): List<Preference.PreferenceItem<*, *>> {
    val context = LocalContext.current
    // Re-read whenever the account or the confirmation changes
    val host by syncPreferences.clientHost().collectAsState()
    val apiKey by syncPreferences.clientAPIKey().collectAsState()
    val confirmedIdentity by syncPreferences.v2ConfirmedIdentity().collectAsState()
    val confirmed = remember(host, apiKey, confirmedIdentity) { syncPreferences.isV2Confirmed() }

    val extraHeadersEnabled by syncPreferences.clientExtraHeadersEnabled().collectAsState()
    val syncSettings = syncPreferences.getSyncSettings()
    var showConfirm by remember { mutableStateOf(false) }
    var showForceFull by remember { mutableStateOf(false) }
    var showForcePush by remember { mutableStateOf(false) }

    if (showConfirm) {
        SyncConfirmDialog(
            title = stringResource(AMR.strings.sync_v2_confirm_title),
            message = stringResource(AMR.strings.sync_v2_confirm_message),
            confirmText = stringResource(AMR.strings.sync_v2_confirm_action),
            onConfirm = {
                showConfirm = false
                val identity = syncPreferences.accountIdentity()
                syncPreferences.v2ConfirmedIdentity().set(identity)
                if (syncPreferences.v2BlockedIdentity().get() == identity) syncPreferences.v2BlockedIdentity().delete()
            },
            onDismiss = { showConfirm = false },
        )
    }
    if (showForceFull) {
        SyncConfirmDialog(
            title = stringResource(AMR.strings.sync_force_full_title),
            message = stringResource(AMR.strings.sync_force_full_confirm),
            confirmText = stringResource(MR.strings.action_ok),
            onConfirm = {
                showForceFull = false
                startSync(context, forceFull = true)
            },
            onDismiss = { showForceFull = false },
        )
    }
    if (showForcePush) {
        SyncConfirmDialog(
            title = stringResource(AMR.strings.sync_force_push_title),
            message = stringResource(AMR.strings.sync_force_push_confirm),
            confirmText = stringResource(MR.strings.action_ok),
            onConfirm = {
                showForcePush = false
                startSync(context, forcePush = true)
            },
            onDismiss = { showForcePush = false },
        )
    }

    return listOf(
        Preference.PreferenceItem.SwitchPreference(
            preference = syncPreferences.clientExtraHeadersEnabled(),
            title = stringResource(AMR.strings.pref_sync_use_extra_headers),
        ),
        Preference.PreferenceItem.EditTextPreference(
            preference = syncPreferences.clientExtraHeaders(),
            title = stringResource(AMR.strings.pref_sync_extra_headers),
            subtitle = stringResource(AMR.strings.pref_sync_extra_headers_summ),
            enabled = extraHeadersEnabled,
        ),
        Preference.PreferenceItem.InfoPreference(stringResource(AMR.strings.sync_dedicated_account_hint)),
        Preference.PreferenceItem.CustomPreference(title = stringResource(AMR.strings.sync_v2_title)) {
            SwitchPreferenceWidget(
                title = stringResource(AMR.strings.sync_v2_title),
                subtitle = stringResource(if (confirmed) AMR.strings.sync_v2_summary_on else AMR.strings.sync_v2_summary_off),
                checked = confirmed,
                onCheckedChanged = { enabled ->
                    if (enabled) {
                        showConfirm = true
                    } else {
                        syncPreferences.v2ConfirmedIdentity().delete()
                    }
                },
            )
        },
        // Hidden when the sync cannot carry them, as in Komikku: a full sync needs library entries, a force
        // push needs entries and episodes. The confirmed-account gate still disables both.
        if (syncSettings.libraryEntries) {
            Preference.PreferenceItem.TextPreference(
                title = stringResource(AMR.strings.sync_force_full_title),
                subtitle = stringResource(AMR.strings.sync_force_full_summary),
                enabled = confirmed,
                onClick = { showForceFull = true },
            )
        } else {
            null
        },
        if (syncSettings.supportsForcePush) {
            Preference.PreferenceItem.TextPreference(
                title = stringResource(AMR.strings.sync_force_push_title),
                subtitle = stringResource(AMR.strings.sync_force_push_summary),
                enabled = confirmed,
                onClick = { showForcePush = true },
            )
        } else {
            null
        },
    ).filterNotNull()
}

private fun startSync(context: android.content.Context, forceFull: Boolean = false, forcePush: Boolean = false) {
    if (SyncDataJob.isRunning(context)) {
        context.toast(SYMR.strings.sync_in_progress)
    } else {
        context.toast(
            if (forcePush) AMR.strings.sync_force_push_started else AMR.strings.sync_force_full_started,
        )
        SyncDataJob.startNow(context, manual = true, forceFull = forceFull, forcePush = forcePush)
    }
}

@Composable
private fun SyncConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title) },
        text = {
            Column(modifier = androidx.compose.ui.Modifier.verticalScroll(rememberScrollState())) {
                Text(text = message)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(MR.strings.action_cancel))
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(text = confirmText)
            }
        },
    )
}
// ANK <--
