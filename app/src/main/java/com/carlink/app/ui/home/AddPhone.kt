package com.carlink.app.ui.home

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.carlink.app.ui.CarLinkViewModel
import com.carlink.core.connection.PairingSession
import com.carlink.core.core.PhoneKind
import com.carlink.core.detect.PairedPhone
import kotlinx.coroutines.delay

/** A phone is being added: what Home's Add card says. */
internal data class AddingPhone(
    val pairing: PairingSession.State,
    /** Phones can find this screen: Android was asked to show it, and did not refuse or time out. */
    val visible: Boolean = true,
    /** No phone came for a minute. */
    val late: Boolean = false,
)

/** What the Add card's buttons do besides starting and stopping. */
internal class AddPhoneActions(val makeVisible: () -> Unit, val chooseKind: (PhoneKind) -> Unit)

/**
 * Adding a phone on Home while [CarLinkViewModel.addingPhone] is set: this screen shows itself to phones, the driver picks it on
 * the phone, and the phone that pairs starts at once. An unknown kind asks first. [wireless]: this stereo can pair phones; without
 * it, or without permission, the card only says what to do.
 */
@Composable
internal fun addPhone(vm: CarLinkViewModel, permitted: Boolean, wireless: Boolean, sessionActive: Boolean): Pair<AddingPhone?, AddPhoneActions> {
    val on by vm.addingPhone.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val pairing = remember(on, permitted) { PairingSession(context) }
    val state by pairing.state.collectAsStateWithLifecycle()
    // When this screen stops being visible; null while Android's question has no answer yet.
    var visibleUntil by rememberSaveable(on) { mutableStateOf<Long?>(null) }
    var asked by rememberSaveable(on) { mutableStateOf(false) }
    var visible by remember(on) { mutableStateOf(true) }
    var late by remember(on) { mutableStateOf(false) }
    val discover = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        // The system dialog answers with the visible time in seconds, or "cancelled".
        visibleUntil = SystemClock.elapsedRealtime() + result.resultCode.coerceAtLeast(0) * 1000L
    }
    val makeVisible = {
        asked = true
        visible = true
        runCatching { discover.launch(PairingSession.discoverableIntent()) }.onFailure { visibleUntil = 0L }
        Unit
    }
    val connect = { phone: PairedPhone -> vm.finishSetup(); vm.addingPhone.value = false; vm.connect(phone) }

    DisposableEffect(pairing) {
        if (on && permitted && wireless) pairing.start()
        onDispose { pairing.close() }
    }
    val waiting = state is PairingSession.State.Waiting
    // Once per Add; Bluetooth may have to be turned on first.
    LaunchedEffect(on, permitted, (state as? PairingSession.State.Waiting)?.carName != null) {
        if (on && permitted && wireless && !asked && (state as? PairingSession.State.Waiting)?.carName != null) makeVisible()
    }
    LaunchedEffect(visibleUntil) {
        val until = visibleUntil ?: return@LaunchedEffect
        delay((until - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        visible = false
    }
    LaunchedEffect(on, waiting) {
        late = false
        if (on && waiting) { delay(LATE_MILLIS); late = true }
    }
    LaunchedEffect(state) {
        val paired = state as? PairingSession.State.Paired ?: return@LaunchedEffect
        if (on && paired.kind != PhoneKind.UNKNOWN) connect(PairedPhone(paired.address, paired.phoneName.orEmpty(), paired.kind, connected = false))
    }
    // A phone that starts meanwhile, plugged in or by itself, takes over: its own card shows it.
    var wasActive by remember(on) { mutableStateOf(sessionActive) }
    LaunchedEffect(sessionActive) {
        if (on && sessionActive && !wasActive) vm.addingPhone.value = false
        wasActive = sessionActive
    }
    BackHandler(enabled = on) { vm.addingPhone.value = false }
    val actions = AddPhoneActions(makeVisible) { kind ->
        (state as? PairingSession.State.Paired)?.let { paired ->
            val phone = PairedPhone(paired.address, paired.phoneName.orEmpty(), kind, connected = false)
            vm.setPhoneKind(phone, kind)
            connect(phone)
        }
    }
    return (if (on) AddingPhone(state, visible, late) else null) to actions
}

private const val LATE_MILLIS = 60_000L
