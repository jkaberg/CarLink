package com.carlink.app.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.carlink.app.R
import com.carlink.app.ui.components.AskDialog
import java.text.DateFormat
import java.util.Date

/** Back up: Wi-Fi passwords stay out unless the driver includes them (the file is readable by whoever has it). */
@Composable
internal fun BackupPasswordsDialog(onChoose: (withPasswords: Boolean) -> Unit, onDismiss: () -> Unit) = AskDialog(
    title = stringResource(R.string.carlink_backup_passwords_title),
    body = stringResource(R.string.carlink_backup_passwords_body),
    confirm = stringResource(R.string.carlink_backup_without_passwords), onConfirm = { onChoose(false) },
    decline = stringResource(R.string.carlink_backup_with_passwords), onDecline = { onChoose(true) },
    onDismiss = onDismiss,
)

/** Restore: what the file holds and what it replaces, asked before anything is written. */
@Composable
internal fun RestoreConfirmDialog(backup: SettingsBackup.Backup, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val count = pluralStringResource(R.plurals.carlink_restore_count, backup.count, backup.count)
    val body = listOfNotNull(
        backup.createdMillis?.let { stringResource(R.string.carlink_restore_body_dated, count,
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))) }
            ?: stringResource(R.string.carlink_restore_body, count),
        if (backup.withPasswords) null else stringResource(R.string.carlink_restore_passwords_kept),
    ).joinToString("\n\n")
    AskDialog(stringResource(R.string.carlink_restore_title), body, stringResource(R.string.carlink_restore_confirm), onConfirm,
        onDismiss, decline = stringResource(R.string.carlink_home_cancel))
}

/** A file that is not a backup, or one that was changed: nothing was written. */
@Composable
internal fun RestoreErrorDialog(reason: String?, onDismiss: () -> Unit) = AskDialog(
    stringResource(R.string.carlink_restore_error_title), stringResource(R.string.carlink_restore_error_body, reason ?: "?"),
    stringResource(R.string.carlink_restore_error_ok), onDismiss, onDismiss)

/** Video outside P: asked once, as nothing but the driver keeps it off the road from here on. */
@Composable
internal fun DrivingVideoDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) = AskDialog(
    stringResource(R.string.carlink_driving_video_title), stringResource(R.string.carlink_driving_video_body),
    stringResource(R.string.carlink_driving_video_allow), onConfirm, onDismiss, decline = stringResource(R.string.carlink_home_cancel))
