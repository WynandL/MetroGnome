package com.example.metrognome.ui.screens

import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.zIndex
import com.example.metrognome.ui.components.Particle
import com.example.metrognome.ui.components.drawParticles
import kotlin.random.Random
import android.Manifest
import com.example.metrognome.ui.theme.AppRadius
import com.example.metrognome.ui.components.AppIcons
import com.example.metrognome.ui.components.AppIcon
import com.example.metrognome.ui.components.CardHeaderLabel
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.example.metrognome.ui.components.PinnedLines
import com.example.metrognome.ui.components.PinnedSlot
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.metrognome.audio.NoteNames
import com.example.metrognome.audio.chords.ChordEngine
import com.example.metrognome.audio.chords.ChordPlaybackPace
import com.example.metrognome.audio.tuner.ListeningState
import com.example.metrognome.audio.tuner.Tuner
import com.example.metrognome.debug.chords.ChordLoopRunningPill
import com.example.metrognome.haptics.HapticPattern
import com.example.metrognome.haptics.LocalHaptics
import com.example.metrognome.theory.ChordMatch
import com.example.metrognome.theory.ChordReading
import com.example.metrognome.theory.ChordTheory
import com.example.metrognome.ui.components.AdBannerView
import com.example.metrognome.ui.components.AppFilterChip
import com.example.metrognome.ui.components.FadingHorizontalScrollbar
import com.example.metrognome.ui.components.GoldPill
import com.example.metrognome.ui.components.PlayStopKey
import com.example.metrognome.ui.components.GuitarFretboard
import com.example.metrognome.ui.components.SCROLLBAR_HINT_HEIGHT
import com.example.metrognome.ui.components.InputLevelMeter
import com.example.metrognome.ui.components.ListeningStateBadge
import com.example.metrognome.ui.components.PianoKeyboard
import com.example.metrognome.ui.components.fretboardPositionFractions
import com.example.metrognome.ui.components.pianoKeyCentreFraction
import com.example.metrognome.ui.overlays.UnlockCelebrationOverlay
import com.example.metrognome.ui.components.AppCard
import com.example.metrognome.ui.components.AppInset
import com.example.metrognome.ui.theme.AppColors
import com.example.metrognome.viewmodel.ChordFinderViewModel
import com.example.metrognome.viewmodel.ChordInstrument
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlin.math.abs
import kotlin.math.roundToInt

// ── Stateful entry point ─────────────────────────────────────────────────────────

/**
 * The Chords tab: play or tap notes, read the chord.
 *
 * Owns the side effects (mic permission, opening and closing the mic with the tab, the
 * capture flash); everything drawn lives in the stateless [ChordFinderContent]. The mic
 * opens on entry when the permission is held and the user has not switched it off, and
 * closes when the tab is left, so a chord named here never keeps the mic open behind
 * another screen. Like the other tabs it carries no heading; the nav bar names it.
 */
@Composable
fun ChordFinderScreen(
    vm: ChordFinderViewModel,
    isAdFree: Boolean = false,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val haptics = LocalHaptics.current

    var micGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var micPermanentlyDenied by remember { mutableStateOf(false) }
    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        micGranted = granted
        if (!granted && activity != null) {
            micPermanentlyDenied = !androidx.core.app.ActivityCompat
                .shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)
        }
        com.example.metrognome.analytics.AnalyticsTracker.logMicPermissionResult(
            "chords", granted, permanent = !granted && micPermanentlyDenied,
        )
    }

    // Re-read the grant whenever the app comes back to the foreground: the only way past
    // "permanently denied" is a round trip through App Settings, and the strip would
    // otherwise keep saying "tap to grant" after the user had.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }

    // One session per visit to the tab, for analytics; separate from the mic effect below,
    // which re-runs when the permission or the mic choice changes mid-visit.
    DisposableEffect(Unit) {
        vm.onScreenEntered()
        onDispose { vm.onScreenLeft() }
    }

    val micEnabled by vm.micEnabled.collectAsStateWithLifecycle()
    DisposableEffect(micGranted, micEnabled) {
        if (micGranted && micEnabled) vm.startListening()
        onDispose { vm.stopListening() }
    }

    val notes by vm.notes.collectAsStateWithLifecycle()
    val reading by vm.reading.collectAsStateWithLifecycle()
    val instrument by vm.instrument.collectAsStateWithLifecycle()
    val listening by vm.listening.collectAsStateWithLifecycle()
    val playing by vm.playing.collectAsStateWithLifecycle()
    val playbackPace by vm.playbackPace.collectAsStateWithLifecycle()
    val engine by vm.engine.collectAsStateWithLifecycle()
    val heard by vm.heard.collectAsStateWithLifecycle()
    val amplitude by vm.amplitude.collectAsStateWithLifecycle()
    val ambient by vm.ambient.collectAsStateWithLifecycle()
    val unlockQueue by vm.unlockQueue.collectAsStateWithLifecycle()

    // A captured note flashes on the instrument and ticks in the hand, so a note that
    // arrived from the mic is unmistakably an event rather than a key that changed colour.
    var glowMidi by remember { mutableStateOf<Int?>(null) }
    var captureSerial by remember { mutableIntStateOf(0) }
    val glowAlpha = remember { Animatable(0f) }
    LaunchedEffect(vm) {
        // collectLatest: a second note during the fade restarts it on the new key.
        vm.captured.collectLatest { midi ->
            haptics.fire(HapticPattern.TICK)
            glowMidi = midi
            captureSerial++
            glowAlpha.snapTo(1f)
            glowAlpha.animateTo(0f, tween(GLOW_MS))
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ChordFinderContent(
            notes = notes,
            reading = reading,
            instrument = instrument,
            listening = listening,
            micEnabled = micEnabled,
            heard = heard,
            amplitude = amplitude,
            listeningState = if (listening) ambient.state else null,
            micGranted = micGranted,
            micPermanentlyDenied = micPermanentlyDenied,
            glow = glowMidi?.let { it to glowAlpha.value },
            captureSerial = captureSerial,
            isAdFree = isAdFree,
            onToggleNote = vm::toggleNote,
            onRemoveNote = vm::removeNote,
            onClear = vm::clear,
            playing = playing,
            playbackPace = playbackPace,
            onHear = {
                haptics.fire(HapticPattern.TICK)
                vm.hearChord()
            },
            onSetPace = vm::setPlaybackPace,
            engine = engine,
            onSetEngine = vm::setEngine,
            onSetInstrument = vm::setInstrument,
            savedScrollDp = vm::instrumentScrollDp,
            onScrollSettled = vm::saveInstrumentScrollDp,
            onToggleMic = vm::toggleMic,
            onRequestMic = {
                if (micPermanentlyDenied) {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", context.packageName, null)
                        },
                    )
                } else {
                    micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            },
        )

        // Dev only in effect: composes to nothing unless a Chord Loop run is in progress,
        // which only the dev tools can start. Overlaid, so the page never reflows.
        ChordLoopRunningPill(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp),
        )

        // The Acoustic Guitar is earned here, so it is celebrated here, the way the rhythm
        // game celebrates its own items rather than waiting for the Gnome tab.
        unlockQueue.firstOrNull()?.let { entry ->
            UnlockCelebrationOverlay(
                entry = entry,
                onDismiss = { vm.markCelebrated(entry.item.id) },
            )
        }
    }
}

private const val GLOW_MS = 700

/** Easing the instrument to a captured note: long enough to follow, short enough to end before the glow does. */
private const val SCROLL_TO_NOTE_MS = 450

// ── Stateless content ────────────────────────────────────────────────────────────

/**
 * The whole page as a function of its inputs, so previews and tests can drive every
 * reading.
 *
 * Ordered chord card, mic strip, engine strip, instrument, notes, hear-it, tip: the chord card leads because
 * it is the page's answer and, in its empty state, the only place that says "Chord
 * Finder". Nothing may jump while a chord is being played in, so every element that a
 * reading changes has a fixed height whatever it holds: the chord card pins its line
 * counts (one line of name, two of description), the notes strip is one scrolling row
 * with a placeholder when empty, and the tip strip always carries either the alternative
 * readings or the next step. Nothing appears, disappears or reflows; only the words and
 * colours change. Spacing between every card is [SECTION_GAP].
 */
@Composable
internal fun ChordFinderContent(
    notes: List<Int>,
    reading: ChordReading,
    instrument: ChordInstrument,
    listening: Boolean,
    micEnabled: Boolean,
    heard: Tuner.Reading?,
    amplitude: Float,
    listeningState: ListeningState?,
    micGranted: Boolean,
    micPermanentlyDenied: Boolean = false,
    glow: Pair<Int, Float>? = null,
    /** Bumped on every mic capture, so the instrument scrolls to [glow] even for a repeat note. */
    captureSerial: Int = 0,
    isAdFree: Boolean = false,
    onToggleNote: (Int) -> Unit = {},
    onRemoveNote: (Int) -> Unit = {},
    onClear: () -> Unit = {},
    playing: Boolean = false,
    playbackPace: ChordPlaybackPace = ChordPlaybackPace.QUICK,
    onHear: () -> Unit = {},
    onSetPace: (ChordPlaybackPace) -> Unit = {},
    engine: ChordEngine = ChordEngine.DEFAULT,
    onSetEngine: (ChordEngine) -> Unit = {},
    onSetInstrument: (ChordInstrument) -> Unit = {},
    savedScrollDp: (ChordInstrument) -> Float? = { null },
    onScrollSettled: (ChordInstrument, Float) -> Unit = { _, _ -> },
    onToggleMic: () -> Unit = {},
    onRequestMic: () -> Unit = {},
) {
    // The chord's own reading of each note: spelled from the root, labelled by degree.
    val best = reading.bestMatch()
    fun spell(midi: Int): String {
        val pc = ((midi % 12) + 12) % 12
        return best?.spell(pc) ?: NoteNames.nameOf(pc)
    }
    // The octave follows the spelled letter (C♭4 is B3), so it comes from the chord too.
    fun octave(midi: Int): Int = best?.spelledOctave(midi) ?: NoteNames.octaveOf(midi)
    fun degree(midi: Int): String {
        val pc = ((midi % 12) + 12) % 12
        return when (reading) {
            is ChordReading.Identified -> reading.best.degreeOf(pc)?.label ?: "?"
            is ChordReading.Dyad -> reading.powerChord?.degreeOf(pc)?.label
                ?: ChordTheory.degreeFromBass(pc, ((reading.lowMidi % 12) + 12) % 12)
            is ChordReading.Unnamed -> ChordTheory.degreeFromBass(pc, reading.bass)
            is ChordReading.Single -> "R"
            ChordReading.Empty -> ""
        }
    }
    val degreeLabels = remember(reading, notes) { notes.associateWith { degree(it) } }
    val sortedNotes = remember(notes) { notes.sorted() }

    // The nav bar below is the scaffold's, so only the status bar needs padding here.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.background)
            .statusBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp),
        ) {
            Spacer(Modifier.height(16.dp))
            ChordHero(reading = reading)

            // The next step (or the other readings) right under the result it is about. Its
            // height comes from the font scale, never from the tip, so a longer tip cannot
            // move the page below it.
            Spacer(Modifier.height(SECTION_GAP))
            TipStrip(reading = reading, engine = engine)

            Spacer(Modifier.height(SECTION_GAP))
            InstrumentCard(
                instrument = instrument,
                litMidi = notes.toSet(),
                labels = degreeLabels,
                glow = glow,
                captureSerial = captureSerial,
                listening = listening,
                onSetInstrument = onSetInstrument,
                onToggleNote = onToggleNote,
                savedScrollDp = savedScrollDp,
                onScrollSettled = onScrollSettled,
            )

            Spacer(Modifier.height(SECTION_GAP))
            NotesStrip(
                notes = sortedNotes,
                spell = ::spell,
                octaveOf = ::octave,
                degreeOf = { degreeLabels[it] ?: "" },
                onRemove = onRemoveNote,
                onClear = onClear,
            )

            Spacer(Modifier.height(SECTION_GAP))
            ListeningCard(
                listening = listening,
                micEnabled = micEnabled,
                heard = heard,
                amplitude = amplitude,
                listeningState = listeningState,
                micGranted = micGranted,
                micPermanentlyDenied = micPermanentlyDenied,
                engine = engine,
                onSetEngine = onSetEngine,
                onToggleMic = onToggleMic,
                onRequestMic = onRequestMic,
            )


            Spacer(Modifier.height(SECTION_GAP))
            HearStrip(
                hasNotes = notes.isNotEmpty(),
                playing = playing,
                pace = playbackPace,
                onHear = onHear,
                onSetPace = onSetPace,
            )

            Spacer(Modifier.height(24.dp))
        }

        // Same placement as every other tab: pinned under the scrolling content.
        if (!isAdFree) {
            AdBannerView(modifier = Modifier.fillMaxWidth())
        }
    }
}

private val SECTION_GAP = 12.dp

private fun ChordReading.bestMatch(): ChordMatch? = when (this) {
    is ChordReading.Identified -> best
    is ChordReading.Dyad -> powerChord
    else -> null
}

// ── Instrument card ──────────────────────────────────────────────────────────────

/** Width of one natural on the scrolling keyboard: wide enough to tap a sharp between two. */
private val PIANO_NATURAL_WIDTH = 26.dp
private const val PIANO_OCTAVES = 4
private const val PIANO_LOWEST_MIDI = 36   // C2, under a guitar's low E
private val FRET_WIDTH = 44.dp

/** Both instruments draw at one height so switching them never moves what is below. */
private val INSTRUMENT_HEIGHT = 140.dp

@Composable
private fun InstrumentCard(
    instrument: ChordInstrument,
    litMidi: Set<Int>,
    labels: Map<Int, String>,
    glow: Pair<Int, Float>?,
    captureSerial: Int,
    listening: Boolean,
    onSetInstrument: (ChordInstrument) -> Unit,
    onToggleNote: (Int) -> Unit,
    savedScrollDp: (ChordInstrument) -> Float?,
    onScrollSettled: (ChordInstrument, Float) -> Unit,
) {
    // Gold while the mic is live, matching the tuner's "this is live" language, so a note
    // played in and a note tapped in light the instrument the same way.
    val accent by animateColorAsState(
        targetValue = if (listening) AppColors.gold else AppColors.mediumPurple,
        animationSpec = tween(260),
        label = "instrumentAccent",
    )

    AppCard(contentPadding = PaddingValues(top = 12.dp, bottom = 12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            ) {
                // The drone header's idiom: the label states what is loaded, not what the
                // card is. For the guitar that is the tuning, the one fact a drop-D player
                // needs before tapping anything; for the piano, how far it scrolls.
                CardHeaderLabel(when (instrument) {
                        ChordInstrument.GUITAR -> "STANDARD TUNING"
                        ChordInstrument.PIANO -> "$PIANO_OCTAVES OCTAVES · ${NoteNames.labelOf(PIANO_LOWEST_MIDI)} TO ${NoteNames.labelOf(PIANO_LOWEST_MIDI + PIANO_OCTAVES * 12 - 1)}"
                    }, maxLines = 1)
                Spacer(Modifier.weight(1f))
                ChordInstrument.entries.forEach { option ->
                    AppFilterChip(
                        selected = option == instrument,
                        onClick = { onSetInstrument(option) },
                        label = option.displayName,
                        endPadding = if (option == ChordInstrument.entries.last()) 0.dp else 6.dp,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))

            val density = LocalDensity.current
            // Each instrument reopens where the player left it, across tab switches and
            // launches; the first time, the piano opens on C3, the octave a guitar or a voice
            // actually lives in. Each has its own ScrollState, *created* at that position, so
            // its first frame is drawn there: restoring with scrollTo after composition showed
            // a frame at the old position and then a visible jump, on entry and on a switch.
            val scrollStates = remember { mutableMapOf<ChordInstrument, ScrollState>() }
            fun scrollFor(which: ChordInstrument): ScrollState = scrollStates.getOrPut(which) {
                val px = with(density) {
                    savedScrollDp(which)?.dp?.roundToPx()
                        ?: if (which == ChordInstrument.PIANO) (PIANO_NATURAL_WIDTH * 7).roundToPx() else 0
                }
                ScrollState(px)
            }
            val scroll = scrollFor(instrument)
            // Saved whenever a scroll comes to rest, which includes the ease to a captured note.
            LaunchedEffect(instrument) {
                snapshotFlow { scroll.isScrollInProgress }
                    .drop(1)
                    .filter { !it }
                    .collect { onScrollSettled(instrument, with(density) { scroll.value.toDp().value }) }
            }
            // A note played in may land off screen (low E far left, a high note far right on
            // the piano), where its glow goes unseen. Ease the instrument so the note sits
            // centred; on the guitar, of the positions that sound it, the one nearest the
            // current view, so the neck moves as little as possible.
            LaunchedEffect(captureSerial) {
                val midi = glow?.first ?: return@LaunchedEffect
                if (captureSerial == 0) return@LaunchedEffect
                val contentWidth = with(density) {
                    (if (instrument == ChordInstrument.PIANO) PIANO_NATURAL_WIDTH * 7 * PIANO_OCTAVES else FRET_WIDTH * 13).toPx()
                }
                val inset = with(density) { 16.dp.toPx() }
                val viewport = scroll.viewportSize.toFloat()
                val viewCentre = scroll.value + viewport / 2f
                val fractions = if (instrument == ChordInstrument.PIANO) {
                    listOfNotNull(pianoKeyCentreFraction(midi, PIANO_OCTAVES, PIANO_LOWEST_MIDI))
                } else {
                    fretboardPositionFractions(midi)
                }
                val x = fractions.map { inset + it * contentWidth }
                    .minByOrNull { abs(it - viewCentre) } ?: return@LaunchedEffect
                scroll.animateScrollTo(
                    (x - viewport / 2f).roundToInt().coerceAtLeast(0),
                    animationSpec = tween(SCROLL_TO_NOTE_MS, easing = FastOutSlowInEasing),
                )
            }
            Crossfade(targetState = instrument, animationSpec = tween(200), label = "instrument") { which ->
                // Inside the crossfade, so the outgoing instrument fades at its own position
                // while the incoming one fades in at its.
                Box(modifier = Modifier.fillMaxWidth().horizontalScroll(scrollFor(which))) {
                    when (which) {
                        ChordInstrument.GUITAR -> GuitarFretboard(
                            litMidi = litMidi,
                            accent = accent,
                            onPositionTap = onToggleNote,
                            labels = labels,
                            glow = glow,
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .width(FRET_WIDTH * 13)
                                .height(INSTRUMENT_HEIGHT)
                                .semantics { contentDescription = "Guitar fretboard, tap a position to add or remove it" },
                        )
                        ChordInstrument.PIANO -> PianoKeyboard(
                            octaves = PIANO_OCTAVES,
                            lowestMidi = PIANO_LOWEST_MIDI,
                            litMidi = litMidi,
                            accent = accent,
                            onKeyTap = onToggleNote,
                            octaveLabels = true,
                            glow = glow,
                            modifier = Modifier
                                .padding(horizontal = 16.dp)
                                .width(PIANO_NATURAL_WIDTH * 7 * PIANO_OCTAVES)
                                .height(INSTRUMENT_HEIGHT)
                                .semantics { contentDescription = "Piano keyboard, tap a key to add or remove it" },
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            // Reserved whether or not the bar is currently shown, so the card's height is fixed.
            // The "scroll" hint is for the keyboard, which is cut off at both edges yet does
            // not look draggable; the fretboard gets it too so the two match.
            Box(modifier = Modifier.fillMaxWidth().height(SCROLLBAR_HINT_HEIGHT).padding(horizontal = 16.dp)) {
                FadingHorizontalScrollbar(
                    scrollState = scroll,
                    hint = "scroll",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
}

// ── Listening card ───────────────────────────────────────────────────────────────

/** The mic row's height, whichever of its two forms is showing. */
private val MIC_ROW_HEIGHT = 26.dp

/**
 * Everything about listening in one card, in the tuner's card grammar (12 sp caps
 * header with the current value on the right, 14 dp gaps, 11/14 sp captions): the mic
 * row (toggle, level meter, ear-or-lock badge; or the app's shared microphone ask until
 * the grant arrives), the Fast/Steady choice as two equal chips, and one pinned two-line
 * caption saying what the chosen mode gains and gives up. The header's value is only what
 * the chips do not already show: the note being heard, or "Paused" (a first cut also put
 * the mode there, above the selected chip, and the dev called it redundant).
 *
 * Replaced (2026-09-21) a mic strip and a separate dev-only "engine" strip with 10 sp
 * labels and their own spacing, which the dev read as pasted in; once the choice became
 * the player's it needed to look like the rest of the app. Every slot is a fixed height
 * so a mode change or a heard note moves nothing below.
 */
@Composable
private fun ListeningCard(
    listening: Boolean,
    micEnabled: Boolean,
    heard: Tuner.Reading?,
    amplitude: Float,
    listeningState: ListeningState?,
    micGranted: Boolean,
    micPermanentlyDenied: Boolean,
    engine: ChordEngine,
    onSetEngine: (ChordEngine) -> Unit,
    onToggleMic: () -> Unit,
    onRequestMic: () -> Unit,
) {
    AppCard {
            // Header: label left, mode (and the heard note) right.
            PinnedSlot(lineHeight = 18.sp) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    CardHeaderLabel("LISTENING")
                    Spacer(Modifier.weight(1f))
                    // Only what the chips do not already say: the mode is the selected chip
                    // below, so the value is the note being heard, or "Paused".
                    Text(
                        when {
                            !micGranted -> ""
                            !micEnabled -> "Paused"
                            listening && heard != null -> "${heard.noteName}${heard.octave}"
                            else -> ""
                        },
                        color = if (micEnabled) AppColors.gold else AppColors.textMuted,
                        fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            if (micGranted) {
                MicRow(listening, micEnabled, amplitude, listeningState, onToggleMic)
            } else {
                MicAskRow(micPermanentlyDenied, onRequestMic)
            }

            Spacer(Modifier.height(14.dp))

            // Fast first: it is the default, and the enum is declared in the order the
            // methods were built, not the order a player should read them.
            val choices = listOf(ChordEngine.BROSSIER, ChordEngine.MCLEOD)
            Row(modifier = Modifier.fillMaxWidth()) {
                choices.forEach { option ->
                    AppFilterChip(
                        selected = option == engine,
                        onClick = { onSetEngine(option) },
                        endPadding = if (option == choices.last()) 0.dp else 8.dp,
                        modifier = Modifier.weight(1f),
                        label = {
                            Text(option.displayName, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                        },
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // The hero's two-line recipe: a literal line height (PinnedLines) with
            // minLines, in a slot of exactly two lines. Without PinnedLines the two lines
            // measure taller than the slot on some densities and Compose fell back to
            // one line with an ellipsis ("...even quick arpeggios. B...").
            PinnedSlot(lineHeight = 15.sp, lines = 2, alignment = Alignment.TopStart) {
                Crossfade(targetState = engine, animationSpec = tween(200), label = "listeningCaption") { e ->
                    Text(
                        e.caption,
                        color = AppColors.textMuted,
                        fontSize = 11.sp, lineHeight = 15.sp,
                        minLines = 2, maxLines = 2,
                        style = PinnedLines,
                    )
                }
            }
        }
}

/** Mic toggle, level meter, and the ear-or-lock badge: the tuner's input line, without the note (the header carries it). */
@Composable
private fun MicRow(
    listening: Boolean,
    micEnabled: Boolean,
    amplitude: Float,
    listeningState: ListeningState?,
    onToggleMic: () -> Unit,
) {
    val micTint by animateColorAsState(
        targetValue = if (listening) AppColors.gold else AppColors.textDim,
        animationSpec = tween(220),
        label = "micTint",
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(MIC_ROW_HEIGHT),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(MIC_ROW_HEIGHT)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onToggleMic,
                )
                .semantics {
                    contentDescription = if (micEnabled) "Pause the microphone" else "Start the microphone"
                },
        ) {
            AppIcon(
                glyph = if (micEnabled) AppIcons.Mic else AppIcons.MicOff,
                contentDescription = null,
                tint = micTint,
                modifier = Modifier.size(17.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        InputLevelMeter(
            amplitude = if (listening) amplitude else 0f,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        // Only the ear and the lock: a musician playing notes in does not need the
        // tuner's blow-by-blow, and the changing icons drew the eye off the fretboard.
        ListeningStateBadge(state = listeningState, quiet = true)
    }
}

/** The mic row until the grant arrives: the shared ask's content, in this card's row rather than its own strip. */
@Composable
private fun MicAskRow(permanentlyDenied: Boolean, onClick: () -> Unit) {
    val message = if (permanentlyDenied) "Microphone blocked, tap to open App Settings"
        else "Microphone access needed, tap to grant"
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(MIC_ROW_HEIGHT)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .semantics { contentDescription = message },
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(MIC_ROW_HEIGHT)) {
            AppIcon(
                glyph = AppIcons.MicOff,
                contentDescription = null,
                tint = AppColors.warning,
                modifier = Modifier.size(17.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            message,
            color = AppColors.textMuted,
            fontSize = 11.sp, lineHeight = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        AppIcon(
            glyph = AppIcons.ChevronRight,
            contentDescription = null,
            tint = AppColors.textDim,
            modifier = Modifier.size(18.dp),
        )
    }
}


// ── Notes strip ──────────────────────────────────────────────────────────────────

/** One chip row, always this tall; more chips than fit scroll sideways. */
private val NOTES_STRIP_HEIGHT = 32.dp

/** A burst of the About card's sparks thrown from a note chip as it arrives. */
private class NoteBurst(val midi: Int, val startNs: Long, val particles: List<Particle>)

private const val NOTE_BURST_SECONDS = 1.3f

private fun noteBurst(midi: Int, startNs: Long): NoteBurst {
    val r = Random(startNs xor midi.toLong())
    return NoteBurst(midi, startNs, List(12) { Particle.random(r, finale = false) })
}

/**
 * The collected notes, directly under the instrument they were played or tapped on, in a
 * card of their own so the empty state reads as a place notes will go rather than a gap
 * (2026-11-20; it was a bare row under the Listening card). One fixed height whatever it
 * holds, and Clear always present, dimmed with nothing to clear, so nothing below moves.
 *
 * Each note that arrives (tapped or heard) throws a small fountain of the About card's
 * sparks and notes from its chip, drawn by the shared [drawParticles]. Notes already there
 * when the page opens do not, nor does a removal. The burst is drawn over the page, above
 * the cards either side, so a spark falling past the card's edge is not cut off.
 */
@Composable
private fun NotesStrip(
    notes: List<Int>,
    spell: (Int) -> String,
    octaveOf: (Int) -> Int,
    degreeOf: (Int) -> String,
    onRemove: (Int) -> Unit,
    onClear: () -> Unit,
) {
    // Chip centres in the strip's own coordinates, read at draw time, so a burst follows
    // its chip as the sorted row shifts to make room for it.
    val centres = remember { mutableStateMapOf<Int, Offset>() }
    var stripCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val bursts = remember { mutableStateListOf<NoteBurst>() }
    var frameNs by remember { mutableLongStateOf(0L) }
    val known = remember { arrayOf<Set<Int>?>(null) }

    LaunchedEffect(notes) {
        val now = notes.toSet()
        val before = known[0]
        known[0] = now
        if (before == null) return@LaunchedEffect   // the notes the page opened with
        val added = now - before
        if (added.isEmpty()) return@LaunchedEffect
        val t = withFrameNanos { it }
        added.forEach { bursts += noteBurst(it, t) }
    }
    LaunchedEffect(bursts.isNotEmpty()) {
        while (bursts.isNotEmpty()) {
            withFrameNanos { t ->
                frameNs = t
                bursts.removeAll { (t - it.startNs) / 1e9f > NOTE_BURST_SECONDS }
            }
        }
    }

    Box(Modifier.zIndex(1f)) {
        AppCard(
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
            modifier = Modifier.onGloballyPositioned { stripCoords = it },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().height(NOTES_STRIP_HEIGHT),
            ) {
                if (notes.isEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        AppIcon(
                            AppIcons.MusicNote, contentDescription = null,
                            tint = AppColors.textDim, modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "No notes yet",
                            color = AppColors.textDim,
                            fontSize = 12.sp, lineHeight = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    ) {
                        notes.forEach { midi ->
                            key(midi) {
                                NoteChip(
                                    name = spell(midi),
                                    octave = octaveOf(midi),
                                    degree = degreeOf(midi),
                                    onRemove = { onRemove(midi) },
                                    modifier = Modifier.onGloballyPositioned { c ->
                                        val strip = stripCoords ?: return@onGloballyPositioned
                                        if (strip.isAttached && c.isAttached) {
                                            centres[midi] = strip.localPositionOf(
                                                c, Offset(c.size.width / 2f, c.size.height / 2f),
                                            )
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
                // Always present, dimmed when there is nothing to clear, so the row never changes shape.
                Text(
                    "Clear",
                    color = AppColors.textMuted,
                    fontSize = 12.sp, lineHeight = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .alpha(if (notes.isEmpty()) 0.35f else 1f)
                        .clickable(
                            enabled = notes.isNotEmpty(),
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onClear,
                        ),
                )
            }
        }
        Canvas(Modifier.matchParentSize()) {
            // Read the frame clock before anything can return, or the canvas never redraws.
            val now = frameNs
            bursts.forEach { b ->
                val c = centres[b.midi] ?: return@forEach
                // A chip scrolled out of the row bursts from the row's nearer end.
                val origin = Offset(c.x.coerceIn(0f, size.width), c.y)
                drawParticles(b.particles, origin, ((now - b.startNs) / 1e9f).coerceAtLeast(0f))
            }
        }
    }
}

/**
 * One collected note: its spelled name, its octave, and its degree in the chord. All chips
 * look alike; the gold "R" already marks the root. A first cut rimmed the first-arrived
 * chip in gold as "the bass", which it was not (the bass is the lowest note, whichever
 * came first), and the dev read it as an unexplained highlight.
 */
@Composable
private fun NoteChip(
    name: String,
    octave: Int,
    degree: String,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AppInset(
        onClick = onRemove,
        shape = AppRadius.Chip,
        modifier = modifier
            .height(NOTES_STRIP_HEIGHT)
            .semantics { contentDescription = "$name$octave, $degree. Tap to remove" },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 10.dp, end = 6.dp),
        ) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = AppColors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Black)) {
                        append(name)
                    }
                    withStyle(SpanStyle(color = AppColors.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold)) {
                        append(octave.toString())
                    }
                },
                lineHeight = 18.sp,
                maxLines = 1,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                degree,
                color = if (degree == "R") AppColors.gold else AppColors.textAccent,
                fontSize = 10.sp, lineHeight = 14.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.width(4.dp))
            AppIcon(
                glyph = AppIcons.Close,
                contentDescription = null,
                tint = AppColors.textDim,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

// ── Chord card: what the notes are ───────────────────────────────────────────────

@Composable
private fun ChordHero(reading: ChordReading) {
    AppCard(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 14.dp)) {
            // The reading changes as a whole, so it crossfades as a whole. Every line below
            // has a pinned line count, so the card is the same height for every reading.
            Crossfade(targetState = reading, animationSpec = tween(220), label = "chordHero") { r ->
                Column {
                    // The eyebrow doubles as the page's only name: "CHORD FINDER" in the
                    // resting state, since no tab carries a heading and a beginner needs the
                    // words somewhere; the reading's own label once there is one.
                    CardHeaderLabel(when (r) {
                            ChordReading.Empty -> "CHORD FINDER"
                            is ChordReading.Single -> "ONE NOTE"
                            is ChordReading.Dyad -> "INTERVAL"
                            is ChordReading.Identified -> "CHORD"
                            is ChordReading.Unnamed -> "NO COMMON NAME"
                        })
                    Spacer(Modifier.height(4.dp))
                    when (r) {
                        ChordReading.Empty -> {
                            HeroSymbol(root = "", suffix = "Play or tap notes")
                            HeroCaption(
                                name = "Name any chord, one note at a time.",
                                about = "Play it as an arpeggio into the mic, or tap it. The lowest note " +
                                    "is the bass; a note below it starts the next chord.",
                            )
                        }
                        is ChordReading.Single -> {
                            HeroSymbol(root = r.name, suffix = "")
                            HeroCaption(
                                name = NoteNames.labelOf(r.midi),
                                about = "One note. Add another to see the interval, a third to name the chord.",
                            )
                        }
                        is ChordReading.Dyad -> {
                            val power = r.powerChord
                            HeroSymbol(
                                root = power?.rootName ?: NoteNames.nameOf(r.lowMidi),
                                suffix = power?.type?.symbol ?: "",
                                slash = if (power == null) " ${NoteNames.nameOf(r.highMidi)}" else "",
                            )
                            HeroCaption(
                                name = r.intervalName + if (power != null) ", a power chord" else "",
                                about = power?.type?.about
                                    ?: "Two notes make an interval, not yet a chord.",
                            )
                        }
                        is ChordReading.Identified -> {
                            val m = r.best
                            HeroSymbol(
                                root = m.rootName,
                                suffix = m.type.symbol + if (m.omittedFifth) "(no 5)" else "",
                                slash = if (m.isSlash) "/" + m.spell(m.bass) else "",
                            )
                            HeroCaption(name = m.fullName, about = m.type.about)
                        }
                        is ChordReading.Unnamed -> {
                            HeroSymbol(
                                root = NoteNames.nameOf(r.bass),
                                suffix = " " + r.pitchClasses.filter { it != r.bass }
                                    .joinToString(" ") { NoteNames.nameOf(it) },
                            )
                            HeroCaption(
                                name = "From the bass: " + r.pitchClasses
                                    .joinToString(" · ") { ChordTheory.degreeFromBass(it, r.bass) },
                                about = "These notes do not form a chord in the dictionary.",
                            )
                        }
                    }
                }
            }
        }
}

// ── Hear-it strip ────────────────────────────────────────────────────────────────

private val HEAR_KEY_SIZE = 52.dp

/**
 * Play the collected notes back: an arpeggio from the bass up, then the chord together.
 *
 * Its own row rather than a button beside Clear, which was tried on paper and cramped the
 * notes strip. The key is the drone's [PlayStopKey], on the right where the drone keeps
 * its own, so the two "start a sound" controls in the app are one asset in one place:
 * purple play when there is something to hear, red stop while it sounds, dimmed with
 * nothing to play. Left of it, two lines of label over the pace choice (Slow for a
 * beginner who wants to hear each note land, Quick for the web tool's ripple); the chips
 * grey out with the key, because lit pills beside a dim key read as the thing to tap to
 * start the sound, which the dev found confusing on the first build.
 *
 * Two rows (2026-11-20; it had a third, a pinned two-line caption, which made the card tall
 * for one key and two chips): the header carries the caption on its right ("Bass up, then all
 * together", "Add notes to hear them", or "Sounding" in gold while it plays), kept short
 * enough to sit beside "HEAR IT" on a 360 dp phone at 1.3x fonts; below it the pace chips
 * share a row with the key. Earlier layouts that failed: label, chips and key on one line
 * ellipsed the subtitle on narrow phones ("Arpeggio, then tog..."), and chips stacked under
 * a two-line label read as squashed. Every slot is pinned; only colours and words change.
 */
@Composable
private fun HearStrip(
    hasNotes: Boolean,
    playing: Boolean,
    pace: ChordPlaybackPace,
    onHear: () -> Unit,
    onSetPace: (ChordPlaybackPace) -> Unit,
) {
    AppCard {
            // Header: label left, what the key does (or "Sounding") right.
            PinnedSlot(lineHeight = 18.sp) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    CardHeaderLabel("HEAR IT")
                    Spacer(Modifier.width(12.dp))
                    Text(
                        when {
                            playing -> "Sounding"
                            hasNotes -> "Bass up, then all together"
                            else -> "Add notes to hear them"
                        },
                        color = when {
                            playing -> AppColors.gold
                            hasNotes -> AppColors.textMuted
                            else -> AppColors.textDim
                        },
                        fontSize = if (playing) 14.sp else 11.sp,
                        lineHeight = 18.sp,
                        fontWeight = if (playing) FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.End,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // The pace chips share the row with the key and centre on it. Greyed out and
            // inert with nothing to hear, so they cannot be mistaken for the play key.
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.weight(1f).alpha(if (hasNotes) 1f else 0.35f)) {
                    ChordPlaybackPace.entries.forEach { option ->
                        AppFilterChip(
                            selected = option == pace,
                            onClick = { onSetPace(option) },
                            enabled = hasNotes,
                            endPadding = if (option == ChordPlaybackPace.entries.last()) 0.dp else 8.dp,
                            modifier = Modifier.weight(1f),
                            label = {
                                Text(option.displayName, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                            },
                        )
                    }
                }
                Spacer(Modifier.width(18.dp))
                PlayStopKey(
                    playing = playing,
                    onClick = onHear,
                    enabled = hasNotes,
                    size = HEAR_KEY_SIZE,
                    playDescription = "Hear the chord",
                    stopDescription = "Stop the chord",
                )
            }
        }
}

// ── Tip strip: other readings, or what to do next ────────────────────────────────

/**
 * A small dedicated card under the chord: the other readings of these notes when there
 * are any, otherwise the next step. Its own element rather than the chord card's last
 * row, so it reads as a helper rather than part of the result. Fixed height, the same
 * shape as the mic strip, down to the bare gold icon and the 12 dp after it; only the
 * words change. The icon alone marks it (a bulb for the next step, arrows for other
 * readings); a "NEXT"/"ALSO" caption was tried and was one word too many for a strip.
 */
/** Two lines of 15 sp tip, which also clears the 26 dp icon. */
private val TIP_ROW_HEIGHT = 30.dp

/**
 * The next step for this reading. Steady's tips carry its one instruction, let the note
 * ring a moment, wherever the step is to play another note: a player who taps Steady and
 * keeps playing at Fast's pace would otherwise see notes go missing with no word why.
 * Fast has no instruction of its own; playing normally is what it is for.
 */
private fun tipFor(reading: ChordReading, engine: ChordEngine): String {
    val steady = engine == ChordEngine.MCLEOD
    return when (reading) {
        ChordReading.Empty ->
            if (steady) "Tap the instrument, or play a chord one note at a time, letting each ring a moment."
            else "Tap the instrument, or play a chord one note at a time."
        is ChordReading.Single ->
            if (steady) "Add a second note for the interval, and let it ring a moment."
            else "Add a second note for the interval."
        is ChordReading.Dyad ->
            if (steady) "Add a third note to name the chord, and let it ring a moment."
            else "Add a third note to name the chord."
        is ChordReading.Identified -> "Next chord: start from its lowest note, or tap Clear."
        is ChordReading.Unnamed -> "Remove a note, or add the missing one."
    }
}

@Composable
private fun TipStrip(reading: ChordReading, engine: ChordEngine) {
    // Two lines of tip at the phone's font scale, never less than the icon's 30 dp: a flat
    // 30 dp cut the second line off at 1.3x fonts.
    val rowHeight = with(LocalDensity.current) { maxOf(TIP_ROW_HEIGHT, (15.sp * 2).toDp()) }
    AppCard(contentPadding = PaddingValues(0.dp)) {
        Crossfade(targetState = reading, animationSpec = tween(220), label = "chordTip") { r ->
            val alternatives = (r as? ChordReading.Identified)?.alternatives.orEmpty()
            // Fixed row height with room for two lines of tip, so a longer sentence wraps
            // instead of being cut off and the strip is the same height for every reading.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .height(rowHeight),
            ) {
                // Bare gold glyph in the same 26 dp slot as the mic strip's icon: the app's
                // strips carry their icon without a disc behind it, so this one does too.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(26.dp),
                ) {
                    AppIcon(
                        glyph = if (alternatives.isNotEmpty()) AppIcons.Swap else AppIcons.Lightbulb,
                        contentDescription = null,
                        tint = AppColors.gold,
                        modifier = Modifier.size(17.dp),
                    )
                }
                // The same 12 dp as the mic strip keeps between its icon and its meter. No
                // "NEXT"/"ALSO" word: the bulb and the swap arrows say what the strip is.
                Spacer(Modifier.width(12.dp))
                if (alternatives.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    ) {
                        alternatives.forEach { alt -> GoldPill(text = alt.symbol) }
                    }
                } else {
                    Text(
                        tipFor(r, engine),
                        color = AppColors.textSecondary,
                        fontSize = 11.sp, lineHeight = 15.sp,
                        // Literal line height, so two lines are exactly the row's 2 x 15 sp.
                        style = PinnedLines,
                        maxLines = 2,
                        modifier = Modifier.weight(1f).wrapContentHeight(unbounded = true),
                    )
                }
            }
        }
    }
}

/** The big name: root in gold, quality and slash smaller beside it, sharing a baseline. */
@Composable
private fun HeroSymbol(root: String, suffix: String, slash: String = "") = PinnedSlot(lineHeight = 50.sp) {
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = AppColors.gold, fontSize = 44.sp, fontWeight = FontWeight.Black)) {
                append(root)
            }
            withStyle(SpanStyle(color = AppColors.textPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)) {
                append(suffix)
            }
            withStyle(SpanStyle(color = AppColors.textSecondary, fontSize = 24.sp, fontWeight = FontWeight.Medium)) {
                append(slash)
            }
        },
        // Pinned to the tallest span, so a suffix-only line (the empty state) is as tall
        // as one with a 44 sp root.
        fontSize = 44.sp,
        lineHeight = 50.sp,
        maxLines = 1,
        style = PinnedLines,
    )
}

@Composable
private fun HeroCaption(name: String, about: String) {
    Spacer(Modifier.height(2.dp))
    PinnedSlot(lineHeight = 17.sp) {
        Text(
            name,
            color = AppColors.textSecondary,
            fontSize = 13.sp, lineHeight = 17.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            style = PinnedLines,
        )
    }
    Spacer(Modifier.height(4.dp))
    // Top-aligned with minLines, so a one-line "about" sits on the first line of its two
    // rather than floating between them.
    PinnedSlot(lineHeight = 15.sp, lines = 2, alignment = Alignment.TopStart) {
        Text(
            about,
            color = AppColors.textMuted,
            fontSize = 11.sp, lineHeight = 15.sp,
            minLines = 2, maxLines = 2,
            style = PinnedLines,
        )
    }
}

// ── Previews ─────────────────────────────────────────────────────────────────────

@Preview(showBackground = true, backgroundColor = 0xFF0D0B1E, widthDp = 360, heightDp = 780)
@Composable
private fun ChordFinderIdentifiedPreview() {
    val notes = listOf(48, 52, 55, 57)
    ChordFinderContent(
        notes = notes,
        reading = ChordTheory.identify(notes),
        instrument = ChordInstrument.GUITAR,
        listening = true,
        micEnabled = true,
        heard = null,
        amplitude = 0.08f,
        listeningState = ListeningState.QUIET,
        micGranted = true,
    )
}

@Preview(showBackground = true, backgroundColor = 0xFF0D0B1E, widthDp = 360, heightDp = 780)
@Composable
private fun ChordFinderEmptyPianoPreview() {
    ChordFinderContent(
        notes = emptyList(),
        reading = ChordReading.Empty,
        instrument = ChordInstrument.PIANO,
        listening = false,
        micEnabled = false,
        heard = null,
        amplitude = 0f,
        listeningState = null,
        micGranted = false,
    )
}
