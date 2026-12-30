package com.hereliesaz.illumera.ui.settings

import com.hereliesaz.illumera.ui.browser.openInAppBrowser
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material3.*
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.hereliesaz.illumera.ui.util.rememberDialogWidth
import com.hereliesaz.illumera.ui.components.ButtonEmphasis
import com.hereliesaz.illumera.ui.components.buttonColors
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hereliesaz.illumera.ui.audio.Dialog
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.hereliesaz.illumera.ui.util.DeviceFormFactor
import com.hereliesaz.illumera.ui.util.detectDeviceFormFactor
import com.hereliesaz.illumera.ui.util.generateQrCodeBitmap
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import com.hereliesaz.illumera.data.auth.StremioConnectionState
import com.hereliesaz.illumera.data.debrid.DebridAccountStatus
import com.hereliesaz.illumera.data.model.debrid.DebridConnection
import com.hereliesaz.illumera.data.model.debrid.DebridProvider
import com.hereliesaz.illumera.data.trakt.DeviceAuthState
import com.hereliesaz.illumera.remote_input.ServerInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class ExternalLinkOperation(val title: String, val url: String)

@Composable
fun IntegrationsScreen(
    onBack: () -> Unit,
    viewModel: IntegrationsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val deviceFormFactor = remember(context) { detectDeviceFormFactor(context) }
    // Dialog state
    var showConnectDialog by remember { mutableStateOf(false) }
    var showManagementDialog by remember { mutableStateOf(false) }
    var showDisconnectConfirm by remember { mutableStateOf(false) }
    var showResetSyncConfirm by remember { mutableStateOf(false) }
    var confirmPushCount by remember { mutableStateOf<Int?>(null) }
    var confirmResetAddonsCount by remember { mutableStateOf<Int?>(null) }
    var externalLink by remember { mutableStateOf<ExternalLinkOperation?>(null) }
    var showTmdbSettings by remember { mutableStateOf(false) }
    var showTraktDialog by remember { mutableStateOf(false) }
    var showDebridDialog by remember { mutableStateOf(false) }
    var showRepositoriesDialog by remember { mutableStateOf(false) }
    val repositoriesViewModel: AddonRepositoriesViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel()
    val addonRepositories by repositoriesViewModel.repositories.collectAsStateWithLifecycle()
    var showWutchDialog by remember { mutableStateOf(false) }
    var showTorrentClawDialog by remember { mutableStateOf(false) }

    // Handle events
    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is IntegrationsEvent.LoginSuccess -> {
                    Toast.makeText(context, "Connected to Stremio!", Toast.LENGTH_SHORT).show()
                    showConnectDialog = false
                }
                is IntegrationsEvent.LoginError -> {
                    Toast.makeText(context, event.message, Toast.LENGTH_LONG).show()
                }
                is IntegrationsEvent.SyncComplete -> {
                    Toast.makeText(context, "Imported ${event.count} addon(s)", Toast.LENGTH_SHORT).show()
                }
                is IntegrationsEvent.PushComplete -> {
                    Toast.makeText(context, "Pushed ${event.count} addon(s) to Stremio", Toast.LENGTH_SHORT).show()
                }
                is IntegrationsEvent.ConfirmPushAddons -> confirmPushCount = event.count
                is IntegrationsEvent.ConfirmResetAddons -> confirmResetAddonsCount = event.removeCount
                is IntegrationsEvent.Disconnected -> {
                    Toast.makeText(context, "Disconnected from Stremio", Toast.LENGTH_SHORT).show()
                }
                is IntegrationsEvent.StremioSyncReset -> {
                    showConnectDialog = false
                    Toast.makeText(
                        context,
                        "Stremio sync reset. Removed ${event.removedAddons} addon(s). Sign in to sync again.",
                        Toast.LENGTH_LONG
                    ).show()
                }
                is IntegrationsEvent.DebridConnected -> {
                    showDebridDialog = false
                    Toast.makeText(context, "Connected to ${event.provider.displayName}", Toast.LENGTH_SHORT).show()
                }
                is IntegrationsEvent.DebridError -> {
                    Toast.makeText(context, event.message, Toast.LENGTH_LONG).show()
                }
                is IntegrationsEvent.ExternalUrlReady -> {
                    externalLink = ExternalLinkOperation(event.title, event.url)
                }
                is IntegrationsEvent.WutchConnected -> {
                    showWutchDialog = false
                    Toast.makeText(context, "Connected to wutch.tv as ${event.username}", Toast.LENGTH_SHORT).show()
                }
                is IntegrationsEvent.WutchError -> {
                    Toast.makeText(context, event.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val goBackModifier = Modifier.onPreviewKeyEvent {
        if (it.key == Key.DirectionLeft && it.type == KeyEventType.KeyDown) {
            onBack()
            true
        } else false
    }
    
    // Block Up navigation when top nav is active
    val upBlockModifier = Modifier.onPreviewKeyEvent {
        if (it.key == Key.DirectionUp && it.type == KeyEventType.KeyDown) {
            true // Consume the event to block focus escape
        } else false
    }

    // Extract connection state for use in dialogs
    val stremioConnected = state.connectionState is StremioConnectionState.Connected
    val stremioEmail = (state.connectionState as? StremioConnectionState.Connected)?.email

    Column(
        // Keep the original integration order: a bounded scroll lets the final repository
        // entry remain reachable on TV and short landscape viewports.
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.Top
    ) {
        // Header
        Text(
            "Integrations",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            "Connect external services to enhance your experience.",
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
            color = MaterialTheme.colorScheme.onBackground.copy(0.6f),
            modifier = Modifier.padding(top = 4.dp)
        )

        Spacer(Modifier.height(20.dp))

        // Stremio Integration Item
        IntegrationItem(
            title = "Stremio",
            subtitle = if (stremioConnected) stremioEmail ?: "Connected" else "Not Connected",
            isConnected = stremioConnected,
            onClick = {
                if (stremioConnected) {
                    showManagementDialog = true
                } else {
                    showConnectDialog = true
                }
            },
            modifier = goBackModifier.then(upBlockModifier)
        )

        Spacer(Modifier.height(12.dp))

        // TMDB Integration Item
        IntegrationItem(
            title = "TMDB",
            subtitle = if (state.tmdbEnabled) {
                val langName = TMDB_LANGUAGE_OPTIONS
                    .firstOrNull { it.second == state.tmdbLanguage }?.first
                    ?: "Device Language"
                "Enabled · $langName"
            } else "Disabled",
            isConnected = state.tmdbEnabled,
            onClick = { showTmdbSettings = true },
            modifier = goBackModifier
        )

        Spacer(Modifier.height(12.dp))

        // Trakt Integration Item
        IntegrationItem(
            title = "Trakt",
            subtitle = when {
                state.traktConnected && state.traktLastError != null -> "Connected · last sync failed"
                state.traktConnected -> "Connected"
                state.traktReauthRequired -> "Sign-in expired · reconnect"
                else -> "Not Connected"
            },
            isConnected = state.traktConnected,
            onClick = { showTraktDialog = true },
            modifier = goBackModifier
        )

        Spacer(Modifier.height(12.dp))

        // wutch.tv: a free tracker; its API needs only the user's own account
        IntegrationItem(
            title = "wutch.tv",
            subtitle = state.wutchUsername ?: "Not Connected",
            isConnected = state.wutchUsername != null,
            onClick = { showWutchDialog = true },
            modifier = goBackModifier
        )

        Spacer(Modifier.height(12.dp))

        // TorrentClaw contributes canonical movie/series discoveries to Search.
        IntegrationItem(
            title = "TorrentClaw",
            subtitle = if (state.torrentClawEnabled) {
                if (state.torrentClawHasKey) "Search enabled · API key saved"
                else "Search enabled · Anonymous limits"
            } else "Disabled",
            isConnected = state.torrentClawEnabled,
            onClick = { showTorrentClawDialog = true },
            modifier = goBackModifier
        )

        Spacer(Modifier.height(12.dp))

        // Debrid Integration Item
        IntegrationItem(
            title = "Debrid Service",
            subtitle = when (state.debridConnections.size) {
                0 -> "Not Connected"
                1 -> state.debridConnections[0].let { c ->
                    "${c.provider.displayName}${c.username?.let { " · $it" } ?: ""}${debridStateLabel(c)}"
                }
                else -> state.debridConnections.joinToString(" · ") { it.provider.displayName + debridStateLabel(it) }
            },
            isConnected = state.debridConnections.isNotEmpty(),
            onClick = { showDebridDialog = true },
            modifier = goBackModifier
        )

        Spacer(Modifier.height(12.dp))

        // Repository settings follow the other integrations in their original order.
        IntegrationItem(
            title = "Third-party Add-on Repositories",
            subtitle = addonRepositoriesSummary(addonRepositories),
            isConnected = addonRepositories.enabledBuiltIns.isNotEmpty() || addonRepositories.enabledCollections.isNotEmpty(),
            onClick = { showRepositoriesDialog = true },
            modifier = goBackModifier
        )
    }

    if (showRepositoriesDialog) {
        AddonRepositoriesDialog(
            viewModel = repositoriesViewModel,
            onDismiss = { showRepositoriesDialog = false }
        )
    }

    // Connect Dialog
    if (showConnectDialog) {
        ConnectStremioDialog(
            isLoading = state.isLoading,
            facebookLoginState = state.facebookLoginState,
            appleLoginState = state.appleLoginState,
            onDismiss = {
                showConnectDialog = false
                viewModel.resetFacebookLoginState()
                viewModel.resetAppleLoginState()
            },
            onLogin = { email, password ->
                viewModel.login(email, password)
            },
            onRegister = { email, password, marketing ->
                viewModel.register(email, password, marketing)
            },
            onLoginWithFacebook = { viewModel.startFacebookLogin() },
            onLoginWithApple = { viewModel.startAppleLogin() },
            onResetSync = { showResetSyncConfirm = true },
            deviceFormFactor = deviceFormFactor
        )
    }

    // Management Dialog (when connected)
    if (showManagementDialog) {
        StremioManagementDialog(
            email = stremioEmail ?: "",
            onDismiss = { showManagementDialog = false },
            onSyncAddons = {
                showManagementDialog = false
                viewModel.requestSyncAddons()
            },
            onResetAddons = {
                showManagementDialog = false
                viewModel.requestResetAddonsToStremio()
            },
            onSyncLibrary = {
                showManagementDialog = false
                viewModel.syncLibrary()
            },
            onPushAddons = {
                showManagementDialog = false
                viewModel.requestPushAddons()
            },
            onExportData = {
                showManagementDialog = false
                viewModel.exportStremioData()
            },
            onSubscribeCalendar = {
                showManagementDialog = false
                viewModel.openStremioCalendar()
            },
            onChangePassword = {
                showManagementDialog = false
                externalLink = ExternalLinkOperation(
                    "Change Stremio Password",
                    "https://www.strem.io/reset-password/${android.net.Uri.encode(stremioEmail.orEmpty())}"
                )
            },
            onDeleteAccount = {
                showManagementDialog = false
                externalLink = ExternalLinkOperation(
                    "Delete Stremio Account",
                    "https://stremio.zendesk.com/hc/en-us/articles/360021428911-How-to-delete-my-account"
                )
            },
            onDisconnect = {
                showManagementDialog = false
                showDisconnectConfirm = true
            },
            onResetSync = {
                showManagementDialog = false
                showResetSyncConfirm = true
            }
        )
    }

    externalLink?.let { link ->
        StremioExternalLinkDialog(
            title = link.title,
            url = link.url,
            deviceFormFactor = deviceFormFactor,
            onDismiss = { externalLink = null }
        )
    }

    // Disconnect Confirmation
    if (showDisconnectConfirm) {
        DisconnectConfirmDialog(
            onDismiss = { showDisconnectConfirm = false },
            onConfirm = {
                showDisconnectConfirm = false
                viewModel.disconnect()
            }
        )
    }

    confirmPushCount?.let { count ->
        DisconnectConfirmDialog(
            title = "Replace Stremio addons?",
            message = "Your Stremio account's addon collection will be replaced with the $count addon(s) " +
                "installed on this profile. Addons only in your account are removed there.",
            confirmText = "Push",
            onDismiss = { confirmPushCount = null },
            onConfirm = {
                confirmPushCount = null
                viewModel.pushAddonsToStremio()
            }
        )
    }

    confirmResetAddonsCount?.let { count ->
        DisconnectConfirmDialog(
            title = "Reset addons to Stremio?",
            message = if (count == 0) {
                "This profile's addons are made to match your Stremio account's, in its order. " +
                    "Nothing on this profile is removed. Your Stremio account isn't changed."
            } else {
                "$count addon(s) on this profile aren't in your Stremio account and will be removed, " +
                    "with their settings. Your account's addons are installed, in its order. " +
                    "Your Stremio account isn't changed. To keep these addons, choose Push Addons to Stremio first."
            },
            confirmText = "Reset",
            onDismiss = { confirmResetAddonsCount = null },
            onConfirm = {
                confirmResetAddonsCount = null
                viewModel.syncAddons(prune = true)
            }
        )
    }

    if (showResetSyncConfirm) {
        DisconnectConfirmDialog(
            title = "Reset Stremio sync?",
            message = "This profile is signed out of Stremio, every addon except the built-in Cinemeta and Streaming Catalogs is removed, " +
                "and the sync history is forgotten. Your Stremio account itself isn't changed. " +
                "Sign in again to set up addons and Continue Watching from your account. " +
                "Local watch progress is kept.",
            confirmText = "Reset",
            onDismiss = { showResetSyncConfirm = false },
            onConfirm = {
                showResetSyncConfirm = false
                viewModel.resetStremioSync()
            }
        )
    }

    // TMDB Settings Dialog
    if (showTmdbSettings) {
        TmdbSettingsDialog(
            enabled = state.tmdbEnabled,
            language = state.tmdbLanguage,
            onEnabledChange = { viewModel.updateTmdbEnabled(it) },
            onLanguageChange = { viewModel.updateTmdbLanguage(it) },
            onDismiss = { showTmdbSettings = false }
        )
    }

    // Trakt Auth Dialog
    if (showTraktDialog) {
        TraktAuthDialog(
            isConnected = state.traktConnected,
            authState = state.traktAuthState,
            reauthRequired = state.traktReauthRequired,
            lastSyncAtMs = state.traktLastSyncAtMs,
            lastError = state.traktLastError,
            ratingWriteBack = state.traktRatingWriteBack,
            onRatingWriteBackChange = viewModel::setTraktRatingWriteBack,
            onSyncNow = { viewModel.syncLibrary() },
            onConnect = { viewModel.startTraktAuth() },
            onDisconnect = { viewModel.disconnectTrakt() },
            onDismiss = {
                showTraktDialog = false
                viewModel.resetTraktAuthState()
            }
        )
    }

    if (showTorrentClawDialog) {
        TorrentClawSettingsDialog(
            enabled = state.torrentClawEnabled,
            hasApiKey = state.torrentClawHasKey,
            onEnabledChange = viewModel::setTorrentClawEnabled,
            onSaveKey = viewModel::saveTorrentClawKey,
            onClearKey = viewModel::clearTorrentClawKey,
            onDismiss = { showTorrentClawDialog = false }
        )
    }

    // Debrid Dialog
    if (showDebridDialog) {
        DebridDialog(
            connections = state.debridConnections,
            isConnecting = state.debridConnecting,
            onConnect = { provider, apiKey -> viewModel.connectDebrid(provider, apiKey) },
            onDisconnect = { viewModel.disconnectDebrid(it) },
            onMakePrimary = { viewModel.setPrimaryDebrid(it) },
            onSetEnabled = { provider, enabled -> viewModel.setDebridEnabled(provider, enabled) },
            onCheckAccounts = { viewModel.checkDebridAccounts() },
            onDismiss = { showDebridDialog = false },
            deviceFormFactor = deviceFormFactor
        )
    }

    if (showWutchDialog) {
        WutchDialog(
            username = state.wutchUsername,
            isBusy = state.wutchBusy,
            onConnect = { email, password, apiKey -> viewModel.connectWutch(email, password, apiKey) },
            onSync = { viewModel.syncWutch() },
            onDisconnect = { viewModel.disconnectWutch() },
            onDismiss = { showWutchDialog = false },
            deviceFormFactor = deviceFormFactor
        )
    }
}


/** Optional discovery integration: never represents TorrentClaw as a debrid service. */
@Composable
private fun TorrentClawSettingsDialog(
    enabled: Boolean,
    hasApiKey: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onSaveKey: (String) -> Boolean,
    onClearKey: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var apiKey by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val maxHeight = (LocalConfiguration.current.screenHeightDp.dp - 120.dp).coerceAtLeast(180.dp)
    com.hereliesaz.illumera.ui.addons.VoidDialog(
        onDismissRequest = onDismiss,
        title = "TorrentClaw"
    ) {
        Column(
            modifier = Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "Add TorrentClaw's indexed movies and series to Search. Results open the normal Details screen; playback still uses your installed addons. No torrent is downloaded automatically.",
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f),
                style = MaterialTheme.typography.bodySmall
            )
            com.hereliesaz.illumera.ui.addons.VoidToggleRow(
                "Enable TorrentClaw discovery", enabled, { onEnabledChange(!enabled) }
            )
            Text(
                if (hasApiKey) "API key saved (encrypted)" else "Optional API key · anonymous access has lower limits",
                color = MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.bodySmall
            )
            IntegrationTextField(
                value = apiKey,
                onValueChange = { apiKey = it; error = null },
                placeholder = "Paste TorrentClaw API key (optional)",
                isPassword = true,
                keyboardType = KeyboardType.Password,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IntegrationButton(
                    text = "Save key",
                    enabled = apiKey.isNotBlank(),
                    onClick = {
                        if (onSaveKey(apiKey)) {
                            apiKey = ""
                            error = null
                        } else {
                            error = "Could not store the API key securely"
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
                IntegrationButton(
                    text = "Clear key",
                    enabled = hasApiKey,
                    onClick = { onClearKey(); apiKey = "" },
                    modifier = Modifier.weight(1f)
                )
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            IntegrationButton(
                text = "API docs",
                onClick = {
                    openExternalUrl(context, "https://torrentclaw.com/api/docs#/Discovery/searchContent")
                },
                modifier = Modifier.fillMaxWidth()
            )
            IntegrationButton(
                text = "Done", onClick = onDismiss, modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun IntegrationItem(
    title: String,
    subtitle: String,
    isConnected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    
    val scale by animateFloatAsState(if (isFocused) 1.02f else 1f)
    val borderColor by animateColorAsState(
        if (isFocused) MaterialTheme.colorScheme.primary else Color.Transparent
    )
    val bgColor = MaterialTheme.colorScheme.onBackground.copy(0.05f)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .scale(scale)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(if (isFocused) 2.dp else 0.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable(interactionSource = interactionSource, indication = null) { onClick() }
            .focusable(interactionSource = interactionSource)
            .padding(16.dp)
    ) {
        // Icon
        Icon(
            imageVector = if (isConnected) Icons.Default.Cloud else Icons.Default.CloudOff,
            contentDescription = null,
            tint = if (isConnected) MaterialTheme.colorScheme.primary else Color.Gray,
            modifier = Modifier.size(32.dp)
        )

        Spacer(Modifier.width(16.dp))

        // Text
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isConnected) MaterialTheme.colorScheme.primary else Color.Gray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Status indicator
        if (isFocused) {
            Text(
                if (isConnected) "Manage" else "Connect",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

// =============================================================================
// CONNECT STREMIO DIALOG (Split Layout: Manual + QR Code)
// =============================================================================

@Composable
private fun ConnectStremioDialog(
    isLoading: Boolean,
    facebookLoginState: FacebookLoginState = FacebookLoginState.Idle,
    appleLoginState: AppleLoginState = AppleLoginState.Idle,
    onDismiss: () -> Unit,
    onLogin: (email: String, password: String) -> Unit,
    onRegister: (email: String, password: String, marketing: Boolean) -> Unit,
    onLoginWithFacebook: () -> Unit = {},
    onLoginWithApple: () -> Unit = {},
    onResetSync: () -> Unit = {},
    deviceFormFactor: DeviceFormFactor
) {
    if (facebookLoginState is FacebookLoginState.WaitingForUser || facebookLoginState is FacebookLoginState.Error) {
        FacebookLoginDialog(
            state = facebookLoginState,
            onDismiss = onDismiss,
            onRetry = onLoginWithFacebook,
            deviceFormFactor = deviceFormFactor
        )
        return
    }
    if (appleLoginState is AppleLoginState.WaitingForUser || appleLoginState is AppleLoginState.Error) {
        AppleLoginDialog(
            state = appleLoginState,
            onDismiss = onDismiss,
            onRetry = onLoginWithApple,
            deviceFormFactor = deviceFormFactor
        )
        return
    }

    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showSignup by remember { mutableStateOf(false) }
    var showPasswordReset by remember { mutableStateOf(false) }

    if (showSignup) {
        StremioSignupDialog(
            isLoading = isLoading,
            onDismiss = { showSignup = false },
            onRegister = onRegister
        )
        return
    }
    if (showPasswordReset) {
        StremioPasswordResetDialog(
            initialEmail = email,
            deviceFormFactor = deviceFormFactor,
            onDismiss = { showPasswordReset = false }
        )
        return
    }

    var serverInfo by remember { mutableStateOf<ServerInfo?>(null) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val emailFocusRequester = remember { FocusRequester() }
    val serverManager = remember { com.hereliesaz.illumera.remote_input.IntegrationServerManager() }

    // TVs get a local QR handoff so credentials can be entered on a phone.
    // Touch/keyboard devices keep the login entirely on-device.
    LaunchedEffect(deviceFormFactor) {
        delay(100)
        runCatching { emailFocusRequester.requestFocus() }
        if (deviceFormFactor == DeviceFormFactor.TV) {
            val info = serverManager.startServer { receivedEmail, receivedPassword ->
                onLogin(receivedEmail, receivedPassword)
            }
            if (info != null) {
                serverInfo = info
                qrBitmap = generateQrCodeBitmap(info.url)
            }
        }
    }

    // Stop server when dialog closes
    DisposableEffect(Unit) {
        onDispose {
            serverManager.stopServer()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            val isCompact = LocalConfiguration.current.screenWidthDp < 600
            Box(
                modifier = Modifier
                    .padding(top = 65.dp)
                    .width(if (isCompact) rememberDialogWidth(900) else 900.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .border(1.dp, MaterialTheme.colorScheme.onBackground.copy(0.1f), RoundedCornerShape(16.dp))
                    .imePadding()
                    .padding(horizontal = 32.dp, vertical = 24.dp)
                    .then(if (isCompact) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            ) {
                // Below 600dp, the email/password form and the QR panel can't sit
                // side by side without both being crushed — stack them instead.
                val formAndQr = @Composable {
                    // LEFT: Header + Manual Input. Uses fillMaxWidth(fraction) rather than
                    // RowScope/ColumnScope.weight since this content is shared between a
                    // Row (wide screens) and a Column (narrow screens) below via a plain
                    // (no-receiver) lambda, where weight() wouldn't resolve.
                    Column(
                        modifier = if (deviceFormFactor != DeviceFormFactor.TV || isCompact) Modifier.fillMaxWidth() else Modifier.fillMaxWidth(0.65f)
                    ) {
                        // Header
                        Text(
                            "Connect your Stremio account",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Visible,
                            softWrap = false
                        )
                        Text(
                            "Import your existing addons from Stremio",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.Gray,
                            modifier = Modifier.padding(top = 4.dp, bottom = 20.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Visible,
                            softWrap = false
                        )

                        // Email & Password in a column for vertical layout
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            IntegrationTextField(
                                value = email,
                                onValueChange = { email = it },
                                placeholder = "Email",
                                keyboardType = KeyboardType.Email,
                                focusRequester = emailFocusRequester,
                                modifier = Modifier.fillMaxWidth()
                            )

                            IntegrationTextField(
                                value = password,
                                onValueChange = { password = it },
                                placeholder = "Password",
                                isPassword = true,
                                keyboardType = KeyboardType.Password,
                                modifier = Modifier.fillMaxWidth(),
                                onDone = {
                                    if (email.isNotBlank() && password.isNotBlank() && !isLoading) {
                                        onLogin(email, password)
                                    }
                                }
                            )
                        }

                        Spacer(Modifier.height(16.dp))

                        // Buttons row
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            IntegrationButton(
                                text = if (isLoading) "Connecting..." else "Connect",
                                onClick = { onLogin(email, password) },
                                enabled = email.isNotBlank() && password.isNotBlank() && !isLoading,
                                modifier = Modifier.width(140.dp)
                            )

                            IntegrationButton(
                                text = "Login with Facebook",
                                onClick = onLoginWithFacebook,
                                enabled = !isLoading,
                                modifier = Modifier.width(180.dp)
                            )
                            IntegrationButton(
                                text = "Sign in with Apple",
                                onClick = onLoginWithApple,
                                enabled = !isLoading,
                                modifier = Modifier.width(170.dp)
                            )
                        }

                        Spacer(Modifier.height(10.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            IntegrationButton(
                                text = "Create account",
                                onClick = { showSignup = true },
                                enabled = !isLoading,
                                modifier = Modifier.width(160.dp)
                            )
                            IntegrationButton(
                                text = "Forgot password",
                                onClick = { showPasswordReset = true },
                                enabled = !isLoading,
                                modifier = Modifier.width(170.dp)
                            )
                            // Also reachable signed out: a past sign-in leaves addons and a sync baseline behind.
                            IntegrationButton(
                                text = "Reset sync",
                                onClick = onResetSync,
                                enabled = !isLoading,
                                isDestructive = true,
                                modifier = Modifier.width(140.dp)
                            )
                        }
                    }

                    if (deviceFormFactor == DeviceFormFactor.TV) {
                        Box(
                            modifier = if (isCompact) {
                                Modifier.fillMaxWidth().padding(vertical = 16.dp).height(1.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f))
                            } else {
                                Modifier.width(1.dp).height(160.dp).background(MaterialTheme.colorScheme.onBackground.copy(0.1f))
                            }
                        )
                        Column(
                            modifier = if (isCompact) Modifier.fillMaxWidth() else Modifier.fillMaxWidth(0.35f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                        Text(
                            "Or Scan with Phone",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, fontSize = 18.sp),
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Visible,
                            softWrap = false,
                            textAlign = TextAlign.Center
                        )

                        Spacer(Modifier.height(16.dp))

                        if (qrBitmap != null && serverInfo != null) {
                            Box(
                                modifier = Modifier
                                    .size(150.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color.White)
                                    .padding(4.dp)
                            ) {
                                Image(
                                    bitmap = qrBitmap!!.asImageBitmap(),
                                    contentDescription = "QR Code",
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            Spacer(Modifier.height(12.dp))

                            Text(
                                serverInfo!!.url,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = Color.Gray,
                                maxLines = 1,
                                overflow = TextOverflow.Visible,
                                softWrap = false,
                                textAlign = TextAlign.Center
                            )
                        } else {
                            CircularProgressIndicator(
                                modifier = Modifier.size(40.dp),
                                color = MaterialTheme.colorScheme.primary,
                                strokeWidth = 3.dp
                            )
                        }
                    }
                    }
                }

                if (deviceFormFactor != DeviceFormFactor.TV || isCompact) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        formAndQr()
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(40.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        formAndQr()
                    }
                }

                // Loading overlay
                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(Color.Black.copy(0.5f)),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

// =============================================================================
// STREMIO ACCOUNT SIGNUP / PASSWORD RESET
// =============================================================================

@Composable
private fun StremioSignupDialog(
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onRegister: (email: String, password: String, marketing: Boolean) -> Unit
) {
    val context = LocalContext.current
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var termsAccepted by remember { mutableStateOf(false) }
    var privacyAccepted by remember { mutableStateOf(false) }
    var marketingAccepted by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val emailFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(100)
        runCatching { emailFocusRequester.requestFocus() }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(rememberDialogWidth(520))
                .heightIn(max = 680.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(1.dp, MaterialTheme.colorScheme.onBackground.copy(0.1f), RoundedCornerShape(16.dp))
                .verticalScroll(rememberScrollState())
                .padding(28.dp)
        ) {
            Text(
                "Create Stremio account",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                "Create the same account you can use in Stremio, then connect it to Illumera automatically.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.Gray,
                modifier = Modifier.padding(top = 6.dp, bottom = 20.dp)
            )

            IntegrationTextField(
                value = email,
                onValueChange = { email = it; error = null },
                placeholder = "Email",
                keyboardType = KeyboardType.Email,
                focusRequester = emailFocusRequester,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            IntegrationTextField(
                value = password,
                onValueChange = { password = it; error = null },
                placeholder = "Password",
                isPassword = true,
                keyboardType = KeyboardType.Password,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            IntegrationTextField(
                value = confirmPassword,
                onValueChange = { confirmPassword = it; error = null },
                placeholder = "Confirm password",
                isPassword = true,
                keyboardType = KeyboardType.Password,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(18.dp))
            StremioConsentRow(
                checked = termsAccepted,
                onCheckedChange = { termsAccepted = it; error = null },
                label = "I agree to the Stremio Terms of Service",
                linkLabel = "View terms",
                onOpenLink = { openExternalUrl(context, "https://www.stremio.com/tos") }
            )
            StremioConsentRow(
                checked = privacyAccepted,
                onCheckedChange = { privacyAccepted = it; error = null },
                label = "I agree to the Stremio Privacy Policy",
                linkLabel = "View privacy policy",
                onOpenLink = { openExternalUrl(context, "https://www.stremio.com/privacy") }
            )
            StremioConsentRow(
                checked = marketingAccepted,
                onCheckedChange = { marketingAccepted = it },
                label = "Receive Stremio updates by email (optional)"
            )

            if (error != null) {
                Text(
                    error!!,
                    color = Color(0xFFEF4444),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 10.dp)
                )
            }

            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IntegrationButton(
                    text = "Cancel",
                    onClick = onDismiss,
                    enabled = !isLoading,
                    modifier = Modifier.weight(1f)
                )
                IntegrationButton(
                    text = if (isLoading) "Creating..." else "Create account",
                    onClick = {
                        val cleanEmail = email.trim()
                        error = when {
                            !android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches() -> "Enter a valid email address"
                            password.isBlank() -> "Enter a password"
                            password != confirmPassword -> "Passwords do not match"
                            !termsAccepted -> "Accept the Terms of Service to continue"
                            !privacyAccepted -> "Accept the Privacy Policy to continue"
                            else -> null
                        }
                        if (error == null) onRegister(cleanEmail, password, marketingAccepted)
                    },
                    enabled = !isLoading,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun StremioConsentRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    linkLabel: String? = null,
    onOpenLink: (() -> Unit)? = null
) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = checked, onCheckedChange = onCheckedChange)
            Spacer(Modifier.width(8.dp))
            Text(label, color = MaterialTheme.colorScheme.onBackground.copy(0.82f), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        }
        if (linkLabel != null && onOpenLink != null) {
            Text(
                linkLabel,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(start = 48.dp, top = 2.dp).clickable(onClick = onOpenLink)
            )
        }
    }
}

@Composable
private fun StremioPasswordResetDialog(
    initialEmail: String,
    deviceFormFactor: DeviceFormFactor,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var email by remember(initialEmail) { mutableStateOf(initialEmail) }
    var error by remember { mutableStateOf<String?>(null) }
    var resetUrl by remember { mutableStateOf<String?>(null) }
    val qrBitmap by produceState<Bitmap?>(initialValue = null, resetUrl, deviceFormFactor) {
        value = if (deviceFormFactor == DeviceFormFactor.TV) resetUrl?.let { generateQrCodeBitmap(it) } else null
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(rememberDialogWidth(460))
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(1.dp, MaterialTheme.colorScheme.onBackground.copy(0.1f), RoundedCornerShape(16.dp))
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "Reset Stremio password",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(8.dp))

            if (resetUrl == null) {
                Text(
                    "Enter the email for your Stremio account. Stremio will handle the reset in its browser flow.",
                    color = Color.Gray,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(18.dp))
                IntegrationTextField(
                    value = email,
                    onValueChange = { email = it; error = null },
                    placeholder = "Email",
                    keyboardType = KeyboardType.Email,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(error!!, color = Color(0xFFEF4444), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                }
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    IntegrationButton(text = "Cancel", onClick = onDismiss, modifier = Modifier.weight(1f))
                    IntegrationButton(
                        text = "Continue",
                        onClick = {
                            val cleanEmail = email.trim()
                            if (!android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
                                error = "Enter a valid email address"
                            } else {
                                val url = "https://www.strem.io/reset-password/${android.net.Uri.encode(cleanEmail)}"
                                if (deviceFormFactor == DeviceFormFactor.TV) {
                                    resetUrl = url
                                } else {
                                    openExternalUrl(context, url)
                                    onDismiss()
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                Text(
                    "Scan with your phone to open Stremio's password reset page.",
                    color = Color.Gray,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(18.dp))
                if (qrBitmap != null) {
                    Box(
                        modifier = Modifier.size(190.dp).clip(RoundedCornerShape(4.dp)).background(Color.White).padding(8.dp)
                    ) {
                        Image(bitmap = qrBitmap!!.asImageBitmap(), contentDescription = "Stremio password reset QR code", modifier = Modifier.fillMaxSize())
                    }
                } else {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(18.dp))
                IntegrationButton(text = "Close", onClick = onDismiss, modifier = Modifier.width(140.dp))
            }
        }
    }
}

// =============================================================================
// APPLE LOGIN DIALOG (QR/browser handoff to Stremio's hosted Apple OAuth page)
// =============================================================================

@Composable
private fun AppleLoginDialog(
    state: AppleLoginState,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    deviceFormFactor: DeviceFormFactor
) {
    val context = LocalContext.current
    val url = (state as? AppleLoginState.WaitingForUser)?.url
    val qrBitmap by produceState<Bitmap?>(initialValue = null, url, deviceFormFactor) {
        value = if (deviceFormFactor == DeviceFormFactor.TV) url?.let { generateQrCodeBitmap(it) } else null
    }

    LaunchedEffect(url, deviceFormFactor) {
        if (deviceFormFactor != DeviceFormFactor.TV && !url.isNullOrBlank()) openExternalUrl(context, url)
    }

    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .width(rememberDialogWidth(420))
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(1.dp, MaterialTheme.colorScheme.onBackground.copy(0.1f), RoundedCornerShape(16.dp))
                .padding(32.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "Sign in with Apple",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(8.dp))

                when (state) {
                    is AppleLoginState.WaitingForUser -> {
                        if (deviceFormFactor == DeviceFormFactor.TV) {
                            Text(
                                "Scan this code with your phone and finish Sign in with Apple. Illumera connects automatically when Stremio completes the handoff.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.Gray,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(20.dp))
                            if (qrBitmap != null) {
                                Box(
                                    modifier = Modifier.size(180.dp).clip(RoundedCornerShape(4.dp)).background(Color.White).padding(8.dp)
                                ) {
                                    Image(bitmap = qrBitmap!!.asImageBitmap(), contentDescription = "Apple login QR code", modifier = Modifier.fillMaxSize())
                                }
                            }
                        } else {
                            Text(
                                "Finish Sign in with Apple in your browser, then return here. Illumera will detect the completed login automatically.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.Gray,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(20.dp))
                            IntegrationButton(
                                text = "Open Browser",
                                onClick = { url?.let { openExternalUrl(context, it) } },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), color = MaterialTheme.colorScheme.primary, strokeWidth = 2.dp)
                        Spacer(Modifier.height(8.dp))
                        Text("Waiting for Apple login…", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    }
                    is AppleLoginState.Error -> {
                        Text(
                            state.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFEF4444),
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(20.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            IntegrationButton(text = "Retry", onClick = onRetry, modifier = Modifier.width(120.dp))
                            IntegrationButton(text = "Cancel", onClick = onDismiss, modifier = Modifier.width(120.dp))
                        }
                    }
                    else -> Unit
                }
            }
        }
    }
}

// =============================================================================
// FACEBOOK LOGIN DIALOG (QR handoff to Stremio's own OAuth page)
// =============================================================================

@Composable
private fun FacebookLoginDialog(
    state: FacebookLoginState,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    deviceFormFactor: DeviceFormFactor
) {
    val context = LocalContext.current
    val url = (state as? FacebookLoginState.WaitingForUser)?.url
    val qrBitmap by produceState<Bitmap?>(initialValue = null, url, deviceFormFactor) {
        value = if (deviceFormFactor == DeviceFormFactor.TV) url?.let { generateQrCodeBitmap(it) } else null
    }

    LaunchedEffect(url, deviceFormFactor) {
        if (deviceFormFactor != DeviceFormFactor.TV && !url.isNullOrBlank()) openExternalUrl(context, url)
    }

    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .width(rememberDialogWidth(420))
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(1.dp, MaterialTheme.colorScheme.onBackground.copy(0.1f), RoundedCornerShape(16.dp))
                .padding(32.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "Login with Facebook",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(8.dp))

                when (state) {
                    is FacebookLoginState.WaitingForUser -> {
                        if (deviceFormFactor == DeviceFormFactor.TV) {
                            Text(
                                "Scan this code with your phone, sign in with Facebook, then come back — this closes automatically.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.Gray,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(20.dp))
                            if (qrBitmap != null) {
                                Box(
                                    modifier = Modifier.size(180.dp).clip(RoundedCornerShape(4.dp)).background(Color.White).padding(8.dp)
                                ) {
                                    Image(bitmap = qrBitmap!!.asImageBitmap(), contentDescription = "Facebook login QR code", modifier = Modifier.fillMaxSize())
                                }
                            }
                        } else {
                            Text(
                                "Finish signing in with Facebook in your browser, then return here. Illumera will detect the completed login automatically.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.Gray,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(20.dp))
                            IntegrationButton(
                                text = "Open Browser",
                                onClick = { url?.let { openExternalUrl(context, it) } },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), color = MaterialTheme.colorScheme.primary, strokeWidth = 2.dp)
                        Spacer(Modifier.height(8.dp))
                        Text("Waiting for Facebook login…", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    }
                    is FacebookLoginState.Error -> {
                        Text(
                            state.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFEF4444),
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(20.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            IntegrationButton(text = "Retry", onClick = onRetry, modifier = Modifier.width(120.dp))
                            IntegrationButton(text = "Cancel", onClick = onDismiss, modifier = Modifier.width(120.dp))
                        }
                    }
                    else -> Unit
                }
            }
        }
    }
}

// =============================================================================
// STREMIO MANAGEMENT DIALOG
// =============================================================================

@Composable
private fun StremioManagementDialog(
    email: String,
    onDismiss: () -> Unit,
    onSyncAddons: () -> Unit,
    onResetAddons: () -> Unit,
    onSyncLibrary: () -> Unit,
    onPushAddons: () -> Unit,
    onExportData: () -> Unit,
    onSubscribeCalendar: () -> Unit,
    onChangePassword: () -> Unit,
    onDeleteAccount: () -> Unit,
    onDisconnect: () -> Unit,
    onResetSync: () -> Unit
) {
    val syncFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(100)
        runCatching { syncFocusRequester.requestFocus() }
    }

    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .width(rememberDialogWidth(400))
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(1.dp, MaterialTheme.colorScheme.onBackground.copy(0.1f), RoundedCornerShape(16.dp))
                .padding(24.dp)
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.9f).dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    "Stremio Account",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )

                Text(
                    email,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp)
                )

                Spacer(Modifier.height(24.dp))

                // Sync Addons
                ManagementMenuItem(
                    icon = Icons.Default.Sync,
                    title = "Add New Addons",
                    subtitle = "Install addons from your Stremio account. Nothing is removed",
                    onClick = onSyncAddons,
                    focusRequester = syncFocusRequester
                )

                Spacer(Modifier.height(12.dp))

                ManagementMenuItem(
                    icon = Icons.Default.RestartAlt,
                    title = "Reset Addons to Stremio",
                    subtitle = "Make this profile's addons match your account's, removing the others",
                    onClick = onResetAddons,
                    isDestructive = true
                )

                Spacer(Modifier.height(12.dp))

                // Sync Continue Watching
                ManagementMenuItem(
                    icon = Icons.Default.Sync,
                    title = "Sync Continue Watching",
                    subtitle = "Pull and push watch progress with your Stremio library",
                    onClick = onSyncLibrary
                )

                Spacer(Modifier.height(12.dp))

                // Push addon collection back to the account
                ManagementMenuItem(
                    icon = Icons.Default.Cloud,
                    title = "Push Addons to Stremio",
                    subtitle = "Replace your account's addon collection with this device's",
                    onClick = onPushAddons
                )

                Spacer(Modifier.height(12.dp))

                ManagementMenuItem(
                    icon = Icons.Default.Download,
                    title = "Export Stremio Data",
                    subtitle = "Request and download your Stremio account export",
                    onClick = onExportData
                )

                Spacer(Modifier.height(12.dp))

                ManagementMenuItem(
                    icon = Icons.Default.CalendarMonth,
                    title = "Subscribe to Calendar",
                    subtitle = "Open your Stremio release calendar subscription",
                    onClick = onSubscribeCalendar
                )

                Spacer(Modifier.height(12.dp))

                ManagementMenuItem(
                    icon = Icons.Default.Key,
                    title = "Change Password",
                    subtitle = "Open Stremio's password reset flow",
                    onClick = onChangePassword
                )

                Spacer(Modifier.height(12.dp))

                ManagementMenuItem(
                    icon = Icons.Default.DeleteForever,
                    title = "Delete Stremio Account",
                    subtitle = "Open Stremio's official account deletion instructions",
                    onClick = onDeleteAccount,
                    isDestructive = true
                )

                Spacer(Modifier.height(12.dp))

                ManagementMenuItem(
                    icon = Icons.Default.RestartAlt,
                    title = "Reset Stremio Sync",
                    subtitle = "Sign out, remove synced addons and forget sync history, then start over",
                    onClick = onResetSync,
                    isDestructive = true
                )

                Spacer(Modifier.height(12.dp))

                // Disconnect
                ManagementMenuItem(
                    icon = Icons.AutoMirrored.Filled.Logout,
                    title = "Log Out of Stremio",
                    subtitle = "Sign this profile out of its Stremio account",
                    onClick = onDisconnect,
                    isDestructive = true
                )

                Spacer(Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    IntegrationButton(
                        text = "Close",
                        onClick = onDismiss,
                        modifier = Modifier.width(100.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ManagementMenuItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    isDestructive: Boolean = false
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val scale by animateFloatAsState(if (isFocused) 1.02f else 1f)
    val bgColor by animateColorAsState(if (isFocused) MaterialTheme.colorScheme.onBackground.copy(0.1f) else MaterialTheme.colorScheme.onBackground.copy(0.05f))
    val iconColor = if (isDestructive) Color.Red else if (isFocused) MaterialTheme.colorScheme.primary else Color.Gray

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .scale(scale)
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .clickable(interactionSource = interactionSource, indication = null) { onClick() }
            .focusable(interactionSource = interactionSource)
            .padding(16.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(24.dp)
        )

        Spacer(Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = if (isDestructive) Color.Red else MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )
        }
    }
}

// =============================================================================
// EXTERNAL STREMIO ACCOUNT LINK
// =============================================================================

@Composable
private fun StremioExternalLinkDialog(
    title: String,
    url: String,
    deviceFormFactor: DeviceFormFactor,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val qrBitmap by produceState<Bitmap?>(initialValue = null, url, deviceFormFactor) {
        value = if (deviceFormFactor == DeviceFormFactor.TV) generateQrCodeBitmap(url) else null
    }

    LaunchedEffect(url, deviceFormFactor) {
        if (deviceFormFactor != DeviceFormFactor.TV) openExternalUrl(context, url)
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(rememberDialogWidth(440))
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(1.dp, MaterialTheme.colorScheme.onBackground.copy(0.1f), RoundedCornerShape(16.dp))
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.height(10.dp))

            if (deviceFormFactor == DeviceFormFactor.TV) {
                Text(
                    "Scan with your phone to continue on Stremio's website.",
                    color = Color.Gray,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(20.dp))
                if (qrBitmap != null) {
                    Box(
                        modifier = Modifier.size(190.dp).clip(RoundedCornerShape(4.dp)).background(Color.White).padding(8.dp)
                    ) {
                        Image(bitmap = qrBitmap!!.asImageBitmap(), contentDescription = "$title QR code", modifier = Modifier.fillMaxSize())
                    }
                } else {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(12.dp))
                Text(url, color = Color.Gray, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            } else {
                Text(
                    "Opened in your browser.",
                    color = Color.Gray,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(16.dp))
                IntegrationButton(
                    text = "Open Browser",
                    onClick = { openExternalUrl(context, url) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(20.dp))
            IntegrationButton(text = "Close", onClick = onDismiss, modifier = Modifier.width(130.dp))
        }
    }
}

// =============================================================================
// DISCONNECT CONFIRMATION DIALOG
// =============================================================================

/**
 * Confirmation for a destructive action. Initial focus is on Cancel so a stray D-pad
 * press can't confirm it.
 */
@Composable
internal fun DisconnectConfirmDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    title: String = "Log out of Stremio?",
    message: String = "This profile will be signed out of Stremio. Installed addons remain, but account sync stops until you sign in again.",
    confirmText: String = "Log Out"
) {
    val cancelFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(100)
        runCatching { cancelFocusRequester.requestFocus() }
    }

    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .width(rememberDialogWidth(350))
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(1.dp, MaterialTheme.colorScheme.onBackground.copy(0.1f), RoundedCornerShape(16.dp))
                .padding(24.dp)
        ) {
            Column {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )

                Spacer(Modifier.height(12.dp))

                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray
                )

                Spacer(Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    IntegrationButton(
                        text = "Cancel",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        focusRequester = cancelFocusRequester
                    )

                    IntegrationButton(
                        text = confirmText,
                        onClick = onConfirm,
                        isDestructive = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

// =============================================================================
// TMDB SETTINGS DIALOG
// =============================================================================

private val TMDB_LANGUAGE_OPTIONS: List<Pair<String, String>> = listOf(
    "Device Language" to "",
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
    "Chinese (Simplified)" to "zh-CN",
    "Chinese (Traditional)" to "zh-TW",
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
    "Telugu" to "te",
    "Afrikaans" to "af",
    "Albanian" to "sq",
    "Armenian" to "hy",
    "Azerbaijani" to "az",
    "Basque" to "eu",
    "Belarusian" to "be",
    "Bosnian" to "bs",
    "Catalan" to "ca",
    "Estonian" to "et",
    "Georgian" to "ka",
    "Icelandic" to "is",
    "Irish" to "ga",
    "Kannada" to "kn",
    "Kazakh" to "kk",
    "Latvian" to "lv",
    "Lithuanian" to "lt",
    "Macedonian" to "mk",
    "Malayalam" to "ml",
    "Mongolian" to "mn",
    "Slovenian" to "sl",
    "Swahili" to "sw",
    "Urdu" to "ur"
)

@Composable
private fun TmdbSettingsDialog(
    enabled: Boolean,
    language: String,
    onEnabledChange: (Boolean) -> Unit,
    onLanguageChange: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val toggleFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(100)
        runCatching { toggleFocusRequester.requestFocus() }
    }

    val selectedIndex = TMDB_LANGUAGE_OPTIONS.indexOfFirst { it.second == language }.coerceAtLeast(0)
    val listState = rememberLazyListState()
    val accentColor = MaterialTheme.colorScheme.primary

    LaunchedEffect(selectedIndex) {
        if (selectedIndex > 0) runCatching { listState.scrollToItem(selectedIndex) }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 65.dp)
                    .width(rememberDialogWidth(460))
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .border(1.dp, MaterialTheme.colorScheme.onBackground.copy(0.1f), RoundedCornerShape(16.dp))
                    .padding(24.dp)
            ) {
                Column {
                    Text(
                        "TMDB Settings",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    Text(
                        "Enrich metadata with localized info, cast, ratings, and more.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.Gray,
                        modifier = Modifier.padding(top = 4.dp)
                    )

                    Spacer(Modifier.height(24.dp))

                    // Enable/Disable toggle
                    TmdbToggleItem(
                        title = "Enable TMDB",
                        subtitle = "Fetch enhanced metadata from The Movie Database",
                        isEnabled = enabled,
                        onToggle = { onEnabledChange(!enabled) },
                        focusRequester = toggleFocusRequester
                    )

                    Spacer(Modifier.height(20.dp))

                    // Language section header
                    Text(
                        "Metadata Language",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = if (enabled) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onBackground.copy(0.4f)
                    )
                    Text(
                        "Titles, descriptions, and logos will use this language when available.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (enabled) Color.Gray else Color.Gray.copy(0.5f),
                        modifier = Modifier.padding(top = 2.dp, bottom = 12.dp)
                    )

                    // Scrollable language list
                    LazyColumn(
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp)
                    ) {
                        itemsIndexed(TMDB_LANGUAGE_OPTIONS) { _, (displayName, code) ->
                            val isSelected = code == language
                            val interactionSource = remember { MutableInteractionSource() }
                            val isFocused by interactionSource.collectIsFocusedAsState()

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
                                        width = if (isFocused) 1.dp else 0.dp,
                                        color = if (isFocused) accentColor else Color.Transparent,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .then(
                                        if (enabled) Modifier
                                            .clickable(interactionSource = interactionSource, indication = null) {
                                                onLanguageChange(code)
                                            }
                                            .focusable(interactionSource = interactionSource)
                                        else Modifier
                                    )
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isSelected) {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = null,
                                        tint = if (enabled) accentColor else Color.Gray,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                }
                                Text(
                                    text = displayName,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = when {
                                        !enabled -> MaterialTheme.colorScheme.onBackground.copy(0.3f)
                                        isSelected -> accentColor
                                        isFocused -> MaterialTheme.colorScheme.onBackground
                                        else -> MaterialTheme.colorScheme.onBackground.copy(0.7f)
                                    }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(20.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        IntegrationButton(
                            text = "Close",
                            onClick = onDismiss,
                            modifier = Modifier.width(100.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TmdbToggleItem(
    title: String,
    subtitle: String,
    isEnabled: Boolean,
    onToggle: () -> Unit,
    focusRequester: FocusRequester? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val scale by animateFloatAsState(if (isFocused) 1.02f else 1f)
    val bgColor by animateColorAsState(if (isFocused) MaterialTheme.colorScheme.onBackground.copy(0.1f) else MaterialTheme.colorScheme.onBackground.copy(0.05f))

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .scale(scale)
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .clickable(interactionSource = interactionSource, indication = null) { onToggle() }
            .focusable(interactionSource = interactionSource)
            .padding(16.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )
        }

        Spacer(Modifier.width(12.dp))

        // Toggle indicator
        Box(
            modifier = Modifier
                .size(width = 40.dp, height = 22.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(
                    if (isEnabled) MaterialTheme.colorScheme.onBackground.copy(0.6f)
                    else MaterialTheme.colorScheme.onBackground.copy(0.15f)
                ),
            contentAlignment = if (isEnabled) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .padding(2.dp)
                    .size(18.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (isEnabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground)
            )
        }
    }
}

// =============================================================================
// SHARED UI COMPONENTS
// =============================================================================

@Composable
private fun IntegrationTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    isPassword: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    focusRequester: FocusRequester? = null,
    onDone: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val isTv = remember(context) { detectDeviceFormFactor(context) == DeviceFormFactor.TV }
    val shellInteractionSource = remember { MutableInteractionSource() }
    val shellFocused by shellInteractionSource.collectIsFocusedAsState()
    val shellFocusRequester = remember { FocusRequester() }
    val inputFocusRequester = remember { FocusRequester() }
    var inputFocused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val isFocused = shellFocused || inputFocused

    LaunchedEffect(editing) {
        if (isTv && editing) {
            delay(50)
            runCatching { inputFocusRequester.requestFocus() }
        }
    }

    val borderBrush = if (isFocused) {
        Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primary))
    } else {
        SolidColor(MaterialTheme.colorScheme.onBackground.copy(0.1f))
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .then(if (isTv && focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .then(if (isTv) Modifier.focusRequester(shellFocusRequester) else Modifier)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(0.5f))
            .border(if (isFocused) 2.dp else 1.dp, borderBrush, RoundedCornerShape(8.dp))
            .then(
                if (isTv) {
                    Modifier
                        .clickable(interactionSource = shellInteractionSource, indication = null) { editing = true }
                        .focusable(interactionSource = shellInteractionSource)
                } else Modifier
            )
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (value.isEmpty()) {
            Text(
                if (isTv && shellFocused && !editing) "$placeholder · press OK to type" else placeholder,
                color = Color.Gray
            )
        }

        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = !isTv || editing,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onBackground),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            singleLine = true,
            visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboardType,
                imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next
            ),
            keyboardActions = KeyboardActions(
                onDone = {
                    if (isTv) {
                        editing = false
                        runCatching { shellFocusRequester.requestFocus() }
                    }
                    onDone?.invoke()
                }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(inputFocusRequester)
                .then(if (!isTv && focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .onFocusChanged {
                    inputFocused = it.isFocused
                    if (isTv && !it.isFocused) editing = false
                }
        )
    }
}

@Composable
private fun IntegrationButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isDestructive: Boolean = false,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val scale by animateFloatAsState(if (isFocused && enabled) 1.05f else 1f)

    val colors = buttonColors(
        focused = isFocused,
        emphasis = when {
            isDestructive -> ButtonEmphasis.Destructive
            else -> ButtonEmphasis.Normal
        },
        enabled = enabled
    )

    Box(
        modifier = modifier
            .height(50.dp)
            .scale(scale)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.container)
            .border(colors.borderWidth, colors.border, RoundedCornerShape(8.dp))
            .then(if (enabled) Modifier.clickable(interactionSource = interactionSource, indication = null) { onClick() } else Modifier)
            .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .then(if (enabled) Modifier.focusable(interactionSource = interactionSource) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = colors.content
        )
    }
}

// =============================================================================
// WUTCH.TV DIALOG
// =============================================================================

/**
 * Sign in to wutch.tv with email and password (the app then makes its own API key and
 * keeps only that), or paste a key from wutch.tv → Settings → Integrations.
 */
@Composable
private fun WutchDialog(
    username: String?,
    isBusy: Boolean,
    onConnect: (email: String, password: String, apiKey: String?) -> Unit,
    onSync: () -> Unit,
    onDisconnect: () -> Unit,
    onDismiss: () -> Unit,
    deviceFormFactor: DeviceFormFactor
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var useKey by remember(deviceFormFactor) { mutableStateOf(deviceFormFactor == DeviceFormFactor.TV) }
    var remoteServerInfo by remember { mutableStateOf<ServerInfo?>(null) }
    var remoteQrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var remoteError by remember { mutableStateOf<String?>(null) }
    val focusRequester = remember { FocusRequester() }
    val accentColor = MaterialTheme.colorScheme.primary
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val maxDialogHeight = (LocalConfiguration.current.screenHeightDp * 0.9f).dp
    val canConnect = !isBusy && if (useKey) apiKey.isNotBlank() else email.isNotBlank() && password.isNotBlank()
    val connect = { if (canConnect) onConnect(email, password, apiKey.takeIf { useKey }) }
    val remoteTextServer = remember { com.hereliesaz.illumera.remote_input.RemoteTextServerManager() }

    LaunchedEffect(username, useKey, deviceFormFactor) {
        delay(150)
        runCatching { focusRequester.requestFocus() }
        remoteTextServer.stopServer()
        remoteServerInfo = null
        remoteQrBitmap = null
        remoteError = null
        if (username == null && useKey && deviceFormFactor == DeviceFormFactor.TV) {
            val info = remoteTextServer.startServer(
                title = "Connect wutch.tv",
                prompt = "Open wutch.tv if needed, then paste your API key here. Illumera will connect automatically.",
                fieldLabel = "wutch.tv API key",
                helperUrl = "https://wutch.tv",
                helperLabel = "Open wutch.tv",
                secret = true
            ) { received ->
                val cleanKey = received.trim()
                apiKey = cleanKey
                if (cleanKey.isNotBlank()) onConnect("", "", cleanKey)
            }
            if (info != null) {
                remoteServerInfo = info
                remoteQrBitmap = generateQrCodeBitmap(info.url)
            } else {
                remoteError = "Could not start phone input. Check that the TV is connected to your network."
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { remoteTextServer.stopServer() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .width(rememberDialogWidth(460))
                    .heightIn(max = maxDialogHeight)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .border(1.dp, MaterialTheme.colorScheme.onBackground.copy(0.1f), RoundedCornerShape(16.dp))
                    .imePadding()
                    .padding(24.dp)
            ) {
                Column(modifier = Modifier.verticalScroll(scrollState)) {
                    Text(
                        "wutch.tv",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        "A free watch tracker. Your watchlist, what you're part-way through and your next episodes come in; progress, finished titles and watchlist changes go back.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.Gray,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    Spacer(Modifier.height(20.dp))

                    if (username != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = accentColor, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Signed in as $username", color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.bodyLarge)
                        }
                        Spacer(Modifier.height(24.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                            IntegrationButton(
                                text = if (isBusy) "Syncing..." else "Sync now",
                                onClick = onSync,
                                enabled = !isBusy,
                                modifier = Modifier.width(130.dp),
                                focusRequester = focusRequester
                            )
                            IntegrationButton(text = "Disconnect", onClick = onDisconnect, isDestructive = true, modifier = Modifier.width(130.dp))
                            IntegrationButton(text = "Close", onClick = onDismiss, modifier = Modifier.width(100.dp))
                        }
                    } else {
                        if (useKey) {
                            Text("API key", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = MaterialTheme.colorScheme.onBackground.copy(0.8f))
                            if (deviceFormFactor == DeviceFormFactor.TV) {
                                Text(
                                    "Scan with your phone. The page can open wutch.tv, then sends the pasted key straight back to this TV.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.Gray,
                                    modifier = Modifier.padding(top = 2.dp, bottom = 10.dp)
                                )
                                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    when {
                                        remoteQrBitmap != null && remoteServerInfo != null -> Box(
                                            modifier = Modifier.size(180.dp).clip(RoundedCornerShape(4.dp)).background(Color.White).padding(8.dp)
                                        ) {
                                            Image(
                                                bitmap = remoteQrBitmap!!.asImageBitmap(),
                                                contentDescription = "wutch.tv API-key transfer QR code",
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                        remoteError != null -> Text(
                                            remoteError!!,
                                            color = MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.bodySmall,
                                            textAlign = TextAlign.Center
                                        )
                                        else -> CircularProgressIndicator(modifier = Modifier.size(40.dp), color = accentColor, strokeWidth = 3.dp)
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    "Remote input is the default. Select the field below only if you want to type with the TV keyboard.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.Gray
                                )
                                Spacer(Modifier.height(8.dp))
                            } else {
                                Text(
                                    "Make one on wutch.tv under Settings → Integrations.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.Gray,
                                    modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
                                )
                            }
                            IntegrationTextField(
                                value = apiKey,
                                onValueChange = { apiKey = it },
                                placeholder = "Paste your wutch.tv API key",
                                isPassword = true,
                                keyboardType = KeyboardType.Password,
                                focusRequester = focusRequester,
                                onDone = connect
                            )
                        } else {
                            IntegrationTextField(
                                value = email,
                                onValueChange = { email = it },
                                placeholder = "Email",
                                keyboardType = KeyboardType.Email,
                                focusRequester = focusRequester
                            )
                            Spacer(Modifier.height(12.dp))
                            IntegrationTextField(
                                value = password,
                                onValueChange = { password = it },
                                placeholder = "Password",
                                isPassword = true,
                                keyboardType = KeyboardType.Password,
                                onDone = connect
                            )
                            Text(
                                "Your password isn't saved: illumera makes a wutch.tv API key for itself and keeps only that.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.Gray,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            IntegrationButton(
                                text = if (useKey) "Use password" else "Use API key",
                                onClick = { useKey = !useKey },
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f)
                            )
                            IntegrationButton(
                                text = if (isBusy) "Connecting..." else "Connect",
                                onClick = connect,
                                enabled = canConnect,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                            IntegrationButton(text = "Sign up", onClick = { openExternalUrl(context, "https://wutch.tv") }, modifier = Modifier.width(120.dp))
                            IntegrationButton(text = "Close", onClick = onDismiss, modifier = Modifier.width(100.dp))
                        }
                    }
                }
            }
        }
    }
}

// =============================================================================
// DEBRID DIALOG
// =============================================================================

/** " · Off", " · Expired" and the like, after a connected service's name. */
internal fun debridStateLabel(connection: DebridConnection): String = when {
    !connection.enabled -> " · Off"
    else -> when (val status = connection.status) {
        DebridAccountStatus.Expired -> " · Expired, not used"
        DebridAccountStatus.Rejected -> " · Key rejected, not used"
        is DebridAccountStatus.Active -> " · Active until " +
            java.text.DateFormat.getDateInstance().format(java.util.Date(status.untilMs))
        DebridAccountStatus.Unknown -> ""
    }
}

@Composable
private fun DebridDialog(
    connections: List<DebridConnection>,
    isConnecting: Boolean,
    onConnect: (DebridProvider, String) -> Unit,
    onDisconnect: (DebridProvider) -> Unit,
    onMakePrimary: (DebridProvider) -> Unit,
    onSetEnabled: (DebridProvider, Boolean) -> Unit,
    onCheckAccounts: () -> Unit,
    onDismiss: () -> Unit,
    deviceFormFactor: DeviceFormFactor
) {
    // Services not yet connected; the add form offers only these.
    val available = DebridProvider.entries.filter { p -> connections.none { it.provider == p } }
    var selectedProvider by remember { mutableStateOf(available.firstOrNull() ?: DebridProvider.REAL_DEBRID) }
    if (selectedProvider !in available && available.isNotEmpty()) selectedProvider = available.first()
    var apiKey by remember { mutableStateOf("") }
    var confirmDisconnect by remember { mutableStateOf<DebridProvider?>(null) }
    val focusRequester = remember { FocusRequester() }
    val accentColor = MaterialTheme.colorScheme.primary
    val context = LocalContext.current
    val debridScrollState = rememberScrollState()
    val maxDialogHeight = (LocalConfiguration.current.screenHeightDp * 0.9f).dp
    var remoteServerInfo by remember { mutableStateOf<ServerInfo?>(null) }
    var remoteQrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var remoteError by remember { mutableStateOf<String?>(null) }
    val remoteTextServer = remember { com.hereliesaz.illumera.remote_input.RemoteTextServerManager() }

    LaunchedEffect(Unit) {
        onCheckAccounts()
        delay(150)
        runCatching { focusRequester.requestFocus() }
    }

    confirmDisconnect?.let { provider ->
        DisconnectConfirmDialog(
            title = "Disconnect ${provider.displayName}?",
            message = "Its cloud library and cached-stream lookups stop for this profile until you connect it again.",
            confirmText = "Disconnect",
            onDismiss = { confirmDisconnect = null },
            onConfirm = {
                confirmDisconnect = null
                onDisconnect(provider)
            }
        )
    }

    LaunchedEffect(deviceFormFactor, selectedProvider, available.isEmpty()) {
        remoteTextServer.stopServer()
        remoteServerInfo = null
        remoteQrBitmap = null
        remoteError = null
        if (deviceFormFactor == DeviceFormFactor.TV && available.isNotEmpty()) {
            val providerAtStart = selectedProvider
            val info = remoteTextServer.startServer(
                title = "Connect ${providerAtStart.displayName}",
                prompt = "Open the provider page if needed, copy your API key, then paste it here. Illumera will connect automatically.",
                fieldLabel = "${providerAtStart.displayName} API key",
                helperUrl = providerAtStart.apiKeyUrl,
                helperLabel = "Open ${providerAtStart.displayName} API-key page",
                secret = true
            ) { received ->
                val cleanKey = received.trim()
                apiKey = cleanKey
                if (cleanKey.isNotBlank()) onConnect(providerAtStart, cleanKey)
            }
            if (info != null) {
                remoteServerInfo = info
                remoteQrBitmap = generateQrCodeBitmap(info.url)
            } else {
                remoteError = "Could not start phone input. Check that the TV is connected to your network."
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { remoteTextServer.stopServer() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .width(rememberDialogWidth(460))
                    .heightIn(max = maxDialogHeight)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .border(1.dp, MaterialTheme.colorScheme.onBackground.copy(0.1f), RoundedCornerShape(16.dp))
                    .imePadding()
                    .padding(24.dp)
            ) {
                Column(modifier = Modifier.verticalScroll(debridScrollState)) {
                    Text(
                        "Debrid Service",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        "Connect one or more debrid services to browse and stream their cloud storage from the Library. The primary service is the one Torrentio uses.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.Gray,
                        modifier = Modifier.padding(top = 4.dp)
                    )

                    Spacer(Modifier.height(20.dp))

                    connections.forEachIndexed { index, connection ->
                        val provider = connection.provider
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = accentColor, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "${provider.displayName}${connection.username?.let { " ($it)" } ?: ""}${if (index == 0) " · Primary" else ""}" +
                                    debridStateLabel(connection),
                                color = MaterialTheme.colorScheme.onBackground,
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                        ) {
                            if (index != 0) {
                                IntegrationButton(
                                    text = "Make primary",
                                    onClick = { onMakePrimary(provider) },
                                    modifier = Modifier.width(140.dp)
                                )
                            }
                            IntegrationButton(
                                text = if (connection.enabled) "Disable" else "Enable",
                                onClick = { onSetEnabled(provider, !connection.enabled) },
                                modifier = Modifier.width(100.dp)
                            )
                            IntegrationButton(
                                text = "Disconnect",
                                onClick = { confirmDisconnect = provider },
                                isDestructive = true,
                                modifier = Modifier.width(128.dp)
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                    }

                    if (available.isEmpty()) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            // Every service is connected; initial focus lands on the non-destructive action.
                            IntegrationButton(
                                text = "Close",
                                onClick = onDismiss,
                                modifier = Modifier.width(100.dp),
                                focusRequester = focusRequester
                            )
                        }
                    } else {
                        Text(
                            if (connections.isEmpty()) "Service" else "Add another service",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onBackground.copy(0.8f)
                        )
                        Spacer(Modifier.height(8.dp))

                        // Provider picker: wrapping chips, one per known debrid service.
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            available.forEach { provider ->
                                SettingToggleChip(
                                    label = provider.displayName,
                                    isChecked = selectedProvider == provider,
                                    onCheckedChange = { selectedProvider = provider }
                                )
                            }
                        }

                        Spacer(Modifier.height(16.dp))

                        if (deviceFormFactor == DeviceFormFactor.TV) {
                            Text("Send the API key from your phone", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = MaterialTheme.colorScheme.onBackground.copy(0.8f))
                            Text(
                                "Scan this QR code. The phone page can open ${selectedProvider.displayName}'s API-key page, then sends the pasted key directly back to this TV and connects automatically.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.Gray,
                                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
                            )
                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                when {
                                    remoteQrBitmap != null && remoteServerInfo != null -> Box(
                                        modifier = Modifier.size(180.dp).clip(RoundedCornerShape(4.dp)).background(Color.White).padding(8.dp)
                                    ) {
                                        Image(
                                            bitmap = remoteQrBitmap!!.asImageBitmap(),
                                            contentDescription = "${selectedProvider.displayName} API-key transfer QR code",
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    remoteError != null -> Text(
                                        remoteError!!,
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall,
                                        textAlign = TextAlign.Center
                                    )
                                    else -> CircularProgressIndicator(modifier = Modifier.size(40.dp), color = accentColor, strokeWidth = 3.dp)
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            Text("TV keyboard fallback", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = MaterialTheme.colorScheme.onBackground.copy(0.8f))
                            Text(
                                "The keyboard stays closed until you select this field and press OK.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.Gray,
                                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
                            )
                            IntegrationTextField(
                                value = apiKey,
                                onValueChange = { apiKey = it },
                                placeholder = "Enter your ${selectedProvider.displayName} API key",
                                isPassword = true,
                                keyboardType = KeyboardType.Password,
                                focusRequester = focusRequester,
                                modifier = Modifier.fillMaxWidth(),
                                onDone = { if (apiKey.isNotBlank() && !isConnecting) onConnect(selectedProvider, apiKey) }
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                                IntegrationButton(text = if (isConnecting) "Connecting..." else "Connect", onClick = { onConnect(selectedProvider, apiKey) }, enabled = apiKey.isNotBlank() && !isConnecting, modifier = Modifier.width(130.dp))
                                IntegrationButton(text = "Close", onClick = onDismiss, modifier = Modifier.width(100.dp))
                            }
                        } else {
                            Text("API Key", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = MaterialTheme.colorScheme.onBackground.copy(0.8f))
                            Spacer(Modifier.height(8.dp))
                            IntegrationTextField(
                                value = apiKey,
                                onValueChange = { apiKey = it },
                                placeholder = "Paste your ${selectedProvider.displayName} API key",
                                isPassword = true,
                                keyboardType = KeyboardType.Password,
                                focusRequester = focusRequester,
                                modifier = Modifier.fillMaxWidth(),
                                onDone = { if (apiKey.isNotBlank() && !isConnecting) onConnect(selectedProvider, apiKey) }
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                IntegrationButton(text = "Get API Key", onClick = { openExternalUrl(context, selectedProvider.apiKeyUrl) }, enabled = !isConnecting, modifier = Modifier.weight(1f))
                                IntegrationButton(text = if (isConnecting) "Connecting..." else "Connect", onClick = { onConnect(selectedProvider, apiKey) }, enabled = apiKey.isNotBlank() && !isConnecting, modifier = Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                IntegrationButton(text = "Close", onClick = onDismiss, modifier = Modifier.width(100.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TraktAuthDialog(
    isConnected: Boolean,
    authState: DeviceAuthState,
    reauthRequired: Boolean = false,
    lastSyncAtMs: Long? = null,
    lastError: String? = null,
    ratingWriteBack: Boolean = true,
    onRatingWriteBackChange: (Boolean) -> Unit = {},
    onSyncNow: () -> Unit = {},
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onDismiss: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    var confirmDisconnect by remember { mutableStateOf(false) }

    if (confirmDisconnect) {
        DisconnectConfirmDialog(
            title = "Disconnect Trakt?",
            message = "Scrobbling and Trakt sync stop for this profile until you connect again.",
            confirmText = "Disconnect",
            onDismiss = { confirmDisconnect = false },
            onConfirm = {
                confirmDisconnect = false
                onDisconnect()
            }
        )
    }

    LaunchedEffect(authState) {
        delay(200)
        runCatching { focusRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier
                    .width(rememberDialogWidth(460))
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .border(1.dp, MaterialTheme.colorScheme.onBackground.copy(0.1f), RoundedCornerShape(16.dp))
                    .padding(24.dp)
            ) {
                Text(
                    "Trakt",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    "Track what you watch automatically across all your apps.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray,
                    modifier = Modifier.padding(top = 4.dp)
                )

                Spacer(Modifier.height(24.dp))

                if (isConnected) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Connected to Trakt", color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.bodyLarge)
                    }
                    Text(
                        text = when {
                            lastSyncAtMs != null -> "Last full sync: " + android.text.format.DateUtils.getRelativeTimeSpanString(
                                lastSyncAtMs, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS
                            )
                            else -> "No full sync yet this session. Changes sync automatically."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    if (lastError != null) {
                        Text(
                            "Last sync problem: $lastError",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                    com.hereliesaz.illumera.ui.addons.VoidToggleRow(
                        "Send Love / Like / Don't like to Trakt as ratings",
                        ratingWriteBack,
                        { onRatingWriteBackChange(!ratingWriteBack) }
                    )
                    Text(
                        "Love = 10, Like = 8, Don't like = 2. Changing or clearing a verdict updates or removes the rating. Ratings you give on Trakt always update your verdicts here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray,
                        modifier = Modifier.padding(top = 4.dp)
                    )

                    Spacer(Modifier.height(24.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                    ) {
                        IntegrationButton(
                            text = "Sync now",
                            onClick = onSyncNow,
                            modifier = Modifier.width(120.dp)
                        )
                        IntegrationButton(
                            text = "Disconnect",
                            onClick = { confirmDisconnect = true },
                            isDestructive = true,
                            modifier = Modifier.width(130.dp)
                        )
                        // Initial focus lands on the non-destructive action.
                        IntegrationButton(
                            text = "Close",
                            onClick = onDismiss,
                            modifier = Modifier.width(100.dp),
                            focusRequester = focusRequester
                        )
                    }
                } else {
                    when (authState) {
                        is DeviceAuthState.Idle -> {
                            if (reauthRequired) {
                                Text(
                                    "Trakt no longer accepts this sign-in (it expired or was revoked). Connect again to resume syncing; changes made meanwhile are kept and sent afterwards.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Spacer(Modifier.height(12.dp))
                            }
                            Text(
                                "Connect your Trakt account to sync your watchlist, watch history, and scrobble playback.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onBackground.copy(0.7f)
                            )

                            Spacer(Modifier.height(24.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                            ) {
                                IntegrationButton(
                                    text = "Connect",
                                    onClick = onConnect,
                                    modifier = Modifier.width(130.dp),
                                    focusRequester = focusRequester
                                )
                                IntegrationButton(
                                    text = "Close",
                                    onClick = onDismiss,
                                    modifier = Modifier.width(100.dp)
                                )
                            }
                        }

                        is DeviceAuthState.WaitingForUser -> {
                            Text(
                                "Go to the URL below and enter the code:",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onBackground.copy(0.7f)
                            )

                            Spacer(Modifier.height(16.dp))

                            Text(
                                authState.verificationUrl,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary
                            )

                            Spacer(Modifier.height(16.dp))

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.onBackground.copy(0.08f), RoundedCornerShape(12.dp))
                                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(0.3f), RoundedCornerShape(12.dp))
                                    .padding(vertical = 16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    authState.userCode,
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 8.sp
                                    ),
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                            }

                            Spacer(Modifier.height(12.dp))

                            val qrBitmap by produceState<Bitmap?>(initialValue = null, authState.verificationUrl) {
                                value = generateQrCodeBitmap(authState.verificationUrl, 200)
                            }
                            if (qrBitmap != null) {
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Image(
                                        bitmap = qrBitmap!!.asImageBitmap(),
                                        contentDescription = "QR Code",
                                        modifier = Modifier.size(120.dp)
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                            }

                            Text(
                                "Waiting for authorization...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onBackground.copy(0.5f)
                            )

                            Spacer(Modifier.height(16.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                IntegrationButton(
                                    text = "Cancel",
                                    onClick = onDismiss,
                                    modifier = Modifier.width(100.dp),
                                    focusRequester = focusRequester
                                )
                            }
                        }

                        is DeviceAuthState.Success -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Successfully connected!", color = MaterialTheme.colorScheme.onBackground, style = MaterialTheme.typography.bodyLarge)
                            }

                            Spacer(Modifier.height(24.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                IntegrationButton(
                                    text = "Done",
                                    onClick = onDismiss,
                                    modifier = Modifier.width(100.dp),
                                    focusRequester = focusRequester
                                )
                            }
                        }

                        is DeviceAuthState.Error -> {
                            Text(authState.message, style = MaterialTheme.typography.bodyMedium, color = Color.Red.copy(0.8f))

                            Spacer(Modifier.height(24.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                            ) {
                                IntegrationButton(text = "Retry", onClick = onConnect, modifier = Modifier.width(100.dp), focusRequester = focusRequester)
                                IntegrationButton(text = "Close", onClick = onDismiss, modifier = Modifier.width(100.dp))
                            }
                        }

                        is DeviceAuthState.NotConfigured -> {
                            Text(
                                "This build has no Trakt connection configured — Trakt now requires " +
                                    "a paid VIP subscription just to register a developer app, so this " +
                                    "isn't something a Retry can fix.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.Red.copy(0.8f)
                            )

                            Spacer(Modifier.height(16.dp))

                            Text(
                                "Free alternative: enable Trakt Scrobbling at stremio.com/acc-settings, " +
                                    "then connect your Stremio account here and sync addons — your Trakt " +
                                    "watchlist, history, and recommendations will come in as catalogs.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onBackground.copy(0.7f)
                            )

                            Spacer(Modifier.height(24.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                IntegrationButton(text = "Close", onClick = onDismiss, modifier = Modifier.width(100.dp), focusRequester = focusRequester)
                            }
                        }

                        is DeviceAuthState.Expired -> {
                            Text("The authorization code has expired. Please try again.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground.copy(0.7f))

                            Spacer(Modifier.height(24.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                            ) {
                                IntegrationButton(text = "Retry", onClick = onConnect, modifier = Modifier.width(100.dp), focusRequester = focusRequester)
                                IntegrationButton(text = "Close", onClick = onDismiss, modifier = Modifier.width(100.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}



private fun openExternalUrl(context: android.content.Context, url: String) =
    context.openInAppBrowser(url)
