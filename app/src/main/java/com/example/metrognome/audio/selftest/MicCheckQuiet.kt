package com.example.metrognome.audio.selftest

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Groove Check's request that the app fall silent before it listens.
 *
 * The check measures the room for a second and then hears its own clicks and claps back, so
 * any sound the app is making itself (a metronome left running, or the drone, which carries
 * across tabs) reads as a noisy room or as extra onsets. The overlay that starts a check has
 * neither view model, so it posts here and `MetroGnomeApp`, which owns both, stops them.
 */
object MicCheckQuiet {
    private val _requests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val requests: SharedFlow<Unit> = _requests.asSharedFlow()

    fun request() {
        _requests.tryEmit(Unit)
    }
}
