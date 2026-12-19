package com.hereliesaz.illumera.ui.profiles

import com.hereliesaz.illumera.ui.browser.openInAppBrowser
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hereliesaz.illumera.ui.audio.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.hereliesaz.illumera.ui.settings.ThemeEditorScreen
import com.hereliesaz.illumera.R
import com.hereliesaz.illumera.ui.components.buttonColors
import com.hereliesaz.illumera.data.model.ProfileEntity
import com.hereliesaz.illumera.data.model.ThemeEntity
import com.hereliesaz.illumera.ui.addons.VoidButton
import com.hereliesaz.illumera.ui.addons.VoidInput
import com.hereliesaz.illumera.ui.components.CenterCarouselRow
import com.hereliesaz.illumera.ui.home.DpadRepeatGate
import com.hereliesaz.illumera.remote_input.IntegrationServerManager
import com.hereliesaz.illumera.remote_input.ServerInfo
import com.hereliesaz.illumera.ui.util.generateQrCodeBitmap
import com.hereliesaz.illumera.ui.util.rememberDialogWidth
import com.hereliesaz.illumera.ui.util.rememberIsTvDevice
import com.hereliesaz.illumera.ui.theme.DefaultThemes
import com.hereliesaz.illumera.ui.theme.LumeraTheme
import com.hereliesaz.illumera.ui.theme.ThemeManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.hereliesaz.illumera.data.profile.ForkCategory
import com.hereliesaz.illumera.data.profile.ProfileConfigurationManager
import kotlinx.coroutines.launch
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.ui.platform.LocalContext

private const val PROFILE_HORIZONTAL_REPEAT_INTERVAL_MS = 150L

@Composable
fun ProfileScreen(
    profiles: List<ProfileEntity>,
    onProfileSelected: (ProfileEntity) -> Unit,
    viewModel: ProfileViewModel = hiltViewModel()
) {
    val wizardStep by viewModel.wizardStep.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {

        // FIX: If loading, just show black background (or nothing)
        // This prevents the "WelcomeView" from flashing briefly.
        if (!isLoading) {
            AnimatedContent(
                targetState = wizardStep,
                transitionSpec = { fadeIn(tween(500)) togetherWith fadeOut(tween(300)) },
                label = "ProfileFlow"
            ) { step ->
                when (step) {
                    0 -> {
                        // ZERO STATE or SELECTOR
                        if (profiles.isEmpty()) {
                            WelcomeView(onStart = { viewModel.startWizard() })
                        } else {
                            ProfileSelectorView(
                                profiles = profiles,
                                onSelect = onProfileSelected,
                                onAdd = { viewModel.startWizard() },
                                onEdit = { viewModel.startEditWizard(it) },
                                onDelete = { viewModel.deleteProfile(it.id) },
                                viewModel = viewModel
                            )
                        }
                    }
                    1 -> WizardNameStep(
                        initialName = viewModel.tempName,
                        onNext = { viewModel.setWizardName(it) },
                        onCancel = { viewModel.cancelWizard() }
                    )
                    2 -> WizardAvatarStep(
                        onNext = { viewModel.setWizardAvatar(it) },
                        onBack = { viewModel.goBackStep() }
                    )
                    3 -> WizardThemeStep(
                        onFinish = { viewModel.setWizardTheme(it) },
                        onBack = { viewModel.goBackStep() }
                    )
                }
            }
        }

    }
}


// --- 1. WELCOME VIEW ---
@Composable
fun WelcomeView(onStart: () -> Unit) {
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { requester.requestFocus() } }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "WELCOME TO ILLUMERA",
            style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 4.sp),
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
        Spacer(Modifier.height(16.dp))
        Text(
            "Your cinematic universe awaits.",
            style = MaterialTheme.typography.titleMedium,
            color = Color.Gray
        )
        Spacer(Modifier.height(48.dp))

        VoidButton(
            text = "Create First Profile",
            onClick = onStart,
            modifier = Modifier.width(250.dp),
            focusRequester = requester
        )
    }
}

// --- 2. SELECTOR VIEW ---
@Composable
fun ProfileSelectorView(
    profiles: List<ProfileEntity>,
    onSelect: (ProfileEntity) -> Unit,
    onAdd: () -> Unit,
    onEdit: (ProfileEntity) -> Unit,
    onDelete: (ProfileEntity) -> Unit,
    viewModel: ProfileViewModel
) {
    var activeProfileForOptions by remember { mutableStateOf<ProfileEntity?>(null) }
    var setupTargetProfile by remember { mutableStateOf<ProfileEntity?>(null) }
    var showSetupChoiceDialog by remember { mutableStateOf(false) }
    var showCopyFromDialog by remember { mutableStateOf(false) }
    var showScratchConfirmDialog by remember { mutableStateOf(false) }
    var showStremioConnectDialog by remember { mutableStateOf(false) }
    var showNewProfileChoice by remember { mutableStateOf(false) }
    var showForkSourceDialog by remember { mutableStateOf(false) }
    var forkSource by remember { mutableStateOf<ProfileEntity?>(null) }
    var forkError by remember { mutableStateOf<String?>(null) }
    val isInitializingProfile by viewModel.isInitializingProfile.collectAsStateWithLifecycle()
    val setupSocialLoginState by viewModel.setupSocialLoginState.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "WHO IS WATCHING?",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground
        )

        Spacer(Modifier.height(50.dp))

        // Static centered row (no scrolling)
        val focusRequesters = remember(profiles.size) { 
            List(profiles.size) { FocusRequester() } 
        }
        
        // Request focus on first profile
        LaunchedEffect(profiles.size, activeProfileForOptions) {
            if (profiles.isNotEmpty() && activeProfileForOptions == null) {
                delay(100)
                runCatching { focusRequesters[0].requestFocus() }
            }
        }
        
        // Centered and non-scrolling on TV/wide screens (deliberate), but on a phone-width
        // screen 2+ profile cards (120dp each, 32dp gaps) plus the Add card can exceed the
        // screen width with nothing to bring the rest into view — so scroll there instead.
        val isCompactProfiles = LocalConfiguration.current.screenWidthDp < 600
        Row(
            modifier = if (isCompactProfiles) Modifier.horizontalScroll(rememberScrollState()) else Modifier,
            horizontalArrangement = Arrangement.spacedBy(32.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            profiles.forEachIndexed { index, profile ->
                ProfileCard(
                    profile = profile,
                    onClick = {
                        if (isInitializingProfile) return@ProfileCard
                        if (viewModel.needsInitialSetup(profile.id)) {
                            val hasCopySource = profiles.any { it.id != profile.id }
                            if (!hasCopySource) {
                                setupTargetProfile = profile
                                showStremioConnectDialog = true
                            } else {
                                setupTargetProfile = profile
                                showSetupChoiceDialog = true
                            }
                        } else {
                            onSelect(profile)
                        }
                    },
                    onEdit = { activeProfileForOptions = profile },
                    focusRequester = focusRequesters[index]
                )
            }

            // Only show Add button while under the profile cap
            if (profiles.size < ProfileConfigurationManager.MAX_PROFILES) {
                AddProfileCard(onClick = { showNewProfileChoice = true })
            }
        }
    }

    if (activeProfileForOptions != null) {
        ProfileOptionsDialog(
            profile = activeProfileForOptions!!,
            onDismiss = { activeProfileForOptions = null },
            onEdit = {
                onEdit(activeProfileForOptions!!)
                activeProfileForOptions = null
            },
            onDelete = {
                onDelete(activeProfileForOptions!!)
                activeProfileForOptions = null
            }
        )
    }

    if (showNewProfileChoice) {
        NewProfileChoiceDialog(
            canFork = profiles.isNotEmpty(),
            onNewProfile = {
                showNewProfileChoice = false
                onAdd()
            },
            onFork = {
                showNewProfileChoice = false
                forkError = null
                showForkSourceDialog = true
            },
            onDismiss = { showNewProfileChoice = false }
        )
    }

    if (showForkSourceDialog) {
        ForkSourceDialog(
            profiles = profiles,
            onSelect = { source ->
                showForkSourceDialog = false
                forkSource = source
            },
            onBack = {
                showForkSourceDialog = false
                showNewProfileChoice = true
            },
            onDismiss = { showForkSourceDialog = false }
        )
    }

    val forkSourceProfile = forkSource
    if (forkSourceProfile != null) {
        val sourceHasStremioAccount by produceState(initialValue = true, forkSourceProfile.id) {
            value = withContext(Dispatchers.IO) { viewModel.hasStremioAccount(forkSourceProfile.id) }
        }
        ForkOptionsDialog(
            sourceName = forkSourceProfile.name,
            sourceHasStremioAccount = sourceHasStremioAccount,
            isLoading = isInitializingProfile,
            errorMessage = forkError,
            onFork = { name, categories ->
                forkError = null
                viewModel.forkProfile(forkSourceProfile.id, name, categories) { result ->
                    result.fold(
                        // Back to the picker: the fork isn't signed in or selected.
                        onSuccess = { forkSource = null },
                        onFailure = { forkError = it.message ?: "Couldn't fork the profile." }
                    )
                }
            },
            onBack = {
                forkSource = null
                showForkSourceDialog = true
            },
            onDismiss = { forkSource = null }
        )
    }

    val setupTarget = setupTargetProfile
    if (showSetupChoiceDialog && setupTarget != null) {
        val sourceProfiles = profiles.filter { it.id != setupTarget.id }
        ProfileInitialSetupDialog(
            profileName = setupTarget.name,
            canCopy = sourceProfiles.isNotEmpty(),
            isLoading = isInitializingProfile,
            onCopy = {
                showSetupChoiceDialog = false
                showCopyFromDialog = true
            },
            onStartScratch = {
                showSetupChoiceDialog = false
                showScratchConfirmDialog = true
            },
            onDismiss = {
                showSetupChoiceDialog = false
                setupTargetProfile = null
            }
        )
    }

    if (showCopyFromDialog && setupTarget != null) {
        val sourceProfiles = profiles.filter { it.id != setupTarget.id }
        CopyProfileSelectionDialog(
            targetProfileName = setupTarget.name,
            sourceProfiles = sourceProfiles,
            isLoading = isInitializingProfile,
            onSelectProfile = { sourceProfile ->
                viewModel.initializeProfileByCopy(setupTarget.id, sourceProfile.id) {
                    showCopyFromDialog = false
                    setupTargetProfile = null
                    onSelect(setupTarget)
                }
            },
            onBack = {
                showCopyFromDialog = false
                showSetupChoiceDialog = true
            },
            onDismiss = {
                showCopyFromDialog = false
                setupTargetProfile = null
            }
        )
    }

    if (showScratchConfirmDialog && setupTarget != null) {
        ScratchConfirmDialog(
            profileName = setupTarget.name,
            isLoading = isInitializingProfile,
            onConfirm = {
                showScratchConfirmDialog = false
                showStremioConnectDialog = true
            },
            onBack = {
                showScratchConfirmDialog = false
                showSetupChoiceDialog = true
            },
            onDismiss = {
                showScratchConfirmDialog = false
                setupTargetProfile = null
            }
        )
    }

    if (showStremioConnectDialog && setupTarget != null) {
        StremioConnectDialog(
            profileName = setupTarget.name,
            isLoading = isInitializingProfile,
            socialLoginState = setupSocialLoginState,
            onSkip = {
                viewModel.resetSetupSocialLoginState()
                viewModel.initializeProfileFromScratch(setupTarget.id) {
                    showStremioConnectDialog = false
                    setupTargetProfile = null
                    onSelect(setupTarget)
                }
            },
            onConnect = { email, password, useAccountAvatar, onError ->
                viewModel.initializeProfileFromScratchWithStremio(
                    setupTarget.id,
                    email,
                    password,
                    useAccountAvatar
                ) { success, message ->
                    if (success) {
                        showStremioConnectDialog = false
                        setupTargetProfile = null
                        onSelect(setupTarget)
                    } else {
                        onError(message ?: "Couldn't connect to Stremio.")
                    }
                }
            },
            onFacebookLogin = { useAccountAvatar ->
                viewModel.initializeProfileFromScratchWithFacebook(
                    setupTarget.id,
                    useAccountAvatar
                ) { success, _ ->
                    if (success) {
                        showStremioConnectDialog = false
                        setupTargetProfile = null
                        onSelect(setupTarget)
                    }
                }
            },
            onAppleLogin = { useAccountAvatar ->
                viewModel.initializeProfileFromScratchWithApple(
                    setupTarget.id,
                    useAccountAvatar
                ) { success, _ ->
                    if (success) {
                        showStremioConnectDialog = false
                        setupTargetProfile = null
                        onSelect(setupTarget)
                    }
                }
            },
            onResetSocialLogin = { viewModel.resetSetupSocialLoginState() },
            onDismiss = {
                viewModel.resetSetupSocialLoginState()
                viewModel.initializeProfileFromScratch(setupTarget.id) {
                    showStremioConnectDialog = false
                    setupTargetProfile = null
                    onSelect(setupTarget)
                }
            }
        )
    }
}

@Composable
private fun NewProfileChoiceDialog(
    canFork: Boolean,
    onNewProfile: () -> Unit,
    onFork: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .width(rememberDialogWidth(520))
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(2.dp, Color(0xFF333333), RoundedCornerShape(24.dp))
                .padding(32.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Add Profile",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(24.dp))
                VoidButton(text = "New Profile", onClick = onNewProfile, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                VoidButton(
                    text = if (canFork) "Fork from Existing" else "No Profile To Fork",
                    onClick = onFork,
                    enabled = canFork,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                VoidButton(text = "Cancel", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun ForkSourceDialog(
    profiles: List<ProfileEntity>,
    onSelect: (ProfileEntity) -> Unit,
    onBack: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .width(rememberDialogWidth(560))
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(2.dp, Color(0xFF333333), RoundedCornerShape(24.dp))
                .padding(32.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Fork from Existing",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Which profile should the new one start from?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray
                )
                Spacer(Modifier.height(20.dp))
                profiles.forEach { profile ->
                    VoidButton(text = profile.name, onClick = { onSelect(profile) }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                }
                VoidButton(text = "Back", onClick = onBack, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun ForkOptionsDialog(
    sourceName: String,
    sourceHasStremioAccount: Boolean,
    isLoading: Boolean,
    errorMessage: String?,
    onFork: (name: String, categories: Set<ForkCategory>) -> Unit,
    onBack: () -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember(sourceName) { mutableStateOf("$sourceName (copy)") }
    var selected by remember { mutableStateOf(ForkCategory.ALL) }

    Dialog(onDismissRequest = { if (!isLoading) onDismiss() }) {
        Box(
            modifier = Modifier
                .width(rememberDialogWidth(600))
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(2.dp, Color(0xFF333333), RoundedCornerShape(24.dp))
                .padding(32.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Fork \"$sourceName\"",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Everything you leave checked is copied in full, so there is nothing to sign in to again.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(16.dp))
                ProfileWizardTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = "Profile name",
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))

                ForkCategory.entries.forEach { category ->
                    val checked = category in selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !isLoading) {
                                selected = if (checked) selected - category else selected + category
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = {
                                if (!isLoading) selected = if (it) selected + category else selected - category
                            },
                            enabled = !isLoading
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(
                                text = category.label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = category.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.Gray
                            )
                        }
                    }
                }

                if (!sourceHasStremioAccount && ForkCategory.STREMIO_ACCOUNT in selected) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "\"$sourceName\" isn't signed in to Stremio, so there is no account to carry over.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFFB74D)
                    )
                }
                if (errorMessage != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Spacer(Modifier.height(20.dp))
                if (isLoading) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text(text = "Forking profile…", style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
                } else {
                    VoidButton(
                        text = "Fork Profile",
                        onClick = { onFork(name, selected) },
                        enabled = name.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    VoidButton(text = "Back", onClick = onBack, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun ProfileInitialSetupDialog(
    profileName: String,
    canCopy: Boolean,
    isLoading: Boolean,
    onCopy: () -> Unit,
    onStartScratch: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .width(rememberDialogWidth(520))
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(2.dp, Color(0xFF333333), RoundedCornerShape(24.dp))
                .padding(32.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Set Up \"$profileName\"",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "Choose how this profile should start.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray
                )
                Spacer(Modifier.height(24.dp))

                VoidButton(
                    text = if (canCopy) "Copy From Another Profile" else "No Profile Available To Copy",
                    onClick = onCopy,
                    enabled = canCopy && !isLoading,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                VoidButton(
                    text = "Start From Scratch",
                    onClick = onStartScratch,
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                VoidButton(
                    text = "Cancel",
                    onClick = onDismiss,
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun CopyProfileSelectionDialog(
    targetProfileName: String,
    sourceProfiles: List<ProfileEntity>,
    isLoading: Boolean,
    onSelectProfile: (ProfileEntity) -> Unit,
    onBack: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .width(rememberDialogWidth(560))
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(2.dp, Color(0xFF333333), RoundedCornerShape(24.dp))
                .padding(32.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Copy Configuration",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Select the profile to copy into \"$targetProfileName\".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray
                )
                Spacer(Modifier.height(20.dp))

                if (sourceProfiles.isEmpty()) {
                    Text(
                        text = "No available profiles to copy.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.Gray
                    )
                } else {
                    sourceProfiles.forEach { sourceProfile ->
                        VoidButton(
                            text = sourceProfile.name,
                            onClick = { onSelectProfile(sourceProfile) },
                            enabled = !isLoading,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                }

                VoidButton(
                    text = "Back",
                    onClick = onBack,
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun ScratchConfirmDialog(
    profileName: String,
    isLoading: Boolean,
    onConfirm: () -> Unit,
    onBack: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .width(rememberDialogWidth(520))
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(2.dp, Color(0xFF333333), RoundedCornerShape(24.dp))
                .padding(32.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Start From Scratch?",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "\"$profileName\" will start with no addons, no integrations, and a fresh home setup.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray
                )
                Spacer(Modifier.height(24.dp))
                VoidButton(
                    text = "Yes, Start Fresh",
                    onClick = onConfirm,
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                VoidButton(
                    text = "Back",
                    onClick = onBack,
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun StremioConnectDialog(
    profileName: String,
    isLoading: Boolean,
    socialLoginState: SetupSocialLoginState,
    onSkip: () -> Unit,
    onConnect: (email: String, password: String, useAccountAvatar: Boolean, onError: (String) -> Unit) -> Unit,
    onFacebookLogin: (useAccountAvatar: Boolean) -> Unit,
    onAppleLogin: (useAccountAvatar: Boolean) -> Unit,
    onResetSocialLogin: () -> Unit,
    onDismiss: () -> Unit
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var useAccountAvatar by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val isTvDevice = rememberIsTvDevice()
    var serverInfo by remember { mutableStateOf<ServerInfo?>(null) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val serverManager = remember { IntegrationServerManager() }
    val scope = rememberCoroutineScope()
    val currentOnConnect by rememberUpdatedState(onConnect)
    val currentUseAccountAvatar by rememberUpdatedState(useAccountAvatar)

    LaunchedEffect(isTvDevice, socialLoginState) {
        if (isTvDevice && socialLoginState is SetupSocialLoginState.Idle) {
            val info = serverManager.startServer { receivedEmail, receivedPassword ->
                scope.launch {
                    currentOnConnect(
                        receivedEmail,
                        receivedPassword,
                        currentUseAccountAvatar
                    ) { errorMessage = it }
                }
            }
            if (info != null) {
                serverInfo = info
                qrBitmap = generateQrCodeBitmap(info.url)
            }
        } else {
            serverManager.stopServer()
            serverInfo = null
            qrBitmap = null
        }
    }

    DisposableEffect(Unit) {
        onDispose { serverManager.stopServer() }
    }

    when (val socialState = socialLoginState) {
        is SetupSocialLoginState.WaitingForUser -> {
            SetupSocialLoginDialog(
                provider = socialState.provider,
                url = socialState.url,
                errorMessage = null,
                onRetry = {
                    when (socialState.provider) {
                        SetupSocialProvider.FACEBOOK -> onFacebookLogin(useAccountAvatar)
                        SetupSocialProvider.APPLE -> onAppleLogin(useAccountAvatar)
                    }
                },
                onBack = onResetSocialLogin
            )
            return
        }
        is SetupSocialLoginState.Error -> {
            SetupSocialLoginDialog(
                provider = socialState.provider,
                url = null,
                errorMessage = socialState.message,
                onRetry = {
                    when (socialState.provider) {
                        SetupSocialProvider.FACEBOOK -> onFacebookLogin(useAccountAvatar)
                        SetupSocialProvider.APPLE -> onAppleLogin(useAccountAvatar)
                    }
                },
                onBack = onResetSocialLogin
            )
            return
        }
        SetupSocialLoginState.Idle -> Unit
    }

    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .width(rememberDialogWidth(560))
                .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.9f).dp)
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(2.dp, Color(0xFF333333), RoundedCornerShape(24.dp))
                .verticalScroll(rememberScrollState())
                .padding(32.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Connect Stremio",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "Log in to automatically pull \"$profileName\"'s addons and library from your Stremio account.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(24.dp))

                ProfileWizardTextField(
                    value = email,
                    onValueChange = { email = it; errorMessage = null },
                    placeholder = "Email",
                    keyboardType = KeyboardType.Email,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                ProfileWizardTextField(
                    value = password,
                    onValueChange = { password = it; errorMessage = null },
                    placeholder = "Password",
                    isPassword = true,
                    keyboardType = KeyboardType.Password,
                    modifier = Modifier.fillMaxWidth(),
                    onDone = {
                        if (email.isNotBlank() && password.isNotBlank() && !isLoading) {
                            onConnect(email, password, useAccountAvatar) { errorMessage = it }
                        }
                    }
                )

                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !isLoading) { useAccountAvatar = !useAccountAvatar }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = useAccountAvatar,
                        onCheckedChange = { if (!isLoading) useAccountAvatar = it },
                        enabled = !isLoading
                    )
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Use my connected account avatar if available",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Uses the Stremio avatar returned after email, Facebook, or Apple sign-in.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray
                        )
                    }
                }

                if (errorMessage != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = errorMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFF6B6B)
                    )
                }

                Spacer(Modifier.height(20.dp))
                VoidButton(
                    text = if (isLoading) "Connecting…" else "Connect with Email & Password",
                    onClick = { onConnect(email, password, useAccountAvatar) { errorMessage = it } },
                    enabled = !isLoading && email.isNotBlank() && password.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                VoidButton(
                    text = "Continue with Facebook",
                    onClick = { onFacebookLogin(useAccountAvatar) },
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                VoidButton(
                    text = "Sign in with Apple",
                    onClick = { onAppleLogin(useAccountAvatar) },
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth()
                )

                if (isTvDevice) {
                    Spacer(Modifier.height(22.dp))
                    Text(
                        text = "Or enter your Stremio credentials on your phone",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(10.dp))
                    val info = serverInfo
                    val qr = qrBitmap
                    if (info != null && qr != null) {
                        Box(
                            modifier = Modifier
                                .size(150.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.White)
                                .padding(4.dp)
                        ) {
                            Image(
                                bitmap = qr.asImageBitmap(),
                                contentDescription = "Open Stremio credential sign-in on phone",
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Scan the QR code and enter your Stremio email and password on your phone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray,
                            textAlign = TextAlign.Center
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.dp
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))
                VoidButton(
                    text = "Skip for now",
                    onClick = onSkip,
                    enabled = !isLoading,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun SetupSocialLoginDialog(
    provider: SetupSocialProvider,
    url: String?,
    errorMessage: String?,
    onRetry: () -> Unit,
    onBack: () -> Unit
) {
    val isTvDevice = rememberIsTvDevice()
    val context = LocalContext.current
    val qrBitmap by produceState<Bitmap?>(initialValue = null, url, isTvDevice) {
        value = if (isTvDevice) url?.let { generateQrCodeBitmap(it) } else null
    }

    LaunchedEffect(url, isTvDevice) {
        if (!isTvDevice && !url.isNullOrBlank()) {
            context.openInAppBrowser(url)
        }
    }

    Dialog(onDismissRequest = onBack) {
        Column(
            modifier = Modifier
                .width(rememberDialogWidth(440))
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(2.dp, Color(0xFF333333), RoundedCornerShape(24.dp))
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = if (provider == SetupSocialProvider.APPLE) "Sign in with Apple" else "Continue with Facebook",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(12.dp))

            if (errorMessage != null) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFFF6B6B),
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(20.dp))
                VoidButton(
                    text = "Retry",
                    onClick = onRetry,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                VoidButton(
                    text = "Back",
                    onClick = onBack,
                    modifier = Modifier.fillMaxWidth()
                )
                return@Column
            }

            if (isTvDevice) {
                Text(
                    text = "Scan this code with your phone and complete the ${provider.displayName} sign-in. illumera will continue automatically.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(18.dp))
                if (qrBitmap != null) {
                    Box(
                        modifier = Modifier
                            .size(180.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White)
                            .padding(6.dp)
                    ) {
                        Image(
                            bitmap = qrBitmap!!.asImageBitmap(),
                            contentDescription = "${provider.displayName} sign-in QR code",
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                } else {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            } else {
                Text(
                    text = "Finish the ${provider.displayName} sign-in in your browser, then return to illumera.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(16.dp))
                if (!url.isNullOrBlank()) {
                    VoidButton(
                        text = "Open Browser",
                        onClick = { context.openInAppBrowser(url) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 2.dp
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Waiting for ${provider.displayName} sign-in…",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )
            Spacer(Modifier.height(16.dp))
            VoidButton(
                text = "Back",
                onClick = onBack,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ProfileWizardTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    isPassword: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    onDone: (() -> Unit)? = null
) {
    var isFocused by remember { mutableStateOf(false) }

    val borderBrush = if (isFocused) {
        Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primary))
    } else {
        SolidColor(MaterialTheme.colorScheme.onBackground.copy(0.1f))
    }

    Box(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(0.5f))
            .border(if (isFocused) 2.dp else 1.dp, borderBrush, RoundedCornerShape(8.dp))
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (value.isEmpty()) Text(placeholder, color = Color.Gray)

        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onBackground),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            singleLine = true,
            visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                keyboardType = keyboardType,
                imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next
            ),
            keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { isFocused = it.isFocused }
        )
    }
}

@Composable
fun ProfileOptionsDialog(
    profile: ProfileEntity,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val editRequester = remember { FocusRequester() }

    // SAFETY LOCK: Delay input to prevent accidental clicks
    var areButtonsReady by remember { mutableStateOf(false) }
    var showDeleteConfirmation by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(100)
        runCatching { editRequester.requestFocus() }
        delay(400)
        areButtonsReady = true
    }

    if (!showDeleteConfirmation) {
        Dialog(onDismissRequest = onDismiss) {
            Box(
                modifier = Modifier
                    .width(rememberDialogWidth(400))
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .border(2.dp, Color(0xFF333333), RoundedCornerShape(24.dp))
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    // 1. RESOLVE AVATAR STRING TO INT ID
                    val avatarSource = ProfileAssets.getAvatarSource(profile.avatarRef)

                    // 2. DISPLAY IMAGE
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current)
                            .data(avatarSource)
                            .size(300, 300)
                            .crossfade(true)
                            .build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(80.dp)
                            .clip(CircleShape)
                            .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                    )

                    Spacer(Modifier.height(16.dp))

                    Text(
                        text = profile.name.uppercase(),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(Modifier.height(32.dp))

                    // Action Buttons
                    VoidButton(
                        text = "Edit Profile",
                        onClick = {
                            if (areButtonsReady) onEdit()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        focusRequester = editRequester
                    )
                    Spacer(Modifier.height(16.dp))
                    VoidButton(
                        text = "Delete Profile",
                        onClick = {
                            if (areButtonsReady) showDeleteConfirmation = true
                        },
                        isDestructive = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    // Delete Confirmation Dialog
    if (showDeleteConfirmation) {
        DeleteConfirmationDialog(
            profileName = profile.name,
            onConfirm = {
                showDeleteConfirmation = false
                onDelete()
            },
            onDismiss = { showDeleteConfirmation = false }
        )
    }
}

@Composable
fun DeleteConfirmationDialog(
    profileName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val noRequester = remember { FocusRequester() }
    var isReady by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(50)
        runCatching { noRequester.requestFocus() }
        isReady = true
    }

    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .width(rememberDialogWidth(400))
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.background)
                .border(2.dp, Color(0xFF333333), RoundedCornerShape(24.dp))
                .padding(32.dp)
                .alpha(if (isReady) 1f else 0f),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Delete Profile?",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "Are you sure you want to delete \"${profileName}\"?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray
                )
                Spacer(Modifier.height(32.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    VoidButton(
                        text = "Yes",
                        onClick = onConfirm,
                        isDestructive = true,
                        modifier = Modifier.weight(1f)
                    )
                    VoidButton(
                        text = "No",
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        focusRequester = noRequester
                    )
                }
            }
        }
    }
}

// --- 3. WIZARD STEPS ---

@Composable
fun WizardNameStep(initialName: String, onNext: (String) -> Unit, onCancel: () -> Unit) {
    var name by remember { mutableStateOf(initialName) }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) { delay(100); runCatching { focusRequester.requestFocus() } }
    BackHandler { onCancel() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .offset(y = (-80).dp), // Move up to avoid virtual keyboard cropping
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            if(initialName.isEmpty()) "What should we call you?" else "Update your name",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(32.dp))

        Box(modifier = Modifier.width(rememberDialogWidth(400))) {
            VoidInput(
                value = name,
                onValueChange = { name = it },
                placeholder = "Enter Name",
                modifier = Modifier.focusRequester(focusRequester),
                onDone = { name.trim().let { if (it.isNotEmpty()) onNext(it) } }
            )
        }
    }
}

@Composable
fun WizardAvatarStep(onNext: (String) -> Unit, onBack: () -> Unit) {
    val avatars = ProfileAssets.AVATAR_MAP.toList()
    val initialIndex = avatars.size / 2
    val listState = rememberLazyListState()
    val horizontalRepeatGate = remember {
        DpadRepeatGate(horizontalRepeatIntervalMs = PROFILE_HORIZONTAL_REPEAT_INTERVAL_MS)
    }
    val focusRequesters = remember(avatars.size) { List(avatars.size) { FocusRequester() } }
    val uploadButtonRequester = remember { FocusRequester() }
    
    var showUploadDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        listState.scrollToItem(initialIndex)
        delay(100)
        runCatching { focusRequesters[initialIndex].requestFocus() }
    }
    BackHandler { onBack() }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Choose an Avatar", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(16.dp))
        Text("Select an avatar that represents you.", color = Color.Gray)

        Spacer(Modifier.height(40.dp))

        CenterCarouselRow(
            itemWidth = 120.dp,
            itemSpacing = 24.dp,
            state = listState,
            modifier = Modifier.onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    (event.key == Key.DirectionLeft || event.key == Key.DirectionRight)
                ) {
                    horizontalRepeatGate.shouldConsume(event)
                } else {
                    false
                }
            }
        ) {
            items(avatars.size) { index ->
                val (key, resId) = avatars[index]
                AvatarGridItem(
                    resId = resId,
                    onClick = { onNext(key) },
                    focusRequester = focusRequesters[index],
                    modifier = Modifier.size(120.dp)
                )
            }
        }
        
        Spacer(Modifier.height(32.dp))
        
        Text(
            "Or",
            style = MaterialTheme.typography.bodyLarge,
            color = Color.Gray
        )
        
        Spacer(Modifier.height(16.dp))
        
        UploadAvatarButton(
            onClick = { showUploadDialog = true },
            focusRequester = uploadButtonRequester
        )
    }
    
    if (showUploadDialog) {
        AvatarUploadDialog(
            onDismissRequest = { showUploadDialog = false },
            onAvatarReceived = { avatarPath ->
                showUploadDialog = false
                onNext(avatarPath)
            }
        )
    }
}

@Composable
private fun UploadAvatarButton(
    onClick: () -> Unit,
    focusRequester: FocusRequester
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f)
    val colors = buttonColors(focused = isFocused)
    
    Box(
        modifier = Modifier
            .scale(scale)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.container)
            .border(colors.borderWidth, colors.border, RoundedCornerShape(12.dp))
            .focusRequester(focusRequester)
            .clickable(interactionSource = interactionSource, indication = null) { onClick() }
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            "Upload Your Own",
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
            color = colors.content
        )
    }
}

@Composable
fun WizardThemeStep(onFinish: (String) -> Unit, onBack: () -> Unit) {
    val themeManager: ThemeManager = hiltViewModel()
    // Built-in + custom themes, not just DefaultThemes.ALL — otherwise a theme
    // the user created via the theme editor is unreachable from this wizard.
    val themes by themeManager.availableThemes.collectAsStateWithLifecycle()
    if (themes.isEmpty()) return
    val initialIndex = themes.indexOfFirst { it.id == DefaultThemes.ILLUMERA.id }.takeIf { it >= 0 } ?: 0
    var previewTheme by remember(themes, initialIndex) { mutableStateOf(themes[initialIndex]) }
    val listState = rememberLazyListState()
    val horizontalRepeatGate = remember {
        DpadRepeatGate(horizontalRepeatIntervalMs = PROFILE_HORIZONTAL_REPEAT_INTERVAL_MS)
    }
    val focusRequesters = remember(themes.size) { List(themes.size) { FocusRequester() } }
    val createButtonRequester = remember { FocusRequester() }
    
    var showThemeEditor by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        listState.scrollToItem(initialIndex)
        delay(100)
        runCatching { focusRequesters[initialIndex].requestFocus() }
    }
    BackHandler { onBack() }

    LumeraTheme(theme = previewTheme) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Offset for theme name labels below circles (not present in avatar selector)
            Spacer(Modifier.height(32.dp))
            
            Text("Choose a Theme", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.height(16.dp))
            Text("Select a color scheme for your experience.", color = Color.Gray)

            Spacer(Modifier.height(40.dp))

            CenterCarouselRow(
                itemWidth = 120.dp,
                itemSpacing = 24.dp,
                state = listState,
                modifier = Modifier.onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown &&
                        (event.key == Key.DirectionLeft || event.key == Key.DirectionRight)
                    ) {
                        horizontalRepeatGate.shouldConsume(event)
                    } else {
                        false
                    }
                }
            ) {
                items(themes.size) { index ->
                    val theme = themes[index]
                    ThemePickItem(
                        theme = theme,
                        onClick = { onFinish(theme.id) },
                        focusRequester = focusRequesters[index],
                        onFocused = { previewTheme = theme }
                    )
                }
            }
            
            Spacer(Modifier.height(32.dp))
            
            Text(
                "Or",
                style = MaterialTheme.typography.bodyLarge,
                color = Color.Gray
            )
            
            Spacer(Modifier.height(16.dp))
            
            CreateThemeButton(
                onClick = { showThemeEditor = true },
                focusRequester = createButtonRequester
            )
        }
    }
    
    // Theme Editor Dialog
    if (showThemeEditor) {
        Dialog(
            onDismissRequest = { showThemeEditor = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(32.dp)
            ) {
                ThemeEditorScreen(
                    editingTheme = null,
                    onSave = { name, primary, background ->
                        val newThemeId = themeManager.createCustomTheme(
                            name = name,
                            primaryColor = primary,
                            backgroundColor = background
                        )
                        showThemeEditor = false
                        onFinish(newThemeId)
                    },
                    onCancel = { showThemeEditor = false }
                )
            }
        }
    }
}

@Composable
private fun CreateThemeButton(
    onClick: () -> Unit,
    focusRequester: FocusRequester
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f)
    val colors = buttonColors(focused = isFocused)
    
    Box(
        modifier = Modifier
            .scale(scale)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.container)
            .border(colors.borderWidth, colors.border, RoundedCornerShape(12.dp))
            .focusRequester(focusRequester)
            .clickable(interactionSource = interactionSource, indication = null) { onClick() }
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            "Create Your Own",
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
            color = colors.content
        )
    }
}

@Composable
fun ThemePickItem(
    theme: ThemeEntity,
    onClick: () -> Unit,
    focusRequester: FocusRequester?,
    onFocused: (() -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.1f else 1f)

    LaunchedEffect(isFocused) {
        if (isFocused) onFocused?.invoke()
    }

    val focusModifier = if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
    ) {
        Box(
            modifier = Modifier
                .size(120.dp)
                .then(focusModifier)
                .clickable(interactionSource = interactionSource, indication = null) { onClick() }
                .focusable(interactionSource = interactionSource),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .clip(CircleShape)
                    .background(Color(theme.backgroundColor.toInt()))
                    .border(
                        3.dp,
                        if (isFocused) Color.White else Color.Transparent,
                        CircleShape
                    )
                    .padding(12.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(theme.primaryColor.toInt()))
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = theme.name,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = if (isFocused) MaterialTheme.colorScheme.onBackground else Color.Gray
        )
    }
}

@Composable
fun ProfileCard(
    profile: ProfileEntity,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    focusRequester: FocusRequester? = null
) {
    val cardInteractionSource = remember { MutableInteractionSource() }
    val isCardFocused by cardInteractionSource.collectIsFocusedAsState()
    
    val editInteractionSource = remember { MutableInteractionSource() }
    val isEditFocused by editInteractionSource.collectIsFocusedAsState()

    // Pencil is visible when either card or pencil is focused (D-pad) — but touch
    // taps don't produce a persistent "focused" state the way D-pad navigation does,
    // so on a phone/tablet the pencil would otherwise stay invisible and undiscoverable.
    // Always show it there instead, same as NavDrawer/TopNavigationBar's touch handling.
    val isTv = rememberIsTvDevice()
    val isPencilVisible = isCardFocused || isEditFocused || !isTv
    
    val context = LocalContext.current

    val scale by animateFloatAsState(if (isCardFocused) 1.1f else 1f)
    val borderAlpha by animateFloatAsState(if (isCardFocused || isEditFocused) 1f else 0f)

    // CONVERT STRING ("avatar_5") -> Source (Int or File)
    val avatarSource = ProfileAssets.getAvatarSource(profile.avatarRef)

    val focusModifier = if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.scale(scale)
    ) {
        Box(
            modifier = Modifier
                .size(120.dp)
                .clip(CircleShape)
                .background(Color(0xFF1A1A1A))
                .border(3.dp, MaterialTheme.colorScheme.primary.copy(alpha = borderAlpha), CircleShape)
                .then(focusModifier)
                .onPreviewKeyEvent { event ->
                    val isConfirm = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                    if (isConfirm && event.type == KeyEventType.KeyUp) {
                        onClick()
                        true
                    } else {
                        false
                    }
                }
                .focusable(interactionSource = cardInteractionSource)
                .clickable(
                    interactionSource = cardInteractionSource,
                    indication = null,
                    onClick = onClick
                )
        ) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(avatarSource)
                    .size(300, 300)
                    .crossfade(true)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = profile.name.uppercase(),
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp),
            color = if(isCardFocused || isEditFocused) MaterialTheme.colorScheme.onBackground else Color.Gray
        )
        
        Spacer(Modifier.height(8.dp))
        
        // Pencil Edit Icon - always in composition but visibility controlled by alpha
        val editScale by animateFloatAsState(if (isEditFocused) 1.2f else 1f)
        val pencilAlpha by animateFloatAsState(if (isPencilVisible) 1f else 0f)
        
        Box(
            modifier = Modifier
                .size(32.dp)
                .scale(editScale)
                .alpha(pencilAlpha)
                .clip(CircleShape)
                .background(if (isEditFocused) MaterialTheme.colorScheme.primary else Color.Transparent)
                .clickable(
                    interactionSource = editInteractionSource,
                    indication = null,
                    onClick = onEdit
                )
                .focusable(interactionSource = editInteractionSource),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Edit,
                contentDescription = "Edit Profile",
                tint = if (isEditFocused) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
fun AddProfileCard(onClick: () -> Unit, focusRequester: FocusRequester? = null) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.1f else 1f)

    val focusModifier = if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.scale(scale)
    ) {
        Box(
            modifier = Modifier
                .size(120.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onBackground.copy(0.1f))
                .border(2.dp, if(isFocused) MaterialTheme.colorScheme.onBackground else Color.Transparent, CircleShape)
                .then(focusModifier)
                .clickable(interactionSource = interactionSource, indication = null) { onClick() }
                .focusable(interactionSource = interactionSource),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.onBackground, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "ADD PROFILE",
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp),
            color = if(isFocused) MaterialTheme.colorScheme.onBackground else Color.Gray
        )
        Spacer(Modifier.height(8.dp))
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
fun AvatarGridItem(
    resId: Int, 
    onClick: () -> Unit, 
    focusRequester: FocusRequester?,
    modifier: Modifier = Modifier,
    onFocused: (() -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.15f else 1f)

    LaunchedEffect(isFocused) {
        if (isFocused) onFocused?.invoke()
    }

    val focusModifier = if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier
    val context = LocalContext.current

    Box(
        modifier = modifier
            .then(focusModifier)
            .clickable(interactionSource = interactionSource, indication = null) { onClick() }
            .focusable(interactionSource = interactionSource),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .border(3.dp, if (isFocused) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape)
        ) {
            AsyncImage(
            model = ImageRequest.Builder(context)
                .data(resId)
                .size(300, 300)
                .crossfade(true)
                .build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}
}
