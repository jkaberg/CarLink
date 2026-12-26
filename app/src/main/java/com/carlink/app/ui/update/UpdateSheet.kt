package com.carlink.app.ui.update

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.carlink.app.R
import com.carlink.app.ui.flow.ButtonStyle
import com.carlink.app.ui.flow.FlowButton
import com.carlink.app.ui.flow.flowColors
import com.carlink.app.ui.flow.flowSizes
import com.carlink.app.ui.flow.flowText
import com.carlink.app.ui.premium.GlassSheet
import com.carlink.app.ui.premium.SheetHeader
import com.carlink.app.ui.theme.CarLinkTokens
import com.carlink.app.ui.theme.UiProfile
import com.carlink.app.update.ReleaseNotes
import com.carlink.app.update.UpdateError
import com.carlink.app.update.UpdateState
import com.carlink.app.update.offersManualInstall

/** What the update sheet's buttons do (UpdateController in the app, no-ops in the gallery). */
interface UpdateSheetActions {
    fun ignore() {}
    fun later() {}
    fun download() {}
    fun cancel() {}
    fun openSettings() {}
    fun installManually() {}
    fun dismiss() {}
    /** Close the sheet and let the download go on; Home's cog shows it. */
    fun hide() {}
}

/**
 * The offer with its release notes, the download, the check and the install, in one sheet whose height never changes: only
 * what it says does. The caller keeps it away from a projection session. Closing it means "Later", "Close" or, during the
 * download, only putting it away.
 */
@Composable
fun UpdateSheet(state: UpdateState, installedVersion: String, actions: UpdateSheetActions) {
    val close = {
        when (state) {
            is UpdateState.Available -> actions.later()
            is UpdateState.Failed, is UpdateState.Installing -> actions.dismiss()
            is UpdateState.NeedsPermission -> actions.cancel()
            else -> actions.hide()
        }
    }
    GlassSheet(onDismiss = close) {
        val s = flowSizes
        val c = flowColors
        val car = CarLinkTokens.profile == UiProfile.CAR
        val window = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
        Column(Modifier.fillMaxWidth().height(minOf(if (car) 620.dp else 460.dp, window * 0.74f))) {
            val version = when (state) {
                is UpdateState.Available -> state.release.version
                is UpdateState.Downloading -> state.release.version
                is UpdateState.Verifying -> state.release.version
                is UpdateState.NeedsPermission -> state.release.version
                is UpdateState.Installing -> state.release.version
                is UpdateState.Failed -> state.release.version
                else -> return@Column
            }
            SheetHeader(when (state) {
                is UpdateState.Available -> stringResource(R.string.carlink_update_available_title)
                is UpdateState.Downloading -> stringResource(R.string.carlink_update_downloading_title, version.toString())
                is UpdateState.Verifying -> stringResource(R.string.carlink_update_verifying_title)
                is UpdateState.NeedsPermission -> stringResource(R.string.carlink_update_permission_title)
                is UpdateState.Installing -> stringResource(R.string.carlink_update_installing_title, version.toString())
                else -> stringResource(R.string.carlink_update_failed_title)
            }, stringResource(R.string.carlink_update_version, version.toString()) + " · " + stringResource(R.string.carlink_update_installed, installedVersion))
            Spacer(Modifier.height(s.gap))
            Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(s.panelRadius)).background(c.bg)
                .verticalScroll(rememberScrollState()).padding(s.gap * 1.2f)) {
                Column(verticalArrangement = Arrangement.spacedBy(s.gap)) {
                    if (state is UpdateState.Downloading || state is UpdateState.Verifying) {
                        val bar = Modifier.fillMaxWidth().height(if (car) 10.dp else 6.dp)
                        val done = (state as? UpdateState.Downloading)?.let { d -> d.total?.takeIf { it > 0 }?.let { (d.bytes.toFloat() / it).coerceIn(0f, 1f) } }
                        if (done != null) LinearProgressIndicator({ done }, bar, color = c.acc, trackColor = c.line, strokeCap = StrokeCap.Round,
                            gapSize = 0.dp, drawStopIndicator = {})
                        else LinearProgressIndicator(bar, color = c.acc, trackColor = c.line, strokeCap = StrokeCap.Round, gapSize = 0.dp)
                        if (state is UpdateState.Downloading) Text(progressText(state.bytes, state.total), style = flowText(s.body), color = c.fg)
                    }
                    Text(when (state) {
                        is UpdateState.Available -> remember(state.release.notes) { ReleaseNotes.plain(state.release.notes) }
                            .ifBlank { stringResource(R.string.carlink_update_no_notes) }
                        is UpdateState.Downloading -> stringResource(R.string.carlink_update_download_body)
                        is UpdateState.Verifying -> stringResource(R.string.carlink_update_verifying_body)
                        is UpdateState.NeedsPermission -> stringResource(R.string.carlink_update_permission_body)
                        is UpdateState.Installing -> stringResource(R.string.carlink_update_installing_body)
                        is UpdateState.Failed -> errorText(state.error, state.detail)
                        else -> ""
                    }, style = flowText(s.label, line = 1.45f), color = if (state is UpdateState.Available) c.fg else c.dim)
                }
            }
            Spacer(Modifier.height(s.gap * 1.2f))
            val manual = R.string.carlink_update_install_manually to actions::installManually
            val again = R.string.carlink_update_try_again to actions::download
            val shut = R.string.carlink_update_close to actions::dismiss
            val buttons: List<Pair<Int, () -> Unit>> = when (state) {
                is UpdateState.Available -> listOf(R.string.carlink_update_download to actions::download, R.string.carlink_update_later to actions::later,
                    R.string.carlink_update_ignore to actions::ignore)
                is UpdateState.NeedsPermission -> listOf(R.string.carlink_update_open_settings to actions::openSettings, R.string.carlink_update_cancel to actions::cancel)
                is UpdateState.Installing -> listOf(manual, shut)
                is UpdateState.Failed -> listOfNotNull(manual.takeIf { state.offersManualInstall }, again.takeIf { state.error.canRetry }, shut)
                else -> listOf(R.string.carlink_update_hide to actions::hide, R.string.carlink_update_cancel to actions::cancel)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(s.gap), verticalArrangement = Arrangement.spacedBy(s.gap * 0.6f)) {
                buttons.forEachIndexed { i, (label, onClick) ->
                    FlowButton(stringResource(label), if (i == 0 && buttons.size > 1) ButtonStyle.SOLID else ButtonStyle.GHOST, onClick, compact = true)
                }
            }
        }
    }
}

@Composable
private fun progressText(bytes: Long, total: Long?): String {
    val context = LocalContext.current
    val done = Formatter.formatShortFileSize(context, bytes)
    return if (total != null && total > 0) {
        stringResource(R.string.carlink_update_progress, done, Formatter.formatShortFileSize(context, total))
    } else {
        stringResource(R.string.carlink_update_progress_unknown, done)
    }
}

@Composable
private fun errorText(error: UpdateError, detail: String?): String = when (error) {
    UpdateError.DOWNLOAD -> stringResource(R.string.carlink_update_error_download)
    UpdateError.CHECKSUM_MISSING -> stringResource(R.string.carlink_update_error_checksum_missing)
    UpdateError.CHECKSUM_MISMATCH -> stringResource(R.string.carlink_update_error_checksum)
    UpdateError.UNREADABLE -> stringResource(R.string.carlink_update_error_unreadable)
    UpdateError.WRONG_PACKAGE -> stringResource(R.string.carlink_update_error_package)
    UpdateError.NOT_NEWER -> stringResource(R.string.carlink_update_error_not_newer)
    UpdateError.WRONG_SIGNER -> stringResource(R.string.carlink_update_error_signer)
    UpdateError.INSTALL -> if (detail.isNullOrBlank()) stringResource(R.string.carlink_update_error_install)
        else stringResource(R.string.carlink_update_error_install_detail, detail)
    UpdateError.INSTALL_CANCELLED -> stringResource(R.string.carlink_update_error_install_cancelled)
}
