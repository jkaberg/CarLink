package com.carlink.app.ui.diagnostics

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.carlink.app.R
import com.carlink.app.diagnostics.CallAudioTest
import com.carlink.app.ui.premium.GlassButton
import com.carlink.app.ui.settings.SettingsGroup
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import com.carlink.app.ui.flow.flowColors
import com.carlink.app.ui.flow.flowSizes
import com.carlink.app.ui.flow.flowText
import com.carlink.app.ui.settings.rowPadding
import com.carlink.core.settings.UnifiedSettingsStore
import kotlinx.coroutines.launch

/** Diagnostics › Test call audio ([CallAudioTest]); disabled while a session holds the microphone. */
@Composable
internal fun CallAudioTestCard(sessionRunning: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<Int?>(null) }
    var peak by remember { mutableStateOf(0) }
    val busy = running || sessionRunning
    val said = if (sessionRunning && !running) R.string.carlink_diag_call_test_busy else status ?: R.string.carlink_diag_call_test_detail
    SettingsGroup(stringResource(R.string.carlink_diag_call_test)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = rowPadding, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            // The line says what the test does, then how it goes; three lines are kept for either.
            Text(if (said == R.string.carlink_diag_call_test_result) stringResource(said, peak) else stringResource(said),
                Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = flowText(flowSizes.label), color = flowColors.dim,
                minLines = 3, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(flowSizes.gap))
            GlassButton(stringResource(R.string.carlink_diag_call_test_start), modifier = Modifier.alpha(if (busy) 0.5f else 1f), onClick = {
                if (busy) return@GlassButton
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    status = R.string.carlink_diag_call_test_permission
                    return@GlassButton
                }
                val settings = UnifiedSettingsStore(context).load()
                running = true
                scope.launch {
                    val result = CallAudioTest.run(settings.micGainDb, settings.callAudioAsMedia) { phase ->
                        status = when (phase) {
                            CallAudioTest.Phase.RECORDING -> R.string.carlink_diag_call_test_recording
                            CallAudioTest.Phase.PLAYING -> R.string.carlink_diag_call_test_playing
                        }
                    }
                    status = when (result) {
                        is CallAudioTest.Result.Done -> {
                            peak = result.peakPercent
                            if (result.clipped) R.string.carlink_diag_call_test_clipped else R.string.carlink_diag_call_test_result
                        }
                        CallAudioTest.Result.Silent -> R.string.carlink_diag_call_test_silent
                        CallAudioTest.Result.Failed -> R.string.carlink_diag_call_test_failed
                    }
                    running = false
                }
            })
        }
    }
}
