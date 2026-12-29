@file:Suppress("FunctionNaming", "ktlint:standard:function-naming")

package com.johnsontech.kanbantasker

import com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible
import com.johnsontech.kanbantasker.core.designsystem.LocalHostedCatalog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.edit
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.johnsontech.kanbantasker.announcements.GlobalAnnouncementCoordinator
import com.johnsontech.kanbantasker.attachment.AttachmentShareManager
import com.johnsontech.kanbantasker.core.auth.BrowserAuthLauncher
import com.johnsontech.kanbantasker.core.auth.DeviceNameProvider
import com.johnsontech.kanbantasker.core.auth.GoogleSignInCanceledException
import com.johnsontech.kanbantasker.core.auth.GoogleSignInClient
import com.johnsontech.kanbantasker.core.auth.MicrosoftSignInCanceledException
import com.johnsontech.kanbantasker.core.auth.MicrosoftSignInClient
import com.johnsontech.kanbantasker.core.billing.PlayBillingManager
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.designsystem.KanbanTaskerTheme
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignals
import com.johnsontech.kanbantasker.core.model.IdentityLinkResult
import com.johnsontech.kanbantasker.core.notifications.PushRegistrationCoordinator
import com.johnsontech.kanbantasker.core.ui.LoadingState
import com.johnsontech.kanbantasker.feature.account.AccountFlowCoordinator
import com.johnsontech.kanbantasker.feature.account.AccountIdentityProvider
import com.johnsontech.kanbantasker.feature.account.DeletionRecoveryNotice
import com.johnsontech.kanbantasker.feature.account.DeletionRecoveryViewModel
import com.johnsontech.kanbantasker.feature.agenda.CalendarViewModel
import com.johnsontech.kanbantasker.feature.agenda.MyPlateViewModel
import com.johnsontech.kanbantasker.feature.agenda.SchedulerViewModel
import com.johnsontech.kanbantasker.feature.agenda.TodayViewModel
import com.johnsontech.kanbantasker.feature.auth.AuthProviderActions
import com.johnsontech.kanbantasker.feature.auth.AuthViewModel
import com.johnsontech.kanbantasker.feature.auth.SignInScreen
import com.johnsontech.kanbantasker.feature.billing.BillingViewModel
import com.johnsontech.kanbantasker.feature.boards.BoardViewModel
import com.johnsontech.kanbantasker.feature.boards.BoardsViewModel
import com.johnsontech.kanbantasker.feature.boards.TagCatalogViewModel
import com.johnsontech.kanbantasker.feature.boards.TaskEditorViewModel
import com.johnsontech.kanbantasker.feature.integrations.MicrosoftTodoViewModel
import com.johnsontech.kanbantasker.feature.lists.ListsViewModel
import com.johnsontech.kanbantasker.feature.workspaces.WorkspacesViewModel
import com.johnsontech.kanbantasker.navigation.AppNavigationHost
import com.johnsontech.kanbantasker.navigation.AppNavigationModels
import com.johnsontech.kanbantasker.navigation.AppNavigationPlatform
import com.johnsontech.kanbantasker.navigation.MobileCallbackCoordinator
import com.johnsontech.kanbantasker.navigation.MobileIntentRouter
import com.johnsontech.kanbantasker.ui.AppLockedScreen
import com.johnsontech.kanbantasker.ui.AppUiState
import com.johnsontech.kanbantasker.ui.AppViewModel
import com.johnsontech.kanbantasker.ui.TaskLinkRecovery
import com.johnsontech.kanbantasker.ui.accountDeletionCompletionNotice
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val OPEN_BILLING_TEST_ACTION = "com.johnsontech.kanbantasker.action.OPEN_BILLING_TEST"
private const val TASK_RECOVERY_ID = "kanban.mobile.taskRecoveryId"

@AndroidEntryPoint
@Suppress("TooManyFunctions") // Android's composition root owns the platform callback entry points.
class MainActivity : ComponentActivity() {
    @Inject lateinit var taskDisplayPreferences: com.johnsontech.kanbantasker.core.domain.TaskDisplayPreferencesRepository

    @Inject lateinit var microsoftSignIn: MicrosoftSignInClient

    @Inject lateinit var googleSignIn: GoogleSignInClient

    @Inject lateinit var browserAuth: BrowserAuthLauncher

    @Inject lateinit var playBilling: PlayBillingManager

    @Inject lateinit var deviceName: DeviceNameProvider

    @Inject lateinit var environment: EnvironmentConfig

    @Inject lateinit var accountFlows: AccountFlowCoordinator

    @Inject lateinit var announcements: GlobalAnnouncementCoordinator

    @Inject lateinit var pushRegistration: PushRegistrationCoordinator

    @Inject lateinit var taskMutations: TaskMutationSignals

    @Inject lateinit var taskLinkRecovery: TaskLinkRecovery

    @Inject lateinit var attachmentShareManager: AttachmentShareManager

    private val appViewModel by viewModels<AppViewModel>()
    private val serverLogin by viewModels<ServerLogin>()
    private val independentAppleLogin by viewModels<IndependentAppleLogin>()
    private var appleEnabled by mutableStateOf(false)

    private fun beginServerLogin() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, serverLogin.start()).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: android.content.ActivityNotFoundException) {
            authViewModel.providerSignInFailed("Install a browser to sign in.")
        }
    }

    private fun completeServerLogin(intent: Intent?): Boolean {
        if (!BuildConfig.SERVER_OIDC) return false
        val uri = intent?.data ?: return false
        if (uri.scheme != "boards-android") return false
        intent.data = null
        val code = serverLogin.complete(uri)
        if (code == null) {
            authViewModel.browserSignInFailed("Sign-in expired. Please try again.")
        } else {
            authViewModel.exchangeBrowserCode(code, deviceName.name)
        }
        return true
    }

    private val authViewModel by viewModels<AuthViewModel>()
    private val deletionRecoveryViewModel by viewModels<DeletionRecoveryViewModel>()
    private val workspacesModel = viewModels<WorkspacesViewModel>()
    private val boardsModel = viewModels<BoardsViewModel>()
    private val boardViewModel by viewModels<BoardViewModel>()
    private val taskEditorViewModel by viewModels<TaskEditorViewModel>()
    private val tagCatalogViewModel by viewModels<TagCatalogViewModel>()
    private val todayViewModel by viewModels<TodayViewModel>()
    private val inlineChecklistViewModel by viewModels<com.johnsontech.kanbantasker.feature.agenda.InlineChecklistViewModel>()
    private val myPlateModel = viewModels<MyPlateViewModel>()
    private val calendarModel = viewModels<CalendarViewModel>()
    private val schedulerViewModel by viewModels<SchedulerViewModel>()
    private val listsModel = viewModels<ListsViewModel>()
    private val todoModel = viewModels<MicrosoftTodoViewModel>()
    private val billingViewModel by viewModels<BillingViewModel>()
    private val mutableTodayNavigationRequest = MutableStateFlow<Long?>(null)
    private val todayNavigationRequest = mutableTodayNavigationRequest.asStateFlow()
    private val mutableBillingTestNavigationRequest = MutableStateFlow<Long?>(null)
    private var playPurchaseRecoveryJob: Job? = null
    private val billingTestNavigationRequest = mutableBillingTestNavigationRequest.asStateFlow()
    private var todayNavigationSequence = 0L
    private val externalActions by lazy { MainActivityExternalActions(this, attachmentShareManager) }
    private val notificationPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { }
    private val mobileCallbacks by lazy {
        MobileCallbackCoordinator(
            onLoginFailure = authViewModel::browserSignInFailed,
            onAccountLinkSuccess = { result ->
                accountFlows.reportIdentityLinked(
                    AccountIdentityProvider.APPLE,
                    IdentityLinkResult.fromWireValue(result),
                )
            },
            onAccountFailure = { flow, message ->
                when (flow) {
                    com.johnsontech.kanbantasker.navigation.MobileCallbackFlow.Link ->
                        accountFlows.reportIdentityLinkFailure(AccountIdentityProvider.APPLE, message)
                    com.johnsontech.kanbantasker.navigation.MobileCallbackFlow.ReauthorizeDelete ->
                        accountFlows.reportDeletionReauthorizationFailure(message)
                    com.johnsontech.kanbantasker.navigation.MobileCallbackFlow.ReauthorizeUnlink ->
                        accountFlows.reportIdentityUnlinkFailure(message)
                    else -> Unit
                }
            },
        )
    }
    private val intentRouter by lazy {
        MobileIntentRouter(
            environment = environment,
            onToday = ::requestTodayNavigation,
            onTask = { workspaceId, taskId, reminderAccount ->
                taskLinkRecovery.clear()
                appViewModel.requestTaskDeepLink(workspaceId, taskId, reminderAccount = reminderAccount)
            },
            onLoginCode = { authViewModel.exchangeBrowserCode(it, deviceName.name) },
            onCallback = mobileCallbacks::handle,
            allowCallback = { uri ->
                BuildConfig.ENVIRONMENT != "community" ||
                    (
                        independentCallbackAllowed(
                            uri.getQueryParameters("flow").singleOrNull(),
                            canUseMobileLinks(),
                            BuildConfig.APPLE_SIGN_IN_ENABLED,
                        ) && independentAppleLogin.accept(uri, environment.mobileCallbackUrl)
                    )
            },
        )
    }
    private val navigationHost by lazy {
        AppNavigationHost(
            activity = this,
            models =
                AppNavigationModels(
                    app = appViewModel,
                    workspacesModel = workspacesModel,
                    boardsModel = boardsModel,
                    board = boardViewModel,
                    taskEditor = taskEditorViewModel,
                    tags = tagCatalogViewModel,
                    today = todayViewModel,
                    myPlateModel = myPlateModel,
                    calendarModel = calendarModel,
                    scheduler = schedulerViewModel,
                    listsModel = listsModel,
                    todoModel = todoModel,
                    billing = billingViewModel,
                    announcements = announcements,
                    accountFlows = accountFlows,
                ),
            platform =
                AppNavigationPlatform(
                    environment = environment,
                    browserAuth = browserAuth,
                    playBilling = playBilling,
                    callbacks = mobileCallbacks.callbacks,
                    appleDeletionGrant = mobileCallbacks.appleDeletionGrant,
                    identityUnlinkGrant = mobileCallbacks.identityUnlinkGrant,
                    todayNavigationRequest = todayNavigationRequest,
                    billingTestNavigationRequest = billingTestNavigationRequest,
                    consumeCallback = mobileCallbacks::consumeCallback,
                    clearAppleDeletionGrant = mobileCallbacks::clearAppleDeletionGrant,
                    clearIdentityUnlinkGrant = mobileCallbacks::clearIdentityUnlinkGrant,
                    consumeTodayNavigationRequest = ::consumeTodayNavigationRequest,
                    consumeBillingTestNavigationRequest = ::consumeBillingTestNavigationRequest,
                    accountDeleted = { result ->
                        authViewModel.accountDeleted(accountDeletionCompletionNotice(result))
                        logout()
                    },
                    logout = ::logout,
                    linkMicrosoft = ::linkMicrosoft,
                    linkGoogle = ::linkGoogle,
                    reauthorizeIdentityUnlinkWithMicrosoft = ::reauthorizeIdentityUnlinkWithMicrosoft,
                    reauthorizeIdentityUnlinkWithGoogle = ::reauthorizeIdentityUnlinkWithGoogle,
                    requestNotificationPermission = { requestNotificationPermissionIfNeeded(automatic = false) },
                    openDownloadedAttachment = externalActions::openDownloadedAttachment,
                    shareDownloadedAttachment = externalActions::shareDownloadedAttachment,
                    copyText = externalActions::copyText,
                    openExternalUri = externalActions::openExternalUri,
                    openPlayListing = externalActions::openPlayListing,
                ),
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        appleEnabled = canUseAppleSignIn()
        enableEdgeToEdge()
        consumeTaskRecovery(intent)
        if (!completeServerLogin(intent)) intentRouter.handleLaunch(intent, savedInstanceState)
        handlePlayPurchaseTestIntent(intent)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                inlineChecklistViewModel.refreshVisible()
                taskMutations.events.collect { mutation ->
                    val board = boardViewModel.state.value
                    if (mutation.workspaceId == board.workspaceId && mutation.originBoardId == board.boardId) {
                        boardViewModel.refresh()
                    }
                    todayViewModel.refresh()
                    myPlateModel.value.refresh()
                    calendarModel.value.refresh()
                    schedulerViewModel.refresh()
                }
            }
        }
        lifecycleScope.launch { attachmentShareManager.cleanupExpired() }
        setContent {
            KanbanTaskerTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    AccountContent()
                }
            }
        }
    }

    @Composable
    private fun AccountContent() {
        val rootState by appViewModel.state.collectAsState()
        LaunchedEffect(rootState) {
            if (rootState is AppUiState.SignedOut) {
                mobileCallbacks.clearSecrets()
                accountFlows.clear()
            }
        }
        val deletionState by deletionRecoveryViewModel.state.collectAsState()
        if (deletionState.signedIn && deletionState.recovery != null) {
            LoadingState("Account deletion")
        } else {
            SessionContent(rootState)
        }
        AccountDeletionRecovery()
    }

    @Composable
    private fun SessionContent(state: AppUiState) {
        when (state) {
            AppUiState.Restoring -> LoadingState("Restoring your secure session")
            AppUiState.SigningOut -> LoadingState("Signing out")
            AppUiState.SignedOut ->
                SignInScreen(
                    onServerSignIn = if (BuildConfig.SERVER_OIDC) ::beginServerLogin else null,
                    independent = BuildConfig.ENVIRONMENT == "community",
                    microsoftEnabled = BuildConfig.ENVIRONMENT != "community" || environment.entraClientId.isNotEmpty(),
                    appleEnabled = appleEnabled,
                    state = authViewModel.state.collectAsState().value,
                    googleSignInEnabled = environment.googleSignInEnabled,
                    actions =
                        AuthProviderActions(
                            onMicrosoftSignIn = ::startMicrosoftLogin,
                            onAppleSignIn = ::startAppleLogin,
                            onGoogleSignIn = ::startGoogleLogin,
                        ),
                )
            is AppUiState.Validating -> LoadingState("Validating cloud access")
            is AppUiState.Locked ->
                AppLockedScreen(
                    reason = state.reason,
                    retryable = state.retryable,
                    onRetry = appViewModel::retry,
                    onSignOut = ::logout,
                    onDownloadWorkspaces = {
                        externalActions.openExternalUri(environment.webBaseUrl.trimEnd('/') + "/workspaces")
                    },
                )
            is AppUiState.Ready -> ReadyAppWithPreferences(state)
        }
    }

    @Composable
    private fun AccountDeletionRecovery() {
        val state by deletionRecoveryViewModel.state.collectAsState()
        val appleGrant by mobileCallbacks.appleDeletionGrant.collectAsState()
        var signInVisible by remember { mutableStateOf(false) }
        LaunchedEffect(state.signedIn, state.recovery?.operationId) { signInVisible = false }
        LaunchedEffect(state.authorizationUrl) {
            state.authorizationUrl?.let { url ->
                deletionRecoveryViewModel.consumeAuthorizationUrl()
                if (canUseAppleSignIn()) browserAuth.launch(this@MainActivity, url)
            }
        }
        LaunchedEffect(state.completed) {
            state.completed?.let { result ->
                deletionRecoveryViewModel.consumeCompleted()
                mobileCallbacks.clearAppleDeletionGrant()
                authViewModel.accountDeleted(accountDeletionCompletionNotice(result))
            }
        }
        if (!signInVisible || state.signedIn) {
            DeletionRecoveryNotice(
                state = state,
                onCheck = deletionRecoveryViewModel::recover,
                appleAvailable = appleEnabled || appleGrant != null,
                onApple = {
                    val grant = appleGrant
                    if (grant == null) {
                        deletionRecoveryViewModel.authorizeApple(environment.mobileCallbackUrl)
                    } else {
                        mobileCallbacks.clearAppleDeletionGrant()
                        deletionRecoveryViewModel.resume(grant)
                    }
                },
                onDismissForSignIn = { signInVisible = true },
            )
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        intentRouter.saveState(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeTaskRecovery(intent)
        if (!completeServerLogin(intent)) intentRouter.handle(intent)
        handlePlayPurchaseTestIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        appleEnabled = canUseAppleSignIn()
        announcements.onForeground()
        pushRegistration.onForeground()
        if (appViewModel.state.value is AppUiState.Ready) {
            recoverPlayPurchasesOnForeground()
        }
    }

    override fun onStop() {
        announcements.onBackground()
        super.onStop()
    }

    private fun startMicrosoftLogin() {
        if (BuildConfig.ENVIRONMENT == "community") independentAppleLogin.clear()
        authViewModel.providerSignInStarted()
        lifecycleScope.launch {
            runCatching { microsoftSignIn.acquireAccessToken(this@MainActivity, selectAccount = true) }
                .onSuccess { authViewModel.exchangeMicrosoftToken(it, deviceName.name) }
                .onFailure { error ->
                    if (error is MicrosoftSignInCanceledException) {
                        authViewModel.providerSignInCanceled()
                    } else {
                        authViewModel.providerSignInFailed("Microsoft sign-in could not be completed. Please try again.")
                    }
                }
        }
    }

    private fun startAppleLogin() {
        if (BuildConfig.ENVIRONMENT != "community") return browserAuth.launchAppleSignIn(this)
        if (!canUseAppleSignIn()) {
            appleEnabled = false
            authViewModel.providerSignInFailed("Apple sign-in requires a verified app link to this server.")
            return
        }
        try {
            browserAuth.launchAppleSignIn(this, independentAppleLogin.start(environment.mobileCallbackUrl))
        } catch (_: android.content.ActivityNotFoundException) {
            independentAppleLogin.clear()
            authViewModel.providerSignInFailed("Install a browser to sign in.")
        }
    }

    private fun startGoogleLogin() {
        if (BuildConfig.ENVIRONMENT == "community") independentAppleLogin.clear()
        authViewModel.providerSignInStarted()
        lifecycleScope.launch {
            when (val challenge = authViewModel.googleLoginChallenge()) {
                is com.johnsontech.kanbantasker.core.common.Outcome.Failure ->
                    authViewModel.providerSignInFailed(challenge.error.message)
                is com.johnsontech.kanbantasker.core.common.Outcome.Success ->
                    runCatching { googleSignIn.acquireIdToken(this@MainActivity, challenge.value.nonce) }
                        .onSuccess { token ->
                            authViewModel.exchangeGoogleCredential(challenge.value.handle, token, deviceName.name)
                        }.onFailure { error ->
                            if (error is GoogleSignInCanceledException) {
                                authViewModel.providerSignInCanceled()
                            } else {
                                authViewModel.providerSignInFailed(
                                    "Google sign-in could not be completed. Please try again.",
                                )
                            }
                        }
            }
        }
    }

    private fun linkMicrosoft() {
        lifecycleScope.launch {
            runCatching { microsoftSignIn.acquireAccessToken(this@MainActivity, selectAccount = true) }
                .onSuccess { accessToken -> accountFlows.linkMicrosoft(accessToken) }
                .onFailure { error ->
                    if (error is MicrosoftSignInCanceledException) {
                        accountFlows.reportIdentityLinkCanceled(AccountIdentityProvider.MICROSOFT)
                    } else {
                        accountFlows.reportIdentityLinkFailure(
                            AccountIdentityProvider.MICROSOFT,
                            "Microsoft identity linking could not be completed. Please try again.",
                        )
                    }
                }
        }
    }

    private fun linkGoogle() {
        lifecycleScope.launch {
            when (val challenge = accountFlows.googleLinkChallenge()) {
                is com.johnsontech.kanbantasker.core.common.Outcome.Failure ->
                    accountFlows.reportIdentityLinkFailure(AccountIdentityProvider.GOOGLE, challenge.error.message)
                is com.johnsontech.kanbantasker.core.common.Outcome.Success ->
                    runCatching { googleSignIn.acquireIdToken(this@MainActivity, challenge.value.nonce) }
                        .onSuccess { token -> accountFlows.linkGoogle(challenge.value.handle, token) }
                        .onFailure { error ->
                            if (error is GoogleSignInCanceledException) {
                                accountFlows.reportIdentityLinkCanceled(AccountIdentityProvider.GOOGLE)
                            } else {
                                accountFlows.reportIdentityLinkFailure(
                                    AccountIdentityProvider.GOOGLE,
                                    "Google identity linking could not be completed. Please try again.",
                                )
                            }
                        }
            }
        }
    }

    private fun reauthorizeIdentityUnlinkWithMicrosoft(identityId: Int) {
        lifecycleScope.launch {
            runCatching { microsoftSignIn.acquireAccessToken(this@MainActivity, selectAccount = true) }
                .onSuccess { token -> accountFlows.unlinkWithMicrosoft(identityId, token) }
                .onFailure { error ->
                    if (error is MicrosoftSignInCanceledException) {
                        accountFlows.reportIdentityUnlinkCanceled()
                    } else {
                        accountFlows.reportIdentityUnlinkFailure(
                            "Microsoft identity verification could not be completed. Please try again.",
                        )
                    }
                }
        }
    }

    private fun reauthorizeIdentityUnlinkWithGoogle(identityId: Int) {
        lifecycleScope.launch {
            when (val challenge = accountFlows.googleIdentityUnlinkChallenge(identityId)) {
                is com.johnsontech.kanbantasker.core.common.Outcome.Failure ->
                    accountFlows.reportIdentityUnlinkFailure(challenge.error.message)
                is com.johnsontech.kanbantasker.core.common.Outcome.Success ->
                    runCatching { googleSignIn.acquireIdToken(this@MainActivity, challenge.value.nonce) }
                        .onSuccess { token -> accountFlows.unlinkWithGoogle(identityId, challenge.value.handle, token) }
                        .onFailure { error ->
                            if (error is GoogleSignInCanceledException) {
                                accountFlows.reportIdentityUnlinkCanceled()
                            } else {
                                accountFlows.reportIdentityUnlinkFailure(
                                    "Google identity verification could not be completed. Please try again.",
                                )
                            }
                        }
            }
        }
    }

    private fun logout() {
        taskLinkRecovery.clear()
        intentRouter.discardTaskLaunch()
        mobileCallbacks.clearSecrets()
        accountFlows.clear()
        taskEditorViewModel.close()
        appViewModel.logout()
    }

    private fun requestTodayNavigation() {
        todayNavigationSequence += 1
        mutableTodayNavigationRequest.value = todayNavigationSequence
    }

    private fun consumeTodayNavigationRequest(request: Long) {
        if (mutableTodayNavigationRequest.value == request) mutableTodayNavigationRequest.value = null
    }

    private fun handlePlayPurchaseTestIntent(intent: Intent?) {
        if (!BuildConfig.PLAY_PURCHASE_DELIVERY_TEST_ENABLED || intent?.action != OPEN_BILLING_TEST_ACTION) return
        mutableBillingTestNavigationRequest.value = System.nanoTime()
    }

    private fun consumeBillingTestNavigationRequest(request: Long) {
        if (mutableBillingTestNavigationRequest.value == request) mutableBillingTestNavigationRequest.value = null
    }

    @Composable
    private fun ReadyAppWithPreferences(state: AppUiState.Ready) {
        val checklists by inlineChecklistViewModel.state.collectAsStateWithLifecycle()
        com.johnsontech.kanbantasker.core.ui
            .TaskDisplayPreferencesHost(taskDisplayPreferences) {
                com.johnsontech.kanbantasker.core.ui
                    .InlineChecklistHost(checklists, inlineChecklistViewModel::dispatch) { ReadyApp(state) }
            }
    }

    @Composable
    private fun ReadyApp(state: AppUiState.Ready) {
        val accountChanged = appViewModel.requiresFeatureViewModelRecreation(state.user.id)
        if (state.recreateFeatures || accountChanged) {
            LaunchedEffect(state.user.id, state.recreateFeatures) { restartForAuthorityChange(accountChanged) }
            LoadingState("Refreshing secure workspace state")
            return
        }
        LaunchedEffect(state.user.id) {
            requestNotificationPermissionIfNeeded(automatic = true)
            recoverPlayPurchasesOnForeground()
        }
        val access by appViewModel.currentAccess.collectAsState()
        val overview = (access as? com.johnsontech.kanbantasker.core.model.AccessState.Granted)?.overview
        androidx.compose.runtime.CompositionLocalProvider(
            LocalCommerceVisible provides (overview?.unmetered != true),
            LocalHostedCatalog provides (BuildConfig.ENVIRONMENT != "community"),
        ) {
            navigationHost.Content()
        }
    }

    private fun recoverPlayPurchasesOnForeground() {
        if (!BuildConfig.PLAY_BILLING_ENABLED || playPurchaseRecoveryJob?.isActive == true) return
        playPurchaseRecoveryJob =
            lifecycleScope.launch {
                try {
                    playBilling.connect()
                    playBilling.recoverPurchases(
                        reconcileAcknowledgedSubscriptions = false,
                        refreshOverview = true,
                    )
                } finally {
                    playPurchaseRecoveryJob = null
                }
            }
    }

    private fun consumeTaskRecovery(intent: Intent?) {
        val id = intent?.getStringExtra(TASK_RECOVERY_ID) ?: return
        intent.removeExtra(TASK_RECOVERY_ID)
        val target = taskLinkRecovery.take(id) ?: return
        appViewModel.requestTaskDeepLink(target.workspaceId, target.taskId, target.owner)
    }

    private fun restartForAuthorityChange(accountChanged: Boolean) {
        mobileCallbacks.clearSecrets()
        accountFlows.clear()
        taskEditorViewModel.close()
        val restart = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        taskLinkRecovery.clear()
        if (!accountChanged) {
            appViewModel.takeTaskForRecovery()?.let { target ->
                restart.putExtra(TASK_RECOVERY_ID, taskLinkRecovery.offer(target))
            }
        }
        finish()
        startActivity(restart)
    }

    private fun requestNotificationPermissionIfNeeded(automatic: Boolean) {
        // Independent builds have no Firebase configuration. Changing the account
        // preference still affects other registered devices.
        if (BuildConfig.ENVIRONMENT == "community") return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val permission = android.Manifest.permission.POST_NOTIFICATIONS
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) return
        val preferences = getSharedPreferences("notification_permission", MODE_PRIVATE)
        val requested = preferences.getBoolean("requested", false)
        if (automatic && requested) return
        if (!automatic && requested && !shouldShowRequestPermissionRationale(permission)) {
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
            )
            return
        }
        preferences.edit { putBoolean("requested", true) }
        notificationPermissionLauncher.launch(permission)
    }
}
