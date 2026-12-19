package com.example.metrognome.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.example.metrognome.ui.components.AppCard
import com.example.metrognome.ui.components.AppSwitch
import com.example.metrognome.ui.components.CardGap
import com.example.metrognome.ui.components.CardHeader
import com.example.metrognome.ui.components.GoldSlider
import com.example.metrognome.ui.components.tapDelight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.Modifier
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.metrognome.BuildConfig
import com.example.metrognome.dev.DevEasterEgg
import com.example.metrognome.debug.settings.DevToolsSection
import com.example.metrognome.dev.DevTapTarget
import com.example.metrognome.ui.components.AdBannerView
import com.example.metrognome.ui.overlays.UnlockCelebrationOverlay
import com.example.metrognome.ui.overlays.ItemPreviewCanvas
import com.example.metrognome.ui.overlays.MicCheckOverlay
import com.example.metrognome.ui.components.MicOptIn
import com.example.metrognome.ui.components.rememberMicPermissionRecovery
import com.example.metrognome.ui.components.metro_items.METRO_ITEM_REGISTRY
import com.example.metrognome.ui.components.metro_items.progressLabel
import com.example.metrognome.ui.components.metro_items.unlockProgress
import com.example.metrognome.ui.components.metro_items.displayText
import com.example.metrognome.billing.PurchasableItemDef
import com.example.metrognome.billing.PURCHASABLE_ITEM_REGISTRY
import com.example.metrognome.ui.components.OwnedBadge
import com.example.metrognome.ui.dialogs.GrooveCheckRecalibrateDialog
import com.example.metrognome.notifications.NotificationPermissionState
import com.example.metrognome.ui.components.GoldButton
import com.example.metrognome.ui.components.AdFreeTimeLeft
import com.example.metrognome.ui.theme.AppColors
import com.example.metrognome.viewmodel.MetronomeViewModel
import kotlin.math.roundToInt

private val itemOwnedMessages = mapOf(
    "glissie_fairy" to "Glissie is in your collection. She knows how to make an entrance.",
)

@Composable
fun SettingsScreen(
    vm: MetronomeViewModel,
    onTriggerFeedback: () -> Unit = {},
    onSimulateTuner: () -> Unit = {},
    onStopTunerSimulation: () -> Unit = {},
    notificationPermission: NotificationPermissionState? = null,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val bpm by vm.bpm.collectAsStateWithLifecycle()
    val volume by vm.volume.collectAsStateWithLifecycle()
    val flashOnBeat by vm.flashOnBeat.collectAsStateWithLifecycle()
    var isDevMode by remember { mutableStateOf(DevEasterEgg.isDevModeActive(context)) }
    var showMicCheck by remember { mutableStateOf(false) }
    // Shown when an already-calibrated user flips Groove Check back on: re-enable vs re-check.
    var showRecalPrompt by remember { mutableStateOf(false) }
    // Bumped when the mic check closes (or is reset) so the toggle re-reads engine state.
    var micCheckRefresh by remember { mutableIntStateOf(0) }

    // Live RECORD_AUDIO state, checked fresh (not trusted from the stored micModeEnabled
    // flag): after an uninstall/reinstall, Android restores SharedPreferences via backup
    // but never restores runtime permission grants, so micModeEnabled can read true while
    // the OS permission is actually gone. This is what lets the toggle notice that and
    // route back through a real permission request instead of silently no-op'ing. Shared
    // with Practice/Speed Trainer/Rhythm Game via MicPermissionRecovery.
    val micRecovery = rememberMicPermissionRecovery()

    // Re-reads on either a full Groove Check resolving (micCheckRefresh) or a lightweight
    // permission fix resolving (micRecovery.refreshKey) - both are monotonic counters, so
    // the sum changes whenever either one fires.
    val micCal = remember(micCheckRefresh + micRecovery.refreshKey) {
        com.example.metrognome.audio.selftest.MicCalibration.read(context)
    }

    val isAdFree by vm.isAdFree.collectAsStateWithLifecycle()
    // Why ads are off, for the Remove Ads card: only a purchase is "You're ad-free".
    val isAdFreePurchased by vm.isAdFreePurchased.collectAsStateWithLifecycle()
    val trialEndsAt by vm.adFreeTrial.endsAtWallMs.collectAsStateWithLifecycle()
    val gnotesAdFreeEndsAt by vm.rewardAdFreeEndsAt.collectAsStateWithLifecycle()
    val removeAdsPriceText by vm.removeAdsPriceText.collectAsStateWithLifecycle()
    val isBillingAvailable by vm.isBillingAvailable.collectAsStateWithLifecycle()
    val isPurchasing by vm.isPurchasing.collectAsStateWithLifecycle()
    val isBillingConnecting by vm.isBillingConnecting.collectAsStateWithLifecycle()
    // The failed-purchase toast is raised app-wide in MetroGnomeApp, not here: the Tuner
    // sells drone voices too, and a failure started from there must still be seen.

    val purchasedItemProductIds by vm.purchasedItemProductIds.collectAsStateWithLifecycle()
    val itemPrices by vm.itemPrices.collectAsStateWithLifecycle()
    val availableItemProductIds by vm.availableItemProductIds.collectAsStateWithLifecycle()
    val activeItemIds by vm.activeItemIds.collectAsStateWithLifecycle()

    val unlockQueue by vm.unlockQueue.collectAsStateWithLifecycle()
    var dialogItemDef  by remember { mutableStateOf<PurchasableItemDef?>(null) }


    LaunchedEffect(purchasedItemProductIds) {
        val def = dialogItemDef ?: return@LaunchedEffect
        if (def.productId in purchasedItemProductIds) {
            dialogItemDef = null
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.background)
            .statusBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Spacer(Modifier.height(16.dp))

            SettingsCard("Tempo") {

                // BPM slider
                SettingsSliderRow(
                    label = "Tempo",
                    value = bpm.toFloat(),
                    valueText = "$bpm BPM · ${tempoLabel(bpm)}",
                    range = 20f..300f,
                    onValueChange = { vm.setBpm(it.roundToInt()) }
                )
            }
            Spacer(Modifier.height(CardGap))
            SettingsCard("Sound") {

                // The single, app-wide mic-mode toggle. Speed Trainer, Practice, and the
                // Rhythm Game all use the result; there is no per-feature toggle. Turning it on
                // requires a passing self-test — if the device is not calibrated yet, the check
                // runs first and the toggle reflects the outcome (so the X / a fail leaves it
                // off). The click voices themselves live on the sound stage (the Home pill).
                MicOptIn(
                    // ANDed with live permission: if the OS grant is gone (stale post-reinstall
                    // state) the switch reads as off, so the "permission required" copy and the
                    // onRequestPermission path actually engage instead of silently no-op'ing.
                    enabled = micCal.isActive && micRecovery.micGranted,
                    hasMicPermission = micRecovery.micGranted,
                    onToggle = {
                        val store = com.example.metrognome.audio.selftest.SelfTestCalibrationStore(context)
                        when {
                            micCal.isActive    -> { store.micModeEnabled = false; micCheckRefresh++ }
                            // Already calibrated and turning back on: ask whether to re-enable as-is
                            // or re-run the check, rather than silently re-enabling.
                            micCal.isCalibrated -> showRecalPrompt = true
                            else                -> showMicCheck = true
                        }
                    },
                    onRequestPermission = {
                        // Reinstall recovery: this device already proved itself, so if it's
                        // calibrated only the OS grant is missing - go straight for it (or App
                        // Settings if permanently denied) instead of re-running the whole check.
                        if (micCal.isCalibrated) micRecovery.fixPermission()
                        else showMicCheck = true
                    },
                    isPermanentlyDenied = micRecovery.micPermanentlyDenied,
                )

                Spacer(Modifier.height(10.dp))

                // Volume slider
                SettingsSliderRow(
                    label = "Click Volume",
                    value = volume,
                    valueText = "${(volume * 100).roundToInt()}%",
                    range = 0f..1f,
                    onValueChange = { vm.setVolume(it) },
                )
            }
            Spacer(Modifier.height(CardGap))
            SettingsCard("Visual") {

                SettingsSwitchRow(
                    checked = flashOnBeat,
                    onChecked = { vm.setFlashOnBeat(it) }
                )
            }
            if (notificationPermission != null) {
                Spacer(Modifier.height(CardGap))
                SettingsCard("System") {
                    NotificationsRow(state = notificationPermission)
                }
            }
            Spacer(Modifier.height(CardGap))
            SettingsCard("Items") {

                // Metro's backdrop: the Night Backdrop item's four views, above Glissie.
                val backdropEntry = remember {
                    METRO_ITEM_REGISTRY.first { it.item.id == com.example.metrognome.ui.components.metro_items.items.NightBackdrop.id }
                }
                val backdropUnlocked = backdropEntry.item.id in activeItemIds
                val backdropUnlockText = remember { backdropEntry.condition.displayText() }
                val backdropProgress = remember(activeItemIds) { backdropEntry.condition.unlockProgress(vm.itemTracker) }
                val backdropProgressLabel = remember(activeItemIds) { backdropEntry.condition.progressLabel(vm.itemTracker) }
                // Plain remember: the picker closes when the tab is left.
                var showBackdropDialog by remember { mutableStateOf(false) }
                com.example.metrognome.ui.backdrop.BackdropSection(
                    unlocked = backdropUnlocked,
                    unlockText = backdropUnlockText,
                    progress = backdropProgress,
                    progressLabel = backdropProgressLabel,
                    onOpen = { showBackdropDialog = true },
                )
                if (showBackdropDialog) {
                    com.example.metrognome.ui.backdrop.BackdropDialog(
                        unlocked = backdropUnlocked,
                        unlockText = backdropUnlockText,
                        progress = backdropProgress,
                        progressLabel = backdropProgressLabel,
                        onChoose = vm::setBackdrop,
                        onDismiss = { showBackdropDialog = false },
                    )
                }

                PURCHASABLE_ITEM_REGISTRY.forEach { def ->
                    val alreadyUnlocked = def.itemId in activeItemIds
                    PurchasableItemRow(
                        def = def,
                        alreadyUnlocked = alreadyUnlocked,
                        priceText = itemPrices[def.productId],
                        isBillingConnecting = isBillingConnecting,
                        isAvailable = def.productId in availableItemProductIds,
                        ownedMessage = itemOwnedMessages[def.itemId] ?: "She's all yours.",
                        onClick = { dialogItemDef = def }
                    )
                }
            }
            Spacer(Modifier.height(CardGap))
            SettingsCard("Remove Ads") {

                RemoveAdsSection(
                    purchased = isAdFreePurchased,
                    trialEndsAt = trialEndsAt,
                    gnotesAdFreeEndsAt = gnotesAdFreeEndsAt,
                    priceText = removeAdsPriceText,
                    isBillingAvailable = isBillingAvailable,
                    isPurchasing = isPurchasing,
                    isBillingConnecting = isBillingConnecting,
                    onPurchase = {
                        activity?.let {
                            if (trialEndsAt != null) vm.purchaseRemoveAdsFromTrial(it, "settings_trial")
                            else vm.purchaseRemoveAds(it)
                        }
                    },
                    onRestore  = { vm.restorePurchases() },
                )
            }
            Spacer(Modifier.height(CardGap))
            // The whole card is the tap target (header and padding included), so the
            // squash and the burst belong to the card, not just to its two lines of text.
            // The dev egg lives on the Build line only. When it wrapped the whole card, the
            // delight's escalating tap combo invited exactly the long-press-then-rapid-tapping
            // the egg listens for, and players unlocked dev mode by playing with the card.
            Box(Modifier.fillMaxWidth().tapDelight()) {
                SettingsCard("About") {
                    Column {
                        Text(
                            "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                            color = AppColors.textMuted,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                        DevTapTarget(onToggled = { isDevMode = it }) {
                            Text(
                                buildString {
                                    append("Build: ${if (BuildConfig.DEBUG) "Debug" else "Release"}")
                                    if (!BuildConfig.DEBUG && DevEasterEgg.isManuallyEnabled(context)) {
                                        append(" · Dev Mode ✓")
                                    }
                                },
                                color = if (isDevMode) AppColors.gold else AppColors.textMuted,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            if (isDevMode) {
                DevToolsSection(
                    vm = vm,
                    micCal = micCal,
                    onTriggerFeedback = onTriggerFeedback,
                    onSimulateTuner = onSimulateTuner,
                    onStopTunerSimulation = onStopTunerSimulation,
                    onMicStateChanged = { micCheckRefresh++ },
                )
            }

            if (showMicCheck) {
                MicCheckOverlay(
                    onDismiss = {
                        showMicCheck = false
                        // Enable the toggle iff the check left a passing calibration; an X or a
                        // fail leaves it off ("read from the engine").
                        val store = com.example.metrognome.audio.selftest.SelfTestCalibrationStore(context)
                        if (store.isCalibrated) store.micModeEnabled = true
                        micCheckRefresh++
                    },
                    // Credit any resolved run toward the Groove Check item unlock. Queues the
                    // celebration; it surfaces when the user next visits the Gnome/Rhythm screen.
                    onRunCompleted = {
                        vm.itemTracker.recordMicCheckCompleted()
                        vm.checkForNewUnlocks()
                    },
                )
            }

            if (showRecalPrompt) {
                GrooveCheckRecalibrateDialog(
                    onReEnable = {
                        com.example.metrognome.audio.selftest.SelfTestCalibrationStore(context).micModeEnabled = true
                        micCheckRefresh++
                        showRecalPrompt = false
                    },
                    onRecalibrate = {
                        showRecalPrompt = false
                        showMicCheck = true   // same self-test flow a first-time user runs
                    },
                    onDismiss = { showRecalPrompt = false },
                )
            }

            Spacer(Modifier.height(8.dp))
        }

        if (!isAdFree) {
            AdBannerView(modifier = Modifier.fillMaxWidth())
        }
    }

    dialogItemDef?.let { def ->
        val entry = METRO_ITEM_REGISTRY.find { it.item.id == def.itemId }
        if (entry != null) {
            PurchasableItemDialog(
                def = def,
                entry = entry,
                alreadyUnlocked = def.itemId in activeItemIds,
                priceText = itemPrices[def.productId],
                isPurchasing = isPurchasing,
                isBillingConnecting = isBillingConnecting,
                isAvailable = def.productId in availableItemProductIds,
                onPurchase = { activity?.let { vm.purchaseItem(it, def.productId) } },
                onRestore = { vm.restorePurchases() },
                onDismiss = { dialogItemDef = null }
            )
        }
    }

    unlockQueue.firstOrNull()?.let { entry ->
        UnlockCelebrationOverlay(
            entry = entry,
            onDismiss = { vm.markCelebrated(entry.item.id) },
        )
    }
    } // close outer Box
}

@Composable
private fun PurchasableItemRow(
    def: PurchasableItemDef,
    alreadyUnlocked: Boolean,
    priceText: String?,
    isBillingConnecting: Boolean,
    isAvailable: Boolean,
    ownedMessage: String,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.padding(bottom = 14.dp)) {
        Text(
            def.displayName,
            color = AppColors.textPrimary,
            modifier = Modifier.padding(bottom = 2.dp)
        )
        // Once owned, drop the sales-pitch description and show only the collection subtext,
        // mirroring the ad-free section (heading + owned message, no advertising copy).
        if (!alreadyUnlocked) {
            Text(
                def.description,
                color = AppColors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }
        if (alreadyUnlocked) {
            OwnedBadge(ownedMessage)
        } else when {
            isBillingConnecting -> {
                Text(
                    text = "Loading…",
                    color = AppColors.textMuted,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontStyle = FontStyle.Italic,
                )
            }
            !isAvailable -> {
                Text(
                    text = "Unavailable",
                    color = AppColors.textMuted,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontStyle = FontStyle.Italic,
                )
            }
            else -> {
                val buttonLabel = if (priceText != null) "Get ${def.displayName} - $priceText"
                                  else "Get ${def.displayName}"
                GoldButton(buttonLabel, onClick, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun PurchasableItemDialog(
    def: PurchasableItemDef,
    entry: com.example.metrognome.ui.components.metro_items.MetroItemEntry,
    alreadyUnlocked: Boolean,
    priceText: String?,
    isPurchasing: Boolean,
    isBillingConnecting: Boolean,
    isAvailable: Boolean,
    onPurchase: () -> Unit,
    onRestore: () -> Unit,
    onDismiss: () -> Unit,
) {
    com.example.metrognome.ui.dialogs.PremiumPurchaseDialog(
        title              = def.displayName,
        description        = def.description,
        actionLabel        = "Get ${def.displayName}",
        priceText          = priceText,
        isPurchasing       = isPurchasing,
        isBillingConnecting = isBillingConnecting,
        isAvailable        = isAvailable,
        alreadyUnlocked    = alreadyUnlocked,
        onPurchase         = onPurchase,
        onRestore          = onRestore,
        onDismiss          = onDismiss,
        previewContent     = { ItemPreviewCanvas(entry = entry, modifier = Modifier.size(width = 220.dp, height = 170.dp)) },
        belowDescription   = if (alreadyUnlocked) null else {
            {
                Text(
                    text = def.unlockAlternative.replaceFirstChar { it.uppercase() },
                    color = AppColors.textMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    fontStyle = FontStyle.Italic,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        },
    )
}

/**
 * Remove Ads. Says why ads are off, never just that they are: a purchase is "You're ad-free";
 * the ad-free trial and the daily-Gnotes ad-free days each show their own live countdown and
 * when ads return, above the purchase, which stays on offer (buying ends the trial at once).
 */
@Composable
private fun RemoveAdsSection(
    purchased: Boolean,
    trialEndsAt: Long?,
    gnotesAdFreeEndsAt: Long?,
    priceText: String?,
    isBillingAvailable: Boolean,
    isPurchasing: Boolean,
    isBillingConnecting: Boolean,
    onPurchase: () -> Unit,
    onRestore: () -> Unit,
) {
    Column(modifier = Modifier.padding(bottom = 4.dp)) {
        Text(
            // CTA before purchase; a settled confirmation after it, so owners are not shown the
            // same "Go ad-free" pitch they already paid for. Styling stays identical to the other
            // owned surfaces (e.g. Glissie) for consistency: only the words change.
            text = when {
                purchased -> "You're ad-free"
                trialEndsAt != null -> "Keep it ad-free"
                else -> "Go ad-free"
            },
            color = AppColors.textPrimary,
            modifier = Modifier.padding(bottom = 4.dp),
        )

        if (purchased) {
            OwnedBadge("You have the ad-free version. Metro plays without interruptions.")
            return
        }

        if (trialEndsAt != null) {
            AdFreeTimeLeft(
                title = "Ad-free trial",
                endsAtWallMs = trialEndsAt,
                modifier = Modifier.padding(top = 6.dp, bottom = 8.dp),
            )
            Text(
                text = "No ads at all until then, and Metro has the full stage. The time runs " +
                    "whether the app is open or closed; when it ends, ads come back and you'll be told.",
                color = AppColors.textMuted,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        if (gnotesAdFreeEndsAt != null) {
            AdFreeTimeLeft(
                title = "Ad-free for your daily Gnotes goal",
                endsAtWallMs = gnotesAdFreeEndsAt,
                modifier = Modifier.padding(top = 6.dp, bottom = 12.dp),
            )
        }

        Text(
            text = "Remove all ads, banner and full-screen, and Metro gets more room to dance. " +
                    "A bigger canvas, no interruptions. One-time purchase, forever.",
            color = AppColors.textSecondary,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            modifier = Modifier.padding(bottom = 14.dp),
        )

        when {
            isBillingConnecting -> {
                Text(
                    text = "Loading…",
                    color = AppColors.textMuted,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontStyle = FontStyle.Italic,
                )
            }

            !isBillingAvailable && priceText == null -> {
                Text(
                    text = "Unavailable",
                    color = AppColors.textMuted,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontStyle = FontStyle.Italic,
                )
            }

            else -> {
                val buttonLabel = when {
                    isPurchasing -> "Please wait…"
                    priceText != null -> "Remove Ads - $priceText"
                    else -> "Remove Ads"
                }
                GoldButton(buttonLabel, onPurchase, Modifier.fillMaxWidth(), enabled = !isPurchasing && isBillingAvailable)
            }
        }
    }
}

/** One Settings section: the app's card with the standard caps header. */
@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    AppCard(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 4.dp)) {
        CardHeader(title.uppercase())
        Spacer(Modifier.height(14.dp))
        content()
    }
}

@Composable
private fun SettingsSliderRow(
    label: String,
    value: Float,
    valueText: String,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    bottomPadding: Dp = 16.dp,
) {
    Column(modifier = Modifier.padding(bottom = bottomPadding)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, color = AppColors.textPrimary, fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f))
            Text(
                valueText,
                color = AppColors.textSecondary,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
        }
        GoldSlider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
        )
    }
}

@Composable
private fun SettingsRow(
    label: String,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(modifier = Modifier.padding(bottom = 14.dp)) {
        if (trailing == null) {
            Text(label, color = AppColors.textPrimary, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(bottom = 8.dp))
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 8.dp),
            ) {
                Text(label, color = AppColors.textPrimary, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(10.dp))
                trailing()
            }
        }
        content()
    }
}

@Composable
private fun SettingsSwitchRow(
    checked: Boolean,
    onChecked: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Flash on Beat", color = AppColors.textPrimary, fontWeight = FontWeight.Medium)
            Text("Golden screen flash on each beat", color = AppColors.textMuted, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Spacer(Modifier.width(12.dp))
        AppSwitch(
            checked = checked,
            onCheckedChange = onChecked,
            label = "Flash on Beat",
        )
    }
}

/**
 * Self-serve entry point for the notification permission - always live, never a stored
 * flag (that's exactly the bug the mic toggle had after a reinstall). The switch always
 * reflects the real OS permission, checked fresh on every recomposition via
 * [NotificationPermissionState.granted].
 *
 * Since an app cannot revoke its own POST_NOTIFICATIONS grant, tapping while already
 * granted opens the system per-app notification screen instead of pretending to toggle
 * something locally - the OS is the single source of truth either direction.
 */
@Composable
private fun NotificationsRow(state: NotificationPermissionState) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Notifications", color = AppColors.textPrimary, fontWeight = FontWeight.Medium)
            Text(
                when {
                    state.granted -> "New sounds, features, and app news"
                    state.permanentlyDenied -> "Blocked. Tap to open App Settings."
                    else -> "Get notified about new sounds and features"
                },
                color = if (state.permanentlyDenied) AppColors.goldSoft else AppColors.textMuted,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
        }
        Spacer(Modifier.width(12.dp))
        AppSwitch(
            label = "Notifications",
            checked = state.granted,
            onCheckedChange = {
                if (state.granted) {
                    context.startActivity(
                        android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                        }
                    )
                } else {
                    state.request()
                }
            }
        )
    }
}
