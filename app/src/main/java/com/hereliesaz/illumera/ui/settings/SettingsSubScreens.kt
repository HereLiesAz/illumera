package com.hereliesaz.illumera.ui.settings

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import com.hereliesaz.illumera.crash.CrashReporting
import com.hereliesaz.illumera.ui.audio.rememberCinematicAudioPreferences
import com.hereliesaz.illumera.ui.audio.setCinematicAudioPreference
import com.hereliesaz.illumera.ui.addons.VoidButton
import com.hereliesaz.illumera.ui.addons.VoidDialog
import com.hereliesaz.illumera.ui.components.ButtonEmphasis
import com.hereliesaz.illumera.ui.addons.VoidInput
import com.hereliesaz.illumera.ui.components.buttonColors
import com.hereliesaz.illumera.ui.details.FilterDropdown
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.focusProperties
import com.hereliesaz.illumera.ui.audio.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.hereliesaz.illumera.BuildConfig
import com.hereliesaz.illumera.R
import com.hereliesaz.illumera.data.model.ProfileEntity
import com.hereliesaz.illumera.data.model.ThemeEntity
import com.hereliesaz.illumera.data.update.AppUpdateManager
import com.hereliesaz.illumera.data.update.ManualUpdateCheck
import com.hereliesaz.illumera.data.update.PlayStoreUpdateState
import com.hereliesaz.illumera.data.update.UpdateState
import com.hereliesaz.illumera.ui.details.GlassSidebarScaffold
import com.hereliesaz.illumera.ui.theme.ThemeManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Theme settings section - allows selecting preset or creating custom themes
 */
@Composable
fun ThemeSettings(
    currentProfile: ProfileEntity?,
    themeManager: ThemeManager = hiltViewModel(),
    onGoBack: () -> Unit,
    isTopNav: Boolean = false
) {
    if (currentProfile == null) return
    
    var editingTheme by remember { mutableStateOf<ThemeEntity?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }
    
    // Show editor when creating or editing
    if (isCreatingNew || editingTheme != null) {
        ThemeEditorScreen(
            editingTheme = editingTheme,
            onSave = { name, primary, background ->
                if (editingTheme != null) {
                    // Update existing custom theme
                    themeManager.updateCustomTheme(
                        editingTheme!!.copy(
                            name = name,
                            primaryColor = primary,
                            backgroundColor = background
                        )
                    )
                } else {
                    // Create new custom theme and assign to profile
                    themeManager.createCustomTheme(name, primary, background, selectForProfileId = currentProfile.id)
                }
                editingTheme = null
                isCreatingNew = false
                onGoBack() // Focus back to Sidebar as requested
            },
            onCancel = {
                editingTheme = null
                isCreatingNew = false
                onGoBack() // Focus back to Sidebar as requested
            }
        )
    } else {
        // Show theme selection
        ThemeScreen(
            currentProfile = currentProfile,
            themeManager = themeManager,
            onBack = onGoBack,
            onCreateCustom = { isCreatingNew = true },
            onEditTheme = { editingTheme = it },
            isTopNav = isTopNav
        )
    }
}

@Composable
fun PersonalizationSettings(
    currentProfile: ProfileEntity?,
    viewModel: SettingsViewModel,
    onGoBack: () -> Unit
) {
    if (currentProfile == null) return

    val roundCorners = currentProfile.roundCorners
    val hubRoundCorners = currentProfile.hubRoundCorners
    val navPos = currentProfile.navPosition
    val audioSettings = rememberCinematicAudioPreferences(currentProfile.id)
    val context = LocalContext.current

    // Changing Menu Position swaps only the menu chrome (MainShell): this screen, and the
    // option's focus, stay where they are.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Top,
        horizontalAlignment = Alignment.Start
    ) {
        // HEADER
        Text(
            "Personalization",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            "Customize your viewing experience.",
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
            color = MaterialTheme.colorScheme.onBackground.copy(0.6f),
            modifier = Modifier.padding(top = 4.dp)
        )

        Spacer(Modifier.height(15.dp))

        // POSTER CORNERS
        SettingRow("Poster Corners") {
            VoidSegmentedControl(
                options = listOf("Round" to true, "Sharp" to false),
                selectedOption = roundCorners,
                onOptionSelected = { viewModel.updateRoundCorners(currentProfile.id, it) },
                onBack = onGoBack,
                blockUp = true
            )
        }
        Spacer(Modifier.height(15.dp))
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f)))
        Spacer(Modifier.height(15.dp))

        // HUB SHAPE
        SettingRow("Hub Shape") {
            VoidSegmentedControl(
                options = listOf("Round" to true, "Sharp" to false),
                selectedOption = hubRoundCorners,
                onOptionSelected = { viewModel.updateHubRoundCorners(currentProfile.id, it) },
                onBack = onGoBack,
                blockUp = false
            )
        }
        Spacer(Modifier.height(15.dp))
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f)))
        Spacer(Modifier.height(15.dp))

        // MENU POSITION
        SettingRow("Menu Position") {
            VoidSegmentedControl(
                options = listOf("Left" to "left", "Top" to "top"),
                selectedOption = navPos,
                onOptionSelected = { viewModel.updateNavPosition(currentProfile.id, it) },
                onBack = onGoBack,
                blockUp = false
            )
        }
        Spacer(Modifier.height(15.dp))
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f)))
        Spacer(Modifier.height(15.dp))

        // SPLASH SCREEN
        SettingRow("Splash Screen") {
            VoidSegmentedControl(
                options = listOf("On" to true, "Off" to false),
                selectedOption = currentProfile.splashEnabled,
                onOptionSelected = { viewModel.updateSplashEnabled(currentProfile.id, it) },
                onBack = onGoBack,
                blockUp = false
            )
        }

        Spacer(Modifier.height(15.dp))
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f)))
        Spacer(Modifier.height(15.dp))

        // PERSONAL ROWS: how many Home rows are built from the viewer's history.
        val personalRows by viewModel.personalRowSettings.collectAsState()
        val rowCounts = (0..com.hereliesaz.illumera.data.recommend.PersonalRowPrefs.MAX_ROWS)
            .map { it.toString() to it }
        SettingRow("\"More like\" rows") {
            VoidSegmentedControl(
                options = rowCounts,
                selectedOption = personalRows.moreLikeCount,
                onOptionSelected = { viewModel.setMoreLikeCount(it) },
                onBack = onGoBack,
                blockUp = false
            )
        }
        Spacer(Modifier.height(15.dp))
        SettingRow("\"Because you watched\" rows") {
            VoidSegmentedControl(
                options = rowCounts,
                selectedOption = personalRows.becauseCount,
                onOptionSelected = { viewModel.setBecauseCount(it) },
                onBack = onGoBack,
                blockUp = false
            )
        }
        Spacer(Modifier.height(15.dp))
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f)))
        Spacer(Modifier.height(15.dp))

        Text(
            "Cinematic previews",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
            color = MaterialTheme.colorScheme.onBackground.copy(0.7f),
            modifier = Modifier.padding(bottom = 8.dp)
        )
        SettingToggleRow(
            label = "Persistent preview layout",
            subtitle = "Show the focused title's art and trailer in a large preview above the rows",
            isChecked = audioSettings.persistentPreview,
            onCheckedChange = {
                setCinematicAudioPreference(context, currentProfile.id, "persistent_preview", it)
            },
            onBack = onGoBack
        )
        SettingToggleRow(
            label = "Autoplay previews",
            subtitle = "Automatically play trailers in the Hero and focused poster",
            isChecked = audioSettings.autoPlayPreviews,
            onCheckedChange = {
                setCinematicAudioPreference(context, currentProfile.id, "autoplay", it)
            },
            onBack = onGoBack
        )
        SettingToggleRow(
            label = "Preview sound",
            subtitle = "Play trailer audio when previews autoplay",
            isChecked = audioSettings.previewSound,
            onCheckedChange = {
                setCinematicAudioPreference(context, currentProfile.id, "preview_sound", it)
            },
            onBack = onGoBack
        )
        SettingToggleRow(
            label = "Navigation sounds",
            subtitle = "Play subtle system sounds when navigating with the remote",
            isChecked = audioSettings.navigationSounds,
            onCheckedChange = {
                setCinematicAudioPreference(context, currentProfile.id, "navigation_sounds", it)
            },
            onBack = onGoBack
        )
        Spacer(Modifier.height(15.dp))
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f)))
        Spacer(Modifier.height(15.dp))

        Text(
            "Navigation",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
            color = MaterialTheme.colorScheme.onBackground.copy(0.7f),
            modifier = Modifier.padding(bottom = 8.dp)
        )

        SettingToggleRow(
            label = "Movies",
            subtitle = "Show Movies in the main navigation",
            isChecked = currentProfile.menuMoviesEnabled,
            onCheckedChange = { viewModel.updateMenuMoviesEnabled(currentProfile.id, it) },
            onBack = onGoBack
        )
        SettingToggleRow(
            label = "Series",
            subtitle = "Show Series in the main navigation",
            isChecked = currentProfile.menuSeriesEnabled,
            onCheckedChange = { viewModel.updateMenuSeriesEnabled(currentProfile.id, it) },
            onBack = onGoBack
        )
        SettingToggleRow(
            label = "Watchlist",
            subtitle = "Show Watchlist in the main navigation",
            isChecked = currentProfile.menuWatchlistEnabled,
            onCheckedChange = { viewModel.updateMenuWatchlistEnabled(currentProfile.id, it) },
            onBack = onGoBack
        )

        if (CrashReporting.isAvailable()) {
            val context = LocalContext.current
            var crashReportsEnabled by remember { mutableStateOf(CrashReporting.isEnabled(context)) }

            Spacer(Modifier.height(15.dp))
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f)))
            Spacer(Modifier.height(15.dp))

            Text(
                "Diagnostics",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
                color = MaterialTheme.colorScheme.onBackground.copy(0.7f),
                modifier = Modifier.padding(bottom = 8.dp)
            )

            SettingToggleRow(
                label = "Send crash reports",
                subtitle = "Automatically report crashes and freezes to illumera's GitHub issues",
                isChecked = crashReportsEnabled,
                onCheckedChange = {
                    CrashReporting.setEnabled(context, it)
                    crashReportsEnabled = it
                },
                onBack = onGoBack
            )
        }
    }
}

/**
 * Playback settings section - tunneling, DV7 fallback, decoder priority, frame rate matching
 */
@Composable
fun PlaybackSettings(
    currentProfile: ProfileEntity?,
    viewModel: SettingsViewModel,
    onGoBack: () -> Unit
) {
    if (currentProfile == null) return

    var activeLanguageField by remember { mutableStateOf<LanguageField?>(null) }
    val sidebarFocusRequester = remember { FocusRequester() }
    val audioPrimaryFR = remember { FocusRequester() }
    val audioSecondaryFR = remember { FocusRequester() }
    val subtitlePrimaryFR = remember { FocusRequester() }
    val subtitleSecondaryFR = remember { FocusRequester() }
    var previousLanguageField by remember { mutableStateOf<LanguageField?>(null) }

    LaunchedEffect(activeLanguageField) {
        if (activeLanguageField != null) {
            previousLanguageField = activeLanguageField
            delay(200)
            runCatching { sidebarFocusRequester.requestFocus() }
        } else if (previousLanguageField != null) {
            delay(50)
            runCatching {
                when (previousLanguageField) {
                    LanguageField.AUDIO_PRIMARY -> audioPrimaryFR.requestFocus()
                    LanguageField.AUDIO_SECONDARY -> audioSecondaryFR.requestFocus()
                    LanguageField.SUBTITLE_PRIMARY -> subtitlePrimaryFR.requestFocus()
                    LanguageField.SUBTITLE_SECONDARY -> subtitleSecondaryFR.requestFocus()
                    null -> {}
                }
            }
            previousLanguageField = null
        }
    }

    var showSubtitleStyleSidebar by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Top,
            horizontalAlignment = Alignment.Start
        ) {
            // HEADER
            Text(
                "Playback",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                "Configure video decoding and display settings.",
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                color = MaterialTheme.colorScheme.onBackground.copy(0.6f),
                modifier = Modifier.padding(top = 4.dp)
            )

            Spacer(Modifier.height(15.dp))

            // TUNNELED PLAYBACK
            SettingToggleRow(
                label = "Tunneled Playback",
                subtitle = "Better 4K/HDR support, may not work on all devices",
                isChecked = currentProfile.tunnelingEnabled,
                onCheckedChange = { viewModel.updateTunnelingEnabled(currentProfile.id, it) },
                onBack = onGoBack,
                blockUp = true
            )

            // DISABLE 3D (Android can't report HDMI 3D capability, so this is the viewer's call)
            val stereoContext = LocalContext.current
            var disable3d by remember {
                mutableStateOf(!com.hereliesaz.illumera.ui.player.base.Stereo3d.displaySupports3d(stereoContext))
            }
            SettingToggleRow(
                label = "Disable 3D",
                subtitle = if (disable3d) {
                    "3D plays as 2D: Blu-ray 3D automatically, side-by-side/top-bottom on request. Turn off only if your TV shows 3D"
                } else {
                    "3D video is passed to the TV as-is"
                },
                isChecked = disable3d,
                onCheckedChange = {
                    disable3d = it
                    com.hereliesaz.illumera.ui.player.base.Stereo3d.setDisplaySupports3d(stereoContext, !it)
                },
                onBack = onGoBack
            )

            // FLOATING PLAYER (the app's own PiP; TV boxes have no system one)
            var floating by remember {
                mutableStateOf(com.hereliesaz.illumera.ui.player.FloatingPlayer.isEnabled(stereoContext))
            }
            val overlayAllowed = com.hereliesaz.illumera.ui.player.FloatingPlayer.hasPermission(stereoContext)
            SettingToggleRow(
                label = "Floating player",
                subtitle = when {
                    floating && !overlayAllowed -> "Needs \"Display over other apps\" for Illumera — turn this off and on to allow it"
                    floating -> "Pressing Home keeps the video playing in a corner over other apps; open Illumera to return"
                    else -> "Keep watching in a small window after pressing Home"
                },
                isChecked = floating,
                onCheckedChange = {
                    floating = it
                    com.hereliesaz.illumera.ui.player.FloatingPlayer.setEnabled(stereoContext, it)
                    if (it && !com.hereliesaz.illumera.ui.player.FloatingPlayer.hasPermission(stereoContext)) {
                        com.hereliesaz.illumera.ui.player.FloatingPlayer.requestPermission(stereoContext)
                    }
                },
                onBack = onGoBack
            )

            // DV7 → HEVC FALLBACK
            SettingToggleRow(
                label = "Dolby Vision Profile 7 Fallback",
                subtitle = "Play DV7 content as HDR on compatible displays",
                isChecked = currentProfile.mapDV7ToHevc,
                onCheckedChange = { viewModel.updateMapDV7ToHevc(currentProfile.id, it) },
                onBack = onGoBack
            )

            // FRAME RATE MATCHING
            SettingToggleRow(
                label = "Frame Rate Matching",
                subtitle = "Match display refresh rate to video frame rate",
                isChecked = currentProfile.frameRateMatching,
                onCheckedChange = { viewModel.updateFrameRateMatching(currentProfile.id, it) },
                onBack = onGoBack
            )

            // DECODER PRIORITY
            SettingOptionRow(
                label = "Decoder Priority",
                options = listOf("Device" to 0, "Prefer Device" to 1, "Prefer App" to 2),
                selectedOption = currentProfile.decoderPriority,
                onOptionSelected = { viewModel.updateDecoderPriority(currentProfile.id, it) },
                onBack = onGoBack
            )

            // PLAYER PREFERENCE
            SettingOptionRow(
                label = "Player",
                options = listOf("Internal" to "internal", "External" to "external", "Ask" to "ask"),
                selectedOption = currentProfile.playerPreference,
                onOptionSelected = { viewModel.updatePlayerPreference(currentProfile.id, it) },
                onBack = onGoBack
            )

            // REMEMBER SOURCE SELECTION
            SettingToggleRow(
                label = "Remember Source Selection",
                subtitle = "Save your source choice and reuse it on resume",
                isChecked = currentProfile.rememberSourceSelection,
                onCheckedChange = { viewModel.updateRememberSourceSelection(currentProfile.id, it) },
                onBack = onGoBack
            )

            // AUTO-SELECT SOURCE
            SettingToggleRow(
                label = "Auto-select Source",
                subtitle = "Automatically pick the first available source for new content",
                isChecked = currentProfile.autoSelectSource,
                onCheckedChange = { viewModel.updateAutoSelectSource(currentProfile.id, it) },
                onBack = onGoBack
            )

            val downloaderOn by viewModel.downloaderModeEnabled.collectAsState()
            SettingToggleRow(
                label = "Downloader Mode",
                subtitle = "Start downloads from the sources list; the first ready one plays while the list is open",
                isChecked = downloaderOn,
                onCheckedChange = { viewModel.setDownloaderModeEnabled(it) },
                onBack = onGoBack
            )

            val keepDownloads by viewModel.keepDownloads.collectAsState()
            SettingToggleRow(
                label = "Keep Downloads After Watching",
                subtitle = "For downloads to this device. Off deletes one once you have watched it",
                isChecked = keepDownloads,
                onCheckedChange = { viewModel.setKeepDownloads(it) },
                onBack = onGoBack
            )

            val pauseOthers by viewModel.pauseOtherDownloads.collectAsState()
            SettingToggleRow(
                label = "Pause Other Downloads While Playing",
                subtitle = "When one download starts playing, pause the rest",
                isChecked = pauseOthers,
                onCheckedChange = { viewModel.setPauseOtherDownloads(it) },
                onBack = onGoBack
            )

            // INFO PANEL (the player's Info button, as a default)
            val playerInfoOn by viewModel.playerInfoEnabled.collectAsState()
            SettingToggleRow(
                label = "Player Info Panel",
                subtitle = "Show the title, release date and summary over the video while the controls are up (also the player's Info button)",
                isChecked = playerInfoOn,
                onCheckedChange = { viewModel.setPlayerInfoEnabled(it) },
                onBack = onGoBack
            )

            // SKIP INTRO
            SettingToggleRow(
                label = "Skip Intro",
                subtitle = "Show a skip button during intro segments if available in IntroDB",
                isChecked = currentProfile.skipIntro,
                onCheckedChange = { viewModel.updateSkipIntro(currentProfile.id, it) },
                onBack = onGoBack
            )

            // AUTOPLAY NEXT EPISODE
            SettingToggleRow(
                label = "Autoplay Next Episode",
                subtitle = "Automatically play the next episode when one finishes",
                isChecked = currentProfile.autoplayNextEpisode,
                onCheckedChange = { viewModel.updateAutoplayNextEpisode(currentProfile.id, it) },
                onBack = onGoBack
            )

            // AUTOPLAY THRESHOLD (only visible when autoplay is enabled)
            if (currentProfile.autoplayNextEpisode) {
                Spacer(Modifier.height(4.dp))

                SettingOptionRow(
                    label = "Threshold",
                    options = listOf("Only IntroDB" to "introdb", "Percentage" to "percentage", "Time" to "time"),
                    selectedOption = currentProfile.autoplayThresholdMode,
                    onOptionSelected = { viewModel.updateAutoplayThresholdMode(currentProfile.id, it) },
                    onBack = onGoBack
                )

                if (currentProfile.autoplayThresholdMode == "percentage") {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Trigger at ${currentProfile.autoplayThresholdPercent}%",
                        color = MaterialTheme.colorScheme.onBackground.copy(0.6f),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
                    )
                    VoidSlider(
                        value = currentProfile.autoplayThresholdPercent.toFloat(),
                        onValueChange = { viewModel.updateAutoplayThresholdPercent(currentProfile.id, it.toInt()) },
                        valueRange = 50f..99f,
                        steps = 48
                    )
                } else if (currentProfile.autoplayThresholdMode == "time") {
                    Spacer(Modifier.height(4.dp))
                    val secs = currentProfile.autoplayThresholdSeconds
                    val display = if (secs >= 60) "${secs / 60}m ${secs % 60}s remaining" else "${secs}s remaining"
                    Text(
                        text = "Trigger with $display",
                        color = MaterialTheme.colorScheme.onBackground.copy(0.6f),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
                    )
                    VoidSlider(
                        value = secs.toFloat(),
                        onValueChange = { viewModel.updateAutoplayThresholdSeconds(currentProfile.id, it.toInt()) },
                        valueRange = 10f..300f,
                        steps = 28
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f)))
            Spacer(Modifier.height(12.dp))

            // TORRENTS: stream only over a VPN. App-wide; stays on until turned off.
            val vpnRequired by viewModel.torrentVpnRequired.collectAsState()
            Text(
                "Torrents",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
                color = MaterialTheme.colorScheme.onBackground.copy(0.7f),
                modifier = Modifier.padding(bottom = 8.dp)
            )
            SettingToggleRow(
                label = "Require VPN for torrents",
                subtitle = "Only stream torrents while a VPN is active, and stop if it drops. Without a VPN, direct links go through your debrid service when it can take them",
                isChecked = vpnRequired,
                onCheckedChange = { viewModel.setTorrentVpnRequired(it) },
                onBack = onGoBack
            )
            val preferDebrid by viewModel.torrentPreferDebrid.collectAsState()
            SettingToggleRow(
                label = "Prefer debrid while on a VPN",
                subtitle = "With a VPN and a linked debrid service, try debrid first for a few seconds, then switch to the torrent. Without a VPN, a linked debrid service is always used",
                isChecked = preferDebrid,
                onCheckedChange = { viewModel.setTorrentPreferDebrid(it) },
                onBack = onGoBack
            )
            val vpnTest by viewModel.vpnTestResult.collectAsState()
            SettingLanguageRow(
                label = "Test VPN",
                currentDisplayName = vpnTest ?: "Run",
                isSet = vpnTest?.startsWith("VPN active") == true,
                onClick = { viewModel.testVpn() },
                onBack = onGoBack
            )

            Spacer(Modifier.height(12.dp))
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f)))
            Spacer(Modifier.height(12.dp))

            Text(
                "Watched Completion",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
                color = MaterialTheme.colorScheme.onBackground.copy(0.7f),
                modifier = Modifier.padding(bottom = 4.dp)
            )
            Text(
                text = "Mark an item watched at ${currentProfile.watchedThreshold}% played.",
                color = MaterialTheme.colorScheme.onBackground.copy(0.6f),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
            )
            VoidSlider(
                value = currentProfile.watchedThreshold.toFloat(),
                onValueChange = {
                    viewModel.updateWatchedThreshold(currentProfile.id, it.toInt())
                },
                valueRange = 50f..99f,
                steps = 48
            )

            TorrentTuningSettings(onGoBack = onGoBack)

            // LANGUAGE PREFERENCES SECTION
            Spacer(Modifier.height(12.dp))
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f)))
            Spacer(Modifier.height(12.dp))

            Text(
                "Language Preferences",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
                color = MaterialTheme.colorScheme.onBackground.copy(0.7f),
                modifier = Modifier.padding(bottom = 8.dp)
            )

            SettingLanguageRow(
                label = "Audio Language",
                currentDisplayName = languageDisplayName(currentProfile.preferredAudioLanguage),
                isSet = currentProfile.preferredAudioLanguage.isNotEmpty(),
                onClick = { activeLanguageField = LanguageField.AUDIO_PRIMARY },
                onBack = onGoBack,
                focusRequester = audioPrimaryFR
            )

            SettingLanguageRow(
                label = "Audio Language (Secondary)",
                currentDisplayName = languageDisplayName(currentProfile.preferredAudioLanguageSecondary),
                isSet = currentProfile.preferredAudioLanguageSecondary.isNotEmpty(),
                onClick = { activeLanguageField = LanguageField.AUDIO_SECONDARY },
                onBack = onGoBack,
                focusRequester = audioSecondaryFR
            )

            SettingLanguageRow(
                label = "Subtitle Language",
                currentDisplayName = languageDisplayName(currentProfile.preferredSubtitleLanguage),
                isSet = currentProfile.preferredSubtitleLanguage.isNotEmpty(),
                onClick = { activeLanguageField = LanguageField.SUBTITLE_PRIMARY },
                onBack = onGoBack,
                focusRequester = subtitlePrimaryFR
            )

            SettingLanguageRow(
                label = "Subtitle Language (Secondary)",
                currentDisplayName = languageDisplayName(currentProfile.preferredSubtitleLanguageSecondary),
                isSet = currentProfile.preferredSubtitleLanguageSecondary.isNotEmpty(),
                onClick = { activeLanguageField = LanguageField.SUBTITLE_SECONDARY },
                onBack = onGoBack,
                focusRequester = subtitleSecondaryFR
            )

            // SUBTITLE STYLE SECTION
            Spacer(Modifier.height(12.dp))
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f)))
            Spacer(Modifier.height(12.dp))

            Text(
                "Subtitle Style",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
                color = MaterialTheme.colorScheme.onBackground.copy(0.7f),
                modifier = Modifier.padding(bottom = 8.dp)
            )

            val subtitleStyleFR = remember { FocusRequester() }

            SettingLanguageRow(
                label = "Subtitle Appearance",
                currentDisplayName = "Manage",
                isSet = currentProfile.subtitleSize != 100 ||
                        currentProfile.subtitleOffset != 0 ||
                        // Masked: rows from MIGRATION_31_32 store white as signed -1.
                        (currentProfile.subtitleTextColor and 0xFFFFFFFFL) != 0xFFFFFFFFL ||
                        (currentProfile.subtitleBackgroundColor and 0xFFFFFFFFL) != 0x00000000L,
                onClick = { showSubtitleStyleSidebar = true },
                onBack = onGoBack,
                focusRequester = subtitleStyleFR
            )

            Spacer(Modifier.height(8.dp))

            SettingToggleRow(
                label = "Styled ASS/SSA Subtitles",
                subtitle = "Render ASS/SSA subtitles with full styling via libass (experimental)",
                isChecked = currentProfile.assRendererEnabled,
                onCheckedChange = { viewModel.updateAssRendererEnabled(currentProfile.id, it) },
                onBack = onGoBack
            )
        }

        // Subtitle style sidebar
        if (showSubtitleStyleSidebar) {
            val subtitleStyleSidebarFR = remember { FocusRequester() }

            LaunchedEffect(Unit) {
                delay(200)
                runCatching { subtitleStyleSidebarFR.requestFocus() }
            }

            Dialog(
                onDismissRequest = { showSubtitleStyleSidebar = false },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                GlassSidebarScaffold(
                    visible = true,
                    onDismiss = { showSubtitleStyleSidebar = false },
                    panelWidth = 380.dp
                ) {
                    SubtitleStyleSidebarContent(
                        profile = currentProfile,
                        viewModel = viewModel,
                        focusRequester = subtitleStyleSidebarFR,
                        onDismiss = { showSubtitleStyleSidebar = false }
                    )
                }
            }
        }

        // Language picker sidebar
        val sidebarOptions = when (activeLanguageField) {
            LanguageField.AUDIO_PRIMARY, LanguageField.AUDIO_SECONDARY -> AUDIO_LANGUAGE_OPTIONS
            LanguageField.SUBTITLE_PRIMARY, LanguageField.SUBTITLE_SECONDARY -> SUBTITLE_LANGUAGE_OPTIONS
            null -> emptyList()
        }
        val sidebarSelectedValue = when (activeLanguageField) {
            LanguageField.AUDIO_PRIMARY -> currentProfile.preferredAudioLanguage
            LanguageField.AUDIO_SECONDARY -> currentProfile.preferredAudioLanguageSecondary
            LanguageField.SUBTITLE_PRIMARY -> currentProfile.preferredSubtitleLanguage
            LanguageField.SUBTITLE_SECONDARY -> currentProfile.preferredSubtitleLanguageSecondary
            null -> ""
        }
        val sidebarTitle = when (activeLanguageField) {
            LanguageField.AUDIO_PRIMARY -> "Audio Language"
            LanguageField.AUDIO_SECONDARY -> "Audio Language (Secondary)"
            LanguageField.SUBTITLE_PRIMARY -> "Subtitle Language"
            LanguageField.SUBTITLE_SECONDARY -> "Subtitle Language (Secondary)"
            null -> ""
        }

        if (activeLanguageField != null) {
            Dialog(
                onDismissRequest = { activeLanguageField = null },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                GlassSidebarScaffold(
                    visible = true,
                    onDismiss = { activeLanguageField = null },
                    panelWidth = 260.dp
                ) {
                    LanguagePickerContent(
                        title = sidebarTitle,
                        options = sidebarOptions,
                        selectedValue = sidebarSelectedValue,
                        focusRequester = sidebarFocusRequester,
                        onSelect = { value ->
                            when (activeLanguageField) {
                                LanguageField.AUDIO_PRIMARY -> viewModel.updatePreferredAudioLanguage(currentProfile.id, value)
                                LanguageField.AUDIO_SECONDARY -> viewModel.updatePreferredAudioLanguageSecondary(currentProfile.id, value)
                                LanguageField.SUBTITLE_PRIMARY -> viewModel.updatePreferredSubtitleLanguage(currentProfile.id, value)
                                LanguageField.SUBTITLE_SECONDARY -> viewModel.updatePreferredSubtitleLanguageSecondary(currentProfile.id, value)
                                null -> {}
                            }
                            activeLanguageField = null
                        },
                        onDismiss = { activeLanguageField = null }
                    )
                }
            }
        }
    }
}

// --- COMPACT VOID COMPONENTS ---

@Composable
fun SettingToggleRow(
    label: String,
    subtitle: String? = null,
    isChecked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onBack: (() -> Unit)? = null,
    blockUp: Boolean = false,
    onFocus: () -> Unit = {}
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val accentColor = MaterialTheme.colorScheme.primary

    LaunchedEffect(isFocused) {
        if (isFocused) onFocus()
    }

    val scale by animateFloatAsState(if (isFocused) 1.02f else 1f)
    val borderColor by animateColorAsState(
        when {
            isFocused -> MaterialTheme.colorScheme.onBackground
            isChecked -> accentColor.copy(0.5f)
            else -> Color.Transparent
        }
    )

    val backModifier = if (onBack != null) {
        Modifier.onPreviewKeyEvent {
            if (it.key == Key.DirectionLeft && it.type == KeyEventType.KeyDown) {
                onBack(); true
            } else false
        }
    } else Modifier

    val upBlockModifier = if (blockUp) {
        Modifier.onPreviewKeyEvent {
            it.key == Key.DirectionUp && it.type == KeyEventType.KeyDown
        }
    } else Modifier

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .then(backModifier)
            .then(upBlockModifier)
            .scale(scale)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.onBackground.copy(0.05f))
            .border(if (isFocused || isChecked) 1.dp else 0.dp, borderColor, RoundedCornerShape(8.dp))
            .clickable(interactionSource = interactionSource, indication = null) {
                onCheckedChange(!isChecked)
            }
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                color = when {
                    isChecked -> accentColor
                    isFocused -> MaterialTheme.colorScheme.onBackground
                    else -> MaterialTheme.colorScheme.onBackground.copy(0.8f)
                },
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp
                )
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    color = MaterialTheme.colorScheme.onBackground.copy(0.4f),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp)
                )
            }
        }
        Checkbox(
            checked = isChecked,
            onCheckedChange = null,
            colors = CheckboxDefaults.colors(
                checkedColor = accentColor,
                uncheckedColor = if (isFocused) MaterialTheme.colorScheme.onBackground.copy(0.7f) else MaterialTheme.colorScheme.onBackground.copy(0.3f),
                checkmarkColor = MaterialTheme.colorScheme.onBackground
            )
        )
    }
    Spacer(Modifier.height(6.dp))
}

@Composable
fun SettingToggleChip(
    label: String,
    isChecked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onBack: (() -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val accentColor = MaterialTheme.colorScheme.primary

    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f)
    val borderColor by animateColorAsState(
        when {
            isFocused -> MaterialTheme.colorScheme.onBackground
            isChecked -> accentColor.copy(0.5f)
            else -> MaterialTheme.colorScheme.onBackground.copy(0.15f)
        }
    )

    val backModifier = if (onBack != null) {
        Modifier.onPreviewKeyEvent {
            if (it.key == Key.DirectionLeft && it.type == KeyEventType.KeyDown) {
                onBack(); true
            } else false
        }
    } else Modifier

    Row(
        modifier = Modifier
            .then(backModifier)
            .scale(scale)
            .clip(RoundedCornerShape(8.dp))
            .background(if (isChecked) accentColor.copy(0.15f) else MaterialTheme.colorScheme.onBackground.copy(0.05f))
            .border(1.dp, borderColor, RoundedCornerShape(8.dp))
            .clickable(interactionSource = interactionSource, indication = null) {
                onCheckedChange(!isChecked)
            }
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = if (isChecked) Icons.Default.Check else Icons.Default.Close,
            contentDescription = null,
            tint = when {
                isChecked -> accentColor
                isFocused -> MaterialTheme.colorScheme.onBackground.copy(0.7f)
                else -> MaterialTheme.colorScheme.onBackground.copy(0.3f)
            },
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            color = when {
                isChecked -> accentColor
                isFocused -> MaterialTheme.colorScheme.onBackground
                else -> MaterialTheme.colorScheme.onBackground.copy(0.8f)
            },
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp
            ),
            maxLines = 1
        )
    }
}

@Composable
fun <T> SettingOptionRow(
    label: String,
    options: List<Pair<String, T>>,
    selectedOption: T,
    onOptionSelected: (T) -> Unit,
    onBack: (() -> Unit)? = null,
    blockUp: Boolean = false,
    onFocus: () -> Unit = {}
) {
    val accentColor = MaterialTheme.colorScheme.primary

    val backModifier = if (onBack != null) {
        Modifier.onPreviewKeyEvent {
            if (it.key == Key.DirectionLeft && it.type == KeyEventType.KeyDown) {
                onBack(); true
            } else false
        }
    } else Modifier

    val upBlockModifier = if (blockUp) {
        Modifier.onPreviewKeyEvent {
            it.key == Key.DirectionUp && it.type == KeyEventType.KeyDown
        }
    } else Modifier

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.onBackground.copy(0.05f))
            .padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = MaterialTheme.colorScheme.onBackground.copy(0.8f),
            style = MaterialTheme.typography.bodyLarge.copy(
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp
            ),
            modifier = Modifier.weight(1f)
        )

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEachIndexed { index, (optionLabel, value) ->
                val isSelected = selectedOption == value
                val interactionSource = remember { MutableInteractionSource() }
                val isFocused by interactionSource.collectIsFocusedAsState()

                LaunchedEffect(isFocused) {
                    if (isFocused) onFocus()
                }

                val scale by animateFloatAsState(if (isFocused) 1.06f else 1f)
                val chipBorder by animateColorAsState(
                    when {
                        isFocused -> MaterialTheme.colorScheme.onBackground
                        isSelected -> accentColor
                        else -> MaterialTheme.colorScheme.onBackground.copy(0.15f)
                    }
                )
                val chipTextColor = when {
                    isSelected -> accentColor
                    isFocused -> MaterialTheme.colorScheme.onBackground
                    else -> MaterialTheme.colorScheme.onBackground.copy(0.6f)
                }

                Box(
                    modifier = Modifier
                        .height(32.dp)
                        .then(if (index == 0) backModifier else Modifier)
                        .then(if (index == 0) upBlockModifier else Modifier)
                        .scale(scale)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isSelected) accentColor.copy(0.1f) else Color.Transparent)
                        .border(
                            if (isFocused || isSelected) 1.5.dp else 1.dp,
                            chipBorder,
                            RoundedCornerShape(6.dp)
                        )
                        .clickable(interactionSource = interactionSource, indication = null) {
                            onOptionSelected(value)
                        }
                        .focusable(interactionSource = interactionSource)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = optionLabel,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = 13.sp
                        ),
                        color = chipTextColor
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(6.dp))
}

@Composable
fun SettingRow(label: String, content: @Composable () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.SemiBold, 
                fontSize = 18.sp
            ),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(bottom = 12.dp)
        )
        content()
    }
}

@Composable
fun <T> VoidSegmentedControl(
    options: List<Pair<String, T>>,
    selectedOption: T,
    onOptionSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    blockUp: Boolean = false,
    onFocus: () -> Unit = {},
    /** Attached to the currently selected option, for restoring focus onto it. */
    selectedFocusRequester: FocusRequester? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .then(modifier),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        options.forEachIndexed { index, (label, value) ->
            val isSelected = selectedOption == value
            
            // Logic: Only the first item handles "Back" on Left Arrow.
            val backModifier = if (index == 0 && onBack != null) {
                Modifier.onPreviewKeyEvent {
                    if (it.key == Key.DirectionLeft && it.type == KeyEventType.KeyDown) {
                        onBack()
                        true
                    } else false
                }
            } else Modifier
            
            // Block Up navigation only if blockUp is true
            val upBlockModifier = if (blockUp) {
                Modifier.onPreviewKeyEvent {
                    if (it.key == Key.DirectionUp && it.type == KeyEventType.KeyDown) {
                        true // Consume the event to block focus escape
                    } else false
                }
            } else Modifier

            // SegmentItem is now a RowScope extension, weight applied inside
            SegmentItem(
                label = label,
                isSelected = isSelected,
                onClick = { onOptionSelected(value) },
                onFocus = onFocus,
                keyModifier = backModifier.then(upBlockModifier).then(
                    if (isSelected && selectedFocusRequester != null) {
                        Modifier.focusRequester(selectedFocusRequester)
                    } else Modifier
                )
            )
        }
    }
}

@Composable
fun RowScope.SegmentItem(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    onFocus: () -> Unit,
    keyModifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    LaunchedEffect(isFocused) {
        if (isFocused) onFocus()
    }
    
    val scale by animateFloatAsState(if (isFocused) 1.04f else 1f)

    val bgColor = MaterialTheme.colorScheme.onBackground.copy(if (isSelected) 0.22f else 0.05f)
    val textColor = when {
        isSelected -> MaterialTheme.colorScheme.onBackground
        isFocused -> MaterialTheme.colorScheme.onBackground
        else -> MaterialTheme.colorScheme.onBackground.copy(0.7f)
    }
    
    val borderColor by animateColorAsState(
        when {
            isFocused -> MaterialTheme.colorScheme.onBackground
            else -> Color.Transparent
        }
    )
    val borderWidth = if (isFocused) 2.dp else 0.dp

    Box(
        modifier = Modifier
            .weight(1f)
            .widthIn(min = 100.dp)
            .fillMaxHeight()
            .then(keyModifier)
            .scale(scale)
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .border(borderWidth, borderColor, RoundedCornerShape(6.dp))
            .clickable(interactionSource = interactionSource, indication = null) { onClick() }
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = textColor
        )
    }
}

@Composable
fun ColorItemFixed(
    color: Color,
    isSelected: Boolean,
    modifier: Modifier = Modifier, // ADDED: Now accepts modifier for key events
    onClick: () -> Unit,
    onFocus: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    LaunchedEffect(isFocused) {
        if (isFocused) onFocus()
    }

    val scale by animateFloatAsState(if (isFocused) 1.2f else 1.0f)
    val borderWidth by animateDpAsState(if (isFocused || isSelected) 2.dp else 0.dp)
    val borderColor by animateColorAsState(
        when {
            isFocused -> MaterialTheme.colorScheme.onBackground
            isSelected -> MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
            else -> Color.Transparent
        }
    )

    Box(
        modifier = modifier // Applied here
            .size(40.dp)
            .scale(scale)
            .clip(CircleShape)
            .background(color)
            .border(borderWidth, borderColor, CircleShape)
            .clickable(interactionSource = interactionSource, indication = null) { onClick() }
            .focusable(interactionSource = interactionSource)
    )
}




// --- LANGUAGE PREFERENCES ---

private enum class LanguageField {
    AUDIO_PRIMARY, AUDIO_SECONDARY, SUBTITLE_PRIMARY, SUBTITLE_SECONDARY
}

private val AUDIO_LANGUAGE_OPTIONS: List<Pair<String, String>> = listOf(
    "Default" to "",
    "English" to "en",
    "Spanish" to "es",
    "Spanish (Latin America)" to "es-419",
    "French" to "fr",
    "German" to "de",
    "Italian" to "it",
    "Portuguese" to "pt",
    "Portuguese (Brazil)" to "pt-BR",
    "Russian" to "ru",
    "Japanese" to "ja",
    "Korean" to "ko",
    "Chinese" to "zh",
    "Arabic" to "ar",
    "Hindi" to "hi",
    "Turkish" to "tr",
    "Polish" to "pl",
    "Dutch" to "nl",
    "Swedish" to "sv",
    "Norwegian" to "no",
    "Danish" to "da",
    "Finnish" to "fi",
    "Czech" to "cs",
    "Hungarian" to "hu",
    "Romanian" to "ro",
    "Thai" to "th",
    "Vietnamese" to "vi",
    "Indonesian" to "id",
    "Ukrainian" to "uk",
    "Greek" to "el",
    "Hebrew" to "he",
    "Malay" to "ms",
    "Croatian" to "hr",
    "Bulgarian" to "bg",
    "Slovak" to "sk",
    "Serbian" to "sr",
    "Filipino" to "tl",
    "Persian" to "fa",
    "Bengali" to "bn",
    "Tamil" to "ta",
    "Telugu" to "te"
)

// --- SUBTITLE STYLE COLORS ---

@Composable
private fun SubtitleStyleSidebarContent(
    profile: ProfileEntity,
    viewModel: SettingsViewModel,
    focusRequester: FocusRequester,
    onDismiss: () -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "Subtitle Style",
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
        )

        // Preview area — dark cinematic gradient with sample subtitle text
        // Uses proportional sizing to match real player behavior:
        // Real player: 24sp base font on ~1080dp screen, offset = bottomPaddingFraction (0.08 + percent/100)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF1a1a2e),
                            Color(0xFF16213e),
                            Color(0xFF0f3460),
                            Color(0xFF1a1a2e)
                        )
                    )
                ),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.03f),
                                Color.Transparent
                            )
                        )
                    )
            )

            val previewTextColor = Color(profile.subtitleTextColor.toInt())
            val previewBgColor = Color(profile.subtitleBackgroundColor.toInt())

            // Readable base size that still responds to the size slider
            val previewHeight = maxHeight
            val baseFontSp = 13f
            val scaledFontSize = baseFontSp * (profile.subtitleSize / 100f)

            // Offset: matches real player's bottomPaddingFraction (0.08 base + percent/100)
            val bottomPaddingFraction = (0.08f + profile.subtitleOffset / 100f).coerceIn(0f, 0.5f)
            val bottomOffset = previewHeight * bottomPaddingFraction

            Text(
                text = "Your subtitles will\nlook like this",
                color = previewTextColor,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = scaledFontSize.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = (scaledFontSize * 1.3f).sp,
                    shadow = if (previewBgColor == Color.Transparent) {
                        androidx.compose.ui.graphics.Shadow(
                            color = Color.Black,
                            blurRadius = 4f
                        )
                    } else null
                ),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier
                    .padding(bottom = bottomOffset)
                    .background(previewBgColor, RoundedCornerShape(4.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }

        // Size
        Text(
            text = "Size: ${profile.subtitleSize}%",
            color = MaterialTheme.colorScheme.onBackground.copy(0.7f),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp)
        )
        CompactVoidSlider(
            value = profile.subtitleSize.toFloat(),
            onValueChange = { viewModel.updateSubtitleSize(profile.id, it.toInt()) },
            valueRange = 50f..200f,
            steps = 14,
            focusRequester = focusRequester
        )

        // Offset
        Text(
            text = "Offset: ${profile.subtitleOffset}%",
            color = MaterialTheme.colorScheme.onBackground.copy(0.7f),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp)
        )
        CompactVoidSlider(
            value = profile.subtitleOffset.toFloat(),
            onValueChange = { viewModel.updateSubtitleOffset(profile.id, it.toInt()) },
            valueRange = -20f..20f,
            steps = 39
        )

        // Text Color
        Text(
            text = "Text Color",
            color = MaterialTheme.colorScheme.onBackground.copy(0.7f),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp)
        )
        SubtitleColorChipRow(
            colors = SUBTITLE_TEXT_COLORS,
            selectedColor = profile.subtitleTextColor,
            onSelect = { viewModel.updateSubtitleTextColor(profile.id, it) }
        )

        // Background Color
        Text(
            text = "Background",
            color = MaterialTheme.colorScheme.onBackground.copy(0.7f),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp)
        )
        SubtitleColorChipRow(
            colors = SUBTITLE_BACKGROUND_COLORS,
            selectedColor = profile.subtitleBackgroundColor,
            onSelect = { viewModel.updateSubtitleBackgroundColor(profile.id, it) }
        )
    }
}

private val SUBTITLE_TEXT_COLORS: List<Pair<String, Long>> = listOf(
    "White" to 0xFFFFFFFFL,
    "Gray" to 0xFFBDBDBDL,
    "Yellow" to 0xFFFFEB3BL,
    "Cyan" to 0xFF00BCD4L,
    "Red" to 0xFFF44336L,
    "Orange" to 0xFFFF9800L,
    "Green" to 0xFF8BC34AL
)

private val SUBTITLE_BACKGROUND_COLORS: List<Pair<String, Long>> = listOf(
    "None" to 0x00000000L,
    "Black" to 0xFF000000L,
    "Semi" to 0x80000000L,
    "Dark" to 0xFF212121L
)

@Composable
private fun SubtitleColorChipRow(
    colors: List<Pair<String, Long>>,
    selectedColor: Long,
    onSelect: (Long) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        colors.forEach { (label, colorValue) ->
            SubtitleColorChip(
                label = label,
                color = Color(colorValue.toInt()),
                // Compare as unsigned 32-bit ARGB; migrated rows hold sign-extended values.
                isSelected = (selectedColor and 0xFFFFFFFFL) == (colorValue and 0xFFFFFFFFL),
                onClick = { onSelect(colorValue) },
                isTransparent = colorValue == 0x00000000L
            )
        }
    }
}

@Composable
private fun SubtitleColorChip(
    label: String,
    color: Color,
    isSelected: Boolean,
    onClick: () -> Unit,
    isTransparent: Boolean = false
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.1f else 1f, label = "chipScale")
    val accentColor = MaterialTheme.colorScheme.primary

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .scale(scale)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .focusable(interactionSource = interactionSource)
            .padding(2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .then(
                    if (isTransparent) {
                        Modifier
                            .background(MaterialTheme.colorScheme.onBackground.copy(0.05f))
                            .border(1.dp, MaterialTheme.colorScheme.onBackground.copy(0.3f), CircleShape)
                    } else {
                        Modifier.background(color)
                    }
                )
                .then(
                    if (isSelected) Modifier.border(2.dp, accentColor, CircleShape)
                    else if (isFocused) Modifier.border(2.dp, MaterialTheme.colorScheme.onBackground, CircleShape)
                    else Modifier
                )
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = if (isFocused || isSelected) MaterialTheme.colorScheme.onBackground else Color.Gray,
            maxLines = 1
        )
    }
}

@Composable
private fun CompactVoidSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    focusRequester: FocusRequester? = null
) {
    val accentColor = MaterialTheme.colorScheme.primary
    val stepSize = (valueRange.endInclusive - valueRange.start) / (steps + 1)
    val progress = (value - valueRange.start) / (valueRange.endInclusive - valueRange.start)

    Row(
        modifier = Modifier.fillMaxWidth().height(36.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        CompactSliderButton(
            text = "−",
            enabled = value > valueRange.start,
            onClick = { onValueChange((value - stepSize).coerceIn(valueRange)) },
            focusRequester = focusRequester
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.onBackground.copy(0.2f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(progress)
                    .clip(RoundedCornerShape(3.dp))
                    .background(accentColor)
            )
        }

        CompactSliderButton(
            text = "+",
            enabled = value < valueRange.endInclusive,
            onClick = { onValueChange((value + stepSize).coerceIn(valueRange)) }
        )
    }
}

@Composable
private fun CompactSliderButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val accentColor = MaterialTheme.colorScheme.primary
    val scale by animateFloatAsState(if (isFocused) 1.1f else 1f, label = "compactBtnScale")

    Box(
        modifier = Modifier
            .size(32.dp)
            .scale(scale)
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.onBackground.copy(0.1f))
            .border(
                if (isFocused) 2.dp else 1.dp,
                when {
                    isFocused && enabled -> accentColor
                    isFocused -> MaterialTheme.colorScheme.onBackground.copy(0.3f)
                    else -> MaterialTheme.colorScheme.onBackground.copy(0.2f)
                },
                RoundedCornerShape(6.dp)
            )
            .clickable(interactionSource = interactionSource, indication = null) { if (enabled) onClick() }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusable(interactionSource = interactionSource),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (enabled) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onBackground.copy(0.3f),
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

private val SUBTITLE_LANGUAGE_OPTIONS: List<Pair<String, String>> = listOf(
    "Default" to "",
    "Off" to "#off"
) + AUDIO_LANGUAGE_OPTIONS.drop(1)

private fun languageDisplayName(code: String): String {
    if (code.isEmpty()) return "Default"
    if (code == "#off") return "Off"
    return AUDIO_LANGUAGE_OPTIONS.firstOrNull { it.second == code }?.first ?: code.uppercase()
}

@Composable
private fun SettingLanguageRow(
    label: String,
    currentDisplayName: String,
    isSet: Boolean,
    onClick: () -> Unit,
    onBack: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    onFocus: () -> Unit = {}
) {
    val accentColor = MaterialTheme.colorScheme.primary
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    LaunchedEffect(isFocused) {
        if (isFocused) onFocus()
    }

    val scale by animateFloatAsState(if (isFocused) 1.02f else 1f)

    val backModifier = if (onBack != null) {
        Modifier.onPreviewKeyEvent {
            if (it.key == Key.DirectionLeft && it.type == KeyEventType.KeyDown) {
                onBack(); true
            } else false
        }
    } else Modifier

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .then(backModifier)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .scale(scale)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.onBackground.copy(0.05f))
            .border(
                if (isFocused) 1.dp else 0.dp,
                if (isFocused) MaterialTheme.colorScheme.onBackground else Color.Transparent,
                RoundedCornerShape(8.dp)
            )
            .clickable(interactionSource = interactionSource, indication = null) { onClick() }
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            color = if (isFocused) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onBackground.copy(0.8f),
            style = MaterialTheme.typography.bodyLarge.copy(
                fontWeight = FontWeight.Medium,
                fontSize = 15.sp
            ),
            modifier = Modifier.weight(1f)
        )
        Text(
            text = currentDisplayName,
            color = if (isSet) accentColor
                    else if (isFocused) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onBackground.copy(0.6f),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = if (isSet) FontWeight.SemiBold else FontWeight.Normal,
                fontSize = 14.sp
            )
        )
    }
    Spacer(Modifier.height(6.dp))
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun LanguagePickerContent(
    title: String,
    options: List<Pair<String, String>>,
    selectedValue: String,
    focusRequester: FocusRequester,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val selectedIndex = options.indexOfFirst { it.second == selectedValue }.coerceAtLeast(0)
    val listState = rememberLazyListState()
    val accentColor = MaterialTheme.colorScheme.primary

    LaunchedEffect(selectedIndex) {
        if (selectedIndex > 0) {
            runCatching { listState.scrollToItem(selectedIndex) }
        }
    }

    Column {
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(bottom = 16.dp)
        )

        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(bottom = 32.dp),
            modifier = Modifier.onPreviewKeyEvent {
                when {
                    it.key == Key.DirectionLeft && it.type == KeyEventType.KeyDown -> true
                    it.key == Key.Back && it.type == KeyEventType.KeyUp -> { onDismiss(); true }
                    else -> false
                }
            }
        ) {
            itemsIndexed(options) { index, (displayName, value) ->
                val isSelected = value == selectedValue
                var isFocused by remember { mutableStateOf(false) }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            when {
                                isFocused -> MaterialTheme.colorScheme.onBackground.copy(0.1f)
                                isSelected -> accentColor.copy(0.1f)
                                else -> Color.Transparent
                            }
                        )
                        .border(
                            when {
                                isFocused -> 2.dp
                                isSelected -> 1.dp
                                else -> 0.dp
                            },
                            when {
                                isFocused -> accentColor
                                isSelected -> accentColor.copy(0.5f)
                                else -> Color.Transparent
                            },
                            RoundedCornerShape(8.dp)
                        )
                        .then(if (index == selectedIndex) Modifier.focusRequester(focusRequester) else Modifier)
                        .then(
                            if (index == 0) Modifier.focusProperties { up = FocusRequester.Cancel }
                            else Modifier
                        )
                        .onFocusChanged { isFocused = it.isFocused }
                        .clickable { onSelect(value) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = displayName,
                        color = when {
                            isSelected -> accentColor
                            isFocused -> MaterialTheme.colorScheme.onBackground
                            else -> Color.LightGray
                        },
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    if (isSelected) {
                        Text(
                            "Selected",
                            style = MaterialTheme.typography.labelSmall,
                            color = accentColor
                        )
                    }
                }
            }
        }
    }
}

// --- SOURCE PREFERENCES SETTINGS ---

@Composable
fun SourcePreferencesSettings(
    currentProfile: ProfileEntity?,
    viewModel: SettingsViewModel,
    onGoBack: () -> Unit
) {
    if (currentProfile == null) return

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Top,
        horizontalAlignment = Alignment.Start
    ) {
        // HEADER
        Text(
            "Sort & Filter",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            "Configure how sources are sorted and filtered.",
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
            color = MaterialTheme.colorScheme.onBackground.copy(0.6f),
            modifier = Modifier.padding(top = 4.dp)
        )

        Spacer(Modifier.height(15.dp))

        // ENABLE SORTING
        SettingToggleRow(
            label = "Sort Sources",
            subtitle = "Learn which sources start fastest",
            isChecked = currentProfile.sourceSortingEnabled,
            onCheckedChange = { viewModel.updateSourceSortingEnabled(currentProfile.id, it) },
            onBack = onGoBack,
            blockUp = true
        )

        if (currentProfile.sourceSortingEnabled) {
            Spacer(Modifier.height(15.dp))
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f)))
            Spacer(Modifier.height(15.dp))

            // SORT BY
            Text(
                "Sort By",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                "Orders the source list. Autoplay instead picks the fastest-starting source among those that fit your filters and preferences.",
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                color = MaterialTheme.colorScheme.onBackground.copy(0.6f),
                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
            )

            val sourceSortOptions = listOf(
                "Quality" to "quality",
                "File Size" to "size",
                "Seeds" to "seeds"
            )
            val effectiveSecondarySort = currentProfile.sourceSortSecondary
                .takeIf { secondary ->
                    secondary != currentProfile.sourceSortPrimary &&
                        sourceSortOptions.any { it.second == secondary }
                }
                ?: when (currentProfile.sourceSortPrimary) {
                    "size", "seeds" -> "quality"
                    else -> "size"
                }

            SettingOptionRow(
                label = "Initial Sort By",
                options = sourceSortOptions,
                selectedOption = currentProfile.sourceSortPrimary,
                onOptionSelected = { viewModel.updateSourceSortPrimary(currentProfile.id, it) },
                onBack = onGoBack
            )

            Spacer(Modifier.height(8.dp))

            SettingOptionRow(
                label = "Then By",
                options = sourceSortOptions.filter { it.second != currentProfile.sourceSortPrimary },
                selectedOption = effectiveSecondarySort,
                onOptionSelected = { viewModel.updateSourceSortSecondary(currentProfile.id, it) },
                onBack = onGoBack
            )

            Spacer(Modifier.height(15.dp))
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f)))
            Spacer(Modifier.height(15.dp))

            Text(
                "Auto-selection preferences",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                "These rank sources from best to worst. Missing the target never hides a source. Addon priority follows your order in Addons.",
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                color = MaterialTheme.colorScheme.onBackground.copy(0.6f),
                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
            )

            val episodeSizes = listOf(250, 500, 750, 1000, 1500, 2000, 3000)
            val episodeLabel = "${currentProfile.sourceEpisodeTargetSizeMb} MB"
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("30-minute episode", color = MaterialTheme.colorScheme.onBackground.copy(0.8f), modifier = Modifier.weight(1f))
                FilterDropdown(
                    currentValue = episodeLabel,
                    options = episodeSizes.map { "$it MB" },
                    modifier = Modifier.width(160.dp),
                    onSelect = { value ->
                        viewModel.updateSourceEpisodeTargetSizeMb(currentProfile.id, value.removeSuffix(" MB").toIntOrNull() ?: 750)
                    }
                )
            }
            Spacer(Modifier.height(8.dp))

            val movieSizes = listOf(1000, 2000, 3000, 4000, 5000, 8000, 10000, 15000, 20000)
            val movieLabel = if (currentProfile.sourceMovieTargetSizeMb >= 1000 && currentProfile.sourceMovieTargetSizeMb % 1000 == 0) {
                "${currentProfile.sourceMovieTargetSizeMb / 1000} GB"
            } else "${currentProfile.sourceMovieTargetSizeMb} MB"
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Full-length movie", color = MaterialTheme.colorScheme.onBackground.copy(0.8f), modifier = Modifier.weight(1f))
                FilterDropdown(
                    currentValue = movieLabel,
                    options = movieSizes.map { if (it % 1000 == 0) "${it / 1000} GB" else "$it MB" },
                    modifier = Modifier.width(160.dp),
                    onSelect = { value ->
                        val mb = if (value.endsWith(" GB")) (value.removeSuffix(" GB").toIntOrNull() ?: 3) * 1000
                            else value.removeSuffix(" MB").toIntOrNull() ?: 3000
                        viewModel.updateSourceMovieTargetSizeMb(currentProfile.id, mb)
                    }
                )
            }
            Spacer(Modifier.height(8.dp))

            val seedOptions = listOf(0, 1, 3, 5, 10, 20, 50, 100)
            val seedLabel = if (currentProfile.sourceMinimumSeeds == 0) "Don't care" else "${currentProfile.sourceMinimumSeeds}+"
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Preferred minimum seeds", color = MaterialTheme.colorScheme.onBackground.copy(0.8f), modifier = Modifier.weight(1f))
                FilterDropdown(
                    currentValue = seedLabel,
                    options = seedOptions.map { if (it == 0) "Don't care" else "$it+" },
                    modifier = Modifier.width(160.dp),
                    onSelect = { value ->
                        val seeds = if (value == "Don't care") 0 else value.removeSuffix("+").toIntOrNull() ?: 0
                        viewModel.updateSourceMinimumSeeds(currentProfile.id, seeds)
                    }
                )
            }
            Spacer(Modifier.height(8.dp))

            SettingToggleRow(
                label = "Skip seedless sources",
                subtitle = "Try sources that explicitly report 0 seeds last",
                isChecked = currentProfile.sourceSkipSeedless,
                onCheckedChange = { viewModel.updateSourceSkipSeedless(currentProfile.id, it) },
                onBack = onGoBack
            )

            Spacer(Modifier.height(10.dp))
            Text(
                "Language requirements",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                "Uses the primary and secondary languages selected under Playback. Audio: sources advertising the forced language are tried first and play in it; others are tried last. CC: the forced language is used whenever a source has it; otherwise CC starts off.",
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                color = MaterialTheme.colorScheme.onBackground.copy(0.6f),
                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
            )

            val languageForceOptions = listOf("Don't force", "Force primary", "Force primary or secondary")
            fun forceModeLabel(mode: String): String = when (mode) {
                "primary" -> "Force primary"
                "primary_or_secondary" -> "Force primary or secondary"
                else -> "Don't force"
            }
            fun forceModeValue(label: String): String = when (label) {
                "Force primary" -> "primary"
                "Force primary or secondary" -> "primary_or_secondary"
                else -> "off"
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Audio language", color = MaterialTheme.colorScheme.onBackground.copy(0.8f), modifier = Modifier.weight(1f))
                FilterDropdown(
                    currentValue = forceModeLabel(currentProfile.sourceAudioLanguageRequirement),
                    options = languageForceOptions,
                    modifier = Modifier.width(220.dp),
                    onSelect = { label ->
                        viewModel.updateSourceAudioLanguageRequirement(currentProfile.id, forceModeValue(label))
                    }
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("CC language", color = MaterialTheme.colorScheme.onBackground.copy(0.8f), modifier = Modifier.weight(1f))
                FilterDropdown(
                    currentValue = forceModeLabel(currentProfile.sourceSubtitleLanguageRequirement),
                    options = languageForceOptions,
                    modifier = Modifier.width(220.dp),
                    onSelect = { label ->
                        viewModel.updateSourceSubtitleLanguageRequirement(currentProfile.id, forceModeValue(label))
                    }
                )
            }
            Spacer(Modifier.height(8.dp))

            SettingToggleRow(
                label = "Try Sources Automatically",
                subtitle = "If an auto-selected source is bogus, pause it and try the next ranked source",
                isChecked = currentProfile.sourceAutoFallback,
                onCheckedChange = { viewModel.updateSourceAutoFallback(currentProfile.id, it) },
                onBack = onGoBack
            )

            if (currentProfile.sourceAutoFallback) {
                val waitOptions = listOf(15, 30, 60, 90, 120, 180, 300)
                val waitLabel = "${currentProfile.sourceDebridMaxWaitSeconds}s"
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Max debrid wait", color = MaterialTheme.colorScheme.onBackground.copy(0.8f), modifier = Modifier.weight(1f))
                    FilterDropdown(
                        currentValue = waitLabel,
                        options = waitOptions.map { "${it}s" },
                        modifier = Modifier.width(160.dp),
                        onSelect = { value ->
                            viewModel.updateSourceDebridMaxWaitSeconds(currentProfile.id, value.removeSuffix("s").toIntOrNull() ?: 120)
                        }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            val historyReset by viewModel.sourceHistoryReset.collectAsState()
            SettingLanguageRow(
                label = "Reset smart source selection history",
                currentDisplayName = if (historyReset) "Cleared" else "Reset",
                isSet = historyReset,
                onClick = { viewModel.resetSourceHistory() },
                onBack = onGoBack
            )

            Spacer(Modifier.height(15.dp))
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f)))
            Spacer(Modifier.height(15.dp))

            // QUALITY FILTER
            Text(
                "Allowed Qualities",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                "Sources with disabled qualities are tried last.",
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                color = MaterialTheme.colorScheme.onBackground.copy(0.6f),
                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
            )

            val enabledKeys = remember(currentProfile.sourceEnabledQualities) {
                currentProfile.sourceEnabledQualities.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            }

            fun toggleQuality(key: String) {
                viewModel.toggleSourceEnabledQuality(currentProfile.id, key)
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SettingToggleChip(label = "4K / UHD", isChecked = "4k" in enabledKeys, onCheckedChange = { toggleQuality("4k") }, onBack = onGoBack)
                SettingToggleChip(label = "1080p", isChecked = "1080p" in enabledKeys, onCheckedChange = { toggleQuality("1080p") })
                SettingToggleChip(label = "720p", isChecked = "720p" in enabledKeys, onCheckedChange = { toggleQuality("720p") })
                SettingToggleChip(label = "480p / SD", isChecked = "sd" in enabledKeys, onCheckedChange = { toggleQuality("sd") })
                SettingToggleChip(label = "CAM", isChecked = "cam" in enabledKeys, onCheckedChange = { toggleQuality("cam") })
                SettingToggleChip(label = "Unknown", isChecked = "unknown" in enabledKeys, onCheckedChange = { toggleQuality("unknown") }, onBack = onGoBack)
            }

            Spacer(Modifier.height(15.dp))
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f)))
            Spacer(Modifier.height(15.dp))

            // MAX FILE SIZE
            val sizeOptions = listOf("No Limit") + (listOf(2, 5) + (10..100 step 5).toList()).map { "$it GB" }
            val currentSizeLabel = if (currentProfile.sourceMaxSizeGb == 0) "No Limit" else "${currentProfile.sourceMaxSizeGb} GB"

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Max File Size",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f)
                )
                FilterDropdown(
                    currentValue = currentSizeLabel,
                    options = sizeOptions,
                    modifier = Modifier.width(160.dp),
                    onSelect = { selected ->
                        val gb = if (selected == "No Limit") 0 else selected.replace(" GB", "").toIntOrNull() ?: 0
                        viewModel.updateSourceMaxSizeGb(currentProfile.id, gb)
                    }
                )
            }

            Spacer(Modifier.height(15.dp))
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f)))
            Spacer(Modifier.height(15.dp))

            // EXCLUDE FORMATS
            Text(
                "Exclude Formats",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                "Try sources with these codecs and formats last.",
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                color = MaterialTheme.colorScheme.onBackground.copy(0.6f),
                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
            )

            val excludedFormats = remember(currentProfile.sourceExcludedFormats) {
                currentProfile.sourceExcludedFormats.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            }

            fun toggleFormat(key: String) {
                viewModel.toggleSourceExcludedFormat(currentProfile.id, key)
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SettingToggleChip(label = "Dolby Vision", isChecked = "dv" in excludedFormats, onCheckedChange = { toggleFormat("dv") }, onBack = onGoBack)
                SettingToggleChip(label = "HDR / HDR10+", isChecked = "hdr" in excludedFormats, onCheckedChange = { toggleFormat("hdr") })
                SettingToggleChip(label = "DTS", isChecked = "dts" in excludedFormats, onCheckedChange = { toggleFormat("dts") })
                SettingToggleChip(label = "Dolby / Atmos", isChecked = "dolby" in excludedFormats, onCheckedChange = { toggleFormat("dolby") })
                SettingToggleChip(label = "HEVC / H.265", isChecked = "hevc" in excludedFormats, onCheckedChange = { toggleFormat("hevc") }, onBack = onGoBack)
                SettingToggleChip(label = "AV1", isChecked = "av1" in excludedFormats, onCheckedChange = { toggleFormat("av1") })
                SettingToggleChip(label = "3D", isChecked = "3d" in excludedFormats, onCheckedChange = { toggleFormat("3d") })
            }

            Spacer(Modifier.height(15.dp))
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f)))
            Spacer(Modifier.height(15.dp))

            // EXCLUDE PHRASES
            var showExcludeDialog by remember { mutableStateOf(false) }
            val currentPhrases = currentProfile.sourceExcludePhrases
            val displayPhrases = if (currentPhrases.isBlank()) "None" else currentPhrases

            val interactionSource = remember { MutableInteractionSource() }
            val isFocused by interactionSource.collectIsFocusedAsState()
            val accentColor = MaterialTheme.colorScheme.primary

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.onBackground.copy(0.05f))
                    .border(
                        if (isFocused) 2.dp else 0.dp,
                        if (isFocused) accentColor else Color.Transparent,
                        RoundedCornerShape(8.dp)
                    )
                    .clickable(interactionSource = interactionSource, indication = null) { showExcludeDialog = true }
                    .focusable(interactionSource = interactionSource)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Exclude Phrases",
                    color = MaterialTheme.colorScheme.onBackground.copy(0.8f),
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium, fontSize = 15.sp),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    displayPhrases,
                    color = if (currentPhrases.isBlank()) MaterialTheme.colorScheme.onBackground.copy(0.3f) else accentColor,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 200.dp)
                )
            }

            if (showExcludeDialog) {
                var dialogInput by remember { mutableStateOf(currentPhrases) }
                val focusRequester = remember { FocusRequester() }

                VoidDialog(
                    onDismissRequest = {
                        viewModel.updateSourceExcludePhrases(currentProfile.id, dialogInput)
                        showExcludeDialog = false
                    },
                    title = "Exclude Phrases"
                ) {
                    Text(
                        "Sources containing these words are tried last. Comma-separated.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onBackground.copy(0.6f),
                        modifier = Modifier.padding(bottom = 16.dp)
                    )

                    VoidInput(
                        value = dialogInput,
                        onValueChange = { dialogInput = it },
                        placeholder = "e.g. sample, remux, cam",
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                        onDone = {
                            viewModel.updateSourceExcludePhrases(currentProfile.id, dialogInput)
                            showExcludeDialog = false
                        }
                    )

                    LaunchedEffect(Unit) {
                        delay(100)
                        runCatching { focusRequester.requestFocus() }
                    }
                }
            }
        }

        Spacer(Modifier.height(30.dp))
    }
}

// --- ABOUT SETTINGS ---

/** One full-width About button. Left on the D-pad goes back to the settings list. */
@Composable
private fun AboutActionRow(
    text: String,
    onGoBack: () -> Unit,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.02f else 1f)
    val colors = buttonColors(
        focused = focused,
        emphasis = if (selected) ButtonEmphasis.Selected else ButtonEmphasis.Normal
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .onPreviewKeyEvent {
                if (it.key == Key.DirectionLeft && it.type == KeyEventType.KeyDown) {
                    onGoBack(); true
                } else false
            }
            .scale(scale)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.container)
            .border(colors.borderWidth, colors.border, RoundedCornerShape(8.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .focusable(interactionSource = interaction)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = text,
            color = colors.content,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium, fontSize = 15.sp)
        )
    }
}

/**
 * About -> Check for Update. Runs the build's own check; the activity then shows the update
 * dialog if there is an update, or a "No new updates" dialog with Close and Play Store.
 */
@Composable
private fun CheckForUpdateRow(manualCheck: ManualUpdateCheck, onGoBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val isChecking by manualCheck.checking.collectAsStateWithLifecycle()
    AboutActionRow(
        text = if (isChecking) "Checking..." else "Check for Update",
        onGoBack = onGoBack
    ) { if (!isChecking) scope.launch { manualCheck.run() } }
}

/** About -> Change Log: what the bundled what's-new file says changed in this version. */
@Composable
private fun ChangeLogRow(onGoBack: () -> Unit) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    AboutActionRow(text = "Change Log", onGoBack = onGoBack) { open = true }
    if (open) {
        val log = remember { AboutContent.changeLog(context) }
        VoidDialog(title = "What's new in ${BuildConfig.VERSION_NAME}", onDismissRequest = { open = false }) {
            Text(
                text = log.ifBlank { "No change log is bundled with this build." },
                color = MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(16.dp))
            VoidButton(text = "Close", onClick = { open = false }, modifier = Modifier.fillMaxWidth())
        }
    }
}

/**
 * The bottom of About: the README intro, or the user guide when [showGuide] is on. Each
 * paragraph can take focus so D-pad Down walks the page; that is how it scrolls on a TV.
 */
@Composable
private fun AboutText(showGuide: Boolean, onGoBack: () -> Unit) {
    val context = LocalContext.current
    val text = remember(showGuide) {
        if (showGuide) AboutContent.userGuide(context) else AboutContent.readmeIntro(context)
    }
    text.split("\n\n").filter { it.isNotBlank() }.forEach { paragraph ->
        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        Text(
            text = paragraph,
            color = MaterialTheme.colorScheme.onBackground.copy(if (focused) 1f else 0.75f),
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
            modifier = Modifier
                .fillMaxWidth()
                .onPreviewKeyEvent {
                    if (it.key == Key.DirectionLeft && it.type == KeyEventType.KeyDown) {
                        onGoBack(); true
                    } else false
                }
                .clip(RoundedCornerShape(6.dp))
                .background(
                    if (focused) MaterialTheme.colorScheme.onBackground.copy(0.08f) else Color.Transparent
                )
                .focusable(interactionSource = interaction)
                .padding(horizontal = 8.dp, vertical = 6.dp)
        )
    }
}

/** The User Guide button and the text under it (README intro, or the guide when toggled on). */
@Composable
private fun AboutGuideAndText(showGuide: Boolean, onToggle: () -> Unit, onGoBack: () -> Unit) {
    Spacer(Modifier.height(20.dp))
    AboutActionRow(text = "User Guide", onGoBack = onGoBack, selected = showGuide, onClick = onToggle)
    Spacer(Modifier.height(12.dp))
    AboutText(showGuide = showGuide, onGoBack = onGoBack)
}

@Composable
fun AboutSettings(
    onGoBack: () -> Unit,
    viewModel: AboutViewModel = hiltViewModel()
) {
    val updateManager = viewModel.updateManager
    val playStoreUpdateManager = viewModel.playStoreUpdateManager
    val updateState by updateManager.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val accentColor = MaterialTheme.colorScheme.primary

    var showGuide by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (BuildConfig.USE_PLAY_UPDATES) playStoreUpdateManager.checkForUpdate()
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Top,
        horizontalAlignment = Alignment.Start
    ) {
        // LOGO
        Image(
            painter = painterResource(id = R.drawable.logo_illumera),
            contentDescription = "illumera",
            modifier = Modifier
                .padding(bottom = 12.dp)
                .size(56.dp)
        )

        // HEADER
        Text(
            "About",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            "App information and updates.",
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
            color = MaterialTheme.colorScheme.onBackground.copy(0.6f),
            modifier = Modifier.padding(top = 4.dp)
        )

        Spacer(Modifier.height(20.dp))

        // VERSION ROW
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.onBackground.copy(0.05f))
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "Version",
                color = MaterialTheme.colorScheme.onBackground.copy(0.8f),
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium, fontSize = 15.sp)
            )
            Text(
                BuildConfig.VERSION_NAME,
                color = accentColor,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            )
        }

        Spacer(Modifier.height(12.dp))

        if (BuildConfig.USE_PLAY_UPDATES) {
            CheckForUpdateRow(manualCheck = viewModel.manualUpdateCheck, onGoBack = onGoBack)
            ChangeLogRow(onGoBack = onGoBack)
            AboutGuideAndText(showGuide, { showGuide = !showGuide }, onGoBack)
            return@Column
        }

        // UPDATE POPUP TOGGLE
        var popupEnabled by remember { mutableStateOf(updateManager.isPopupEnabled) }
        SettingToggleRow(
            label = "Show update popup on launch",
            isChecked = popupEnabled,
            onCheckedChange = {
                popupEnabled = it
                updateManager.setPopupEnabled(it)
            },
            onBack = onGoBack,
            blockUp = true
        )

        // CHECK FOR UPDATE: shows the update dialog, or "No new updates".
        CheckForUpdateRow(manualCheck = viewModel.manualUpdateCheck, onGoBack = onGoBack)
        ChangeLogRow(onGoBack = onGoBack)

        // UPDATE AVAILABLE SECTION
        if (updateState is UpdateState.UpdateAvailable) {
            val info = (updateState as UpdateState.UpdateAvailable).info

            Spacer(Modifier.height(16.dp))
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f)))
            Spacer(Modifier.height(16.dp))

            Text(
                "Update Available: v${info.versionName}",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
                color = accentColor
            )

            if (info.changelog.isNotBlank()) {
                Text(
                    info.changelog,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = MaterialTheme.colorScheme.onBackground.copy(0.6f),
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            Spacer(Modifier.height(12.dp))

            // DOWNLOAD BUTTON
            val dlInteraction = remember { MutableInteractionSource() }
            val isDlFocused by dlInteraction.collectIsFocusedAsState()
            val dlScale by animateFloatAsState(if (isDlFocused) 1.02f else 1f)
            val dlColors = buttonColors(focused = isDlFocused)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .scale(dlScale)
                    .clip(RoundedCornerShape(8.dp))
                    .background(dlColors.container)
                    .border(dlColors.borderWidth, dlColors.border, RoundedCornerShape(8.dp))
                    .clickable(interactionSource = dlInteraction, indication = null) {
                        scope.launch { updateManager.downloadAndInstall(info.apkUrl) }
                    }
                    .focusable(interactionSource = dlInteraction)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    "Download & Install",
                    color = dlColors.content,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                )
            }
        }

        // DOWNLOAD PROGRESS
        if (updateState is UpdateState.Downloading) {
            val progress = (updateState as UpdateState.Downloading).progress
            Spacer(Modifier.height(16.dp))
            Text(
                "Downloading... ${(progress * 100).toInt()}%",
                color = accentColor,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp)
            )
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.onBackground.copy(0.1f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(accentColor)
                )
            }
        }

        // READY TO INSTALL
        if (updateState is UpdateState.ReadyToInstall) {
            Spacer(Modifier.height(16.dp))
            Text(
                "Download complete. If the install screen didn't open, tap below.",
                color = accentColor,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp)
            )
            Spacer(Modifier.height(8.dp))
            val retryInteraction = remember { MutableInteractionSource() }
            val isRetryFocused by retryInteraction.collectIsFocusedAsState()
            val retryScale by animateFloatAsState(if (isRetryFocused) 1.02f else 1f)
            val retryColors = buttonColors(focused = isRetryFocused)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .scale(retryScale)
                    .clip(RoundedCornerShape(8.dp))
                    .background(retryColors.container)
                    .border(retryColors.borderWidth, retryColors.border, RoundedCornerShape(8.dp))
                    .clickable(interactionSource = retryInteraction, indication = null) {
                        updateManager.retryInstall()
                    }
                    .focusable(interactionSource = retryInteraction)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    "Install Now",
                    color = retryColors.content,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                )
            }
        }

        AboutGuideAndText(showGuide, { showGuide = !showGuide }, onGoBack)
    }
}
