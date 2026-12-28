package com.zhousl.aether

import android.app.Application
import android.content.Context
import android.os.Build
import android.webkit.WebView
import java.io.File
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.posthog.android.PostHogAndroid
import com.posthog.android.PostHogAndroidConfig
import com.zhousl.aether.data.AgentExtensionsRepository
import com.zhousl.aether.data.AlpineChromeController
import com.zhousl.aether.data.AgentModeController
import com.zhousl.aether.data.AgentSkillManager
import com.zhousl.aether.data.AetherAppExtensionManager
import com.zhousl.aether.data.AetherModKernel
import com.zhousl.aether.data.HostedApps
import com.zhousl.aether.data.AetherDiagnosticLogger
import com.zhousl.aether.data.AetherToolExecutor
import com.zhousl.aether.data.ChatRepository
import com.zhousl.aether.data.PiExtensionManager
import com.zhousl.aether.data.PiExtensionStateRepository
import com.zhousl.aether.data.RootSetupController
import com.zhousl.aether.data.RuntimeWorkspaceFileBridge
import com.zhousl.aether.data.ChatStateStore
import com.zhousl.aether.data.ScheduledTask
import com.zhousl.aether.data.ScheduledTaskManager
import com.zhousl.aether.data.ScheduledTaskRepository
import com.zhousl.aether.data.ScheduledTaskScheduler
import com.zhousl.aether.data.SessionExecutionManager
import com.zhousl.aether.data.SettingsRepository
import com.zhousl.aether.data.WorkspaceFileBridge
import com.zhousl.aether.data.runCatchingCancellable
import com.zhousl.aether.data.pi.PiCompletionClient
import com.zhousl.aether.data.pi.PiAgentRunner
import com.zhousl.aether.data.pi.PiKernelBridge
import com.zhousl.aether.mod.AetherNativeModManager
import com.zhousl.aether.runtime.AlpineRuntime
import com.zhousl.aether.runtime.RuntimeRouter
import com.zhousl.aether.runtime.TermuxRuntime
import com.zhousl.aether.termux.TermuxBashTool
import com.zhousl.aether.termux.TermuxRuntimeOperations
import kotlinx.coroutines.CoroutineExceptionHandler
import com.zhousl.aether.data.LlmProviderConfig
import com.zhousl.aether.ui.OpenCodeQuotaCacheProvider
import com.zhousl.aether.ui.StartupQuotaRefresh
import com.zhousl.aether.ui.LiveOpenCodeQuota
import com.zhousl.aether.ui.OpenCodeQuotaRefreshTrigger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AetherApplication : Application() {
    private var projectWebProcess = false
    internal var isolatedProjectWebReady = false
        private set

    val uiSession by lazy(LazyThreadSafetyMode.NONE) {
        check(!projectWebProcess) { "Main UI state is unavailable in the project browser process." }
        AetherUiSession()
    }
    val runtime: AetherAppRuntime by lazy(LazyThreadSafetyMode.NONE) {
        check(!projectWebProcess) { "Main app state is unavailable in the project browser process." }
        AetherAppRuntime(this)
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        projectWebProcess = currentAetherProcessName() == "${base.packageName}:project_web"
        // Application attachment occurs before content providers are created. No other
        // android.webkit APIs may be used here until the isolated suffix is in place.
        if (projectWebProcess && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            isolatedProjectWebReady = try {
                WebView.setDataDirectorySuffix("project_web")
                true
            } catch (_: RuntimeException) {
                false
            } catch (_: LinkageError) {
                false
            }
        }
    }
    @Volatile
    private var isPostHogInitialized = false

    override fun onCreate() {
        super.onCreate()
        if (!projectWebProcess) runtime.initialize()
    }

    override fun onTerminate() {
        if (!projectWebProcess) runtime.nativeModManager.shutdown()
        super.onTerminate()
    }

    fun initializePostHog() {
        if (projectWebProcess || isPostHogInitialized || BuildConfig.POSTHOG_API_KEY.isBlank()) return
        synchronized(this) {
            if (isPostHogInitialized || BuildConfig.POSTHOG_API_KEY.isBlank()) return
            val config = PostHogAndroidConfig(
                apiKey = BuildConfig.POSTHOG_API_KEY,
                host = BuildConfig.POSTHOG_HOST,
            ).apply {
                captureApplicationLifecycleEvents = true
                captureDeepLinks = true
                captureScreenViews = true
                debug = BuildConfig.DEBUG
                releaseIdentifier = "${BuildConfig.APPLICATION_ID}@${BuildConfig.VERSION_NAME}+${BuildConfig.VERSION_CODE}"
                errorTrackingConfig.autoCapture = true
                errorTrackingConfig.inAppIncludes.addAll(
                    listOf(
                        "com.zhousl.aether",
                        "com.baimoqilin.aether",
                    ),
                )
            }
            PostHogAndroid.setup(this, config)
            isPostHogInitialized = true
        }
    }
}

private fun currentAetherProcessName(): String? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        Application.getProcessName()
    } else {
        // The private Activity is not launched on these versions. Keep this guard so
        // even a framework restoration cannot initialize the main runtime here.
        runCatching {
            File("/proc/self/cmdline").inputStream().use { input ->
                val bytes = ByteArray(1024)
                val count = input.read(bytes)
                if (count <= 0) null else {
                    val stop = (0 until count).firstOrNull { bytes[it] == 0.toByte() } ?: count
                    String(bytes, 0, stop, Charsets.UTF_8)
                }
            }
        }.getOrNull()
    }

class AetherAppRuntime(
    private val application: AetherApplication,
) {
    val diagnosticLogger = AetherDiagnosticLogger(application)
    internal val liveOpenCodeQuota by lazy {
        LiveOpenCodeQuota(save = OpenCodeQuotaCacheProvider.get(application)::save)
    }
    private val startupQuotaRefresh by lazy {
        StartupQuotaRefresh(save = OpenCodeQuotaCacheProvider.get(application)::save,
            refreshAccount = { liveOpenCodeQuota.refresh(it, OpenCodeQuotaRefreshTrigger.Visible) })
    }

    internal fun refreshQuotaAtStartup(accounts: List<LlmProviderConfig>) {
        liveOpenCodeQuota.setAccounts(accounts)
        startupQuotaRefresh.setAccounts(accounts)
        if (accounts.isNotEmpty()) appScope.launch { startupQuotaRefresh.refresh() }
    }

    private val appScope = CoroutineScope(
        SupervisorJob() +
            Dispatchers.Default +
            CoroutineExceptionHandler { _, throwable ->
                diagnosticLogger.exception(
                    category = "coroutine",
                    event = "uncaught_exception",
                    throwable = throwable,
                )
            }
    )

    val settingsRepository = SettingsRepository(application)
    val piExtensionStateRepository = PiExtensionStateRepository(application)
    val modKernel = AetherModKernel()
    val sharedDocuments = com.zhousl.aether.data.SharedDocuments(application, modKernel, diagnosticLogger)
    val hostedApps = HostedApps(application, modKernel, sharedDocuments, diagnosticLogger)
    val extensionUsageLedger = com.zhousl.aether.data.ExtensionUsageLedger(application)
    val chatRepository = ChatRepository(application)
    val extensionsRepository = AgentExtensionsRepository(application)
    val scheduledTaskRepository = ScheduledTaskRepository(application)
    val bashTool = TermuxBashTool(
        context = application,
        diagnosticLogger = diagnosticLogger,
    )
    val termuxRuntime = TermuxRuntime(bashTool)
    val alpineRuntime = AlpineRuntime(
        context = application,
        diagnosticLogger = diagnosticLogger,
    )
    val piKernelBridge = PiKernelBridge(
        alpineRuntime = alpineRuntime,
        diagnosticLogger = diagnosticLogger,
    )
    val nativeModManager = AetherNativeModManager(
        context = application,
        application = application,
        alpineRuntime = alpineRuntime,
        piKernelBridge = piKernelBridge,
        kernel = modKernel,
        piExtensionStateRepository = piExtensionStateRepository,
        diagnosticLogger = diagnosticLogger,
    )
    val piCompletionClient = PiCompletionClient(
        bridge = piKernelBridge,
        settingsRepository = settingsRepository,
    )
    val runtimeRouter = RuntimeRouter(
        termuxRuntime = termuxRuntime,
        alpineRuntime = alpineRuntime,
    )
    val rootSetupController = RootSetupController(context = application)
    val workspaceFileBridge = WorkspaceFileBridge(
        context = application,
        bashTool = bashTool,
    )
    val runtimeWorkspaceFileBridge = RuntimeWorkspaceFileBridge(
        context = application,
        runtimeRouter = runtimeRouter,
        alpineRuntime = alpineRuntime,
        termuxFileBridge = workspaceFileBridge,
    )
    val agentModeController = AgentModeController(
        context = application,
        bashTool = bashTool,
        runtimeWorkspaceFileBridge = runtimeWorkspaceFileBridge,
        diagnosticLogger = diagnosticLogger,
    )
    val alpineChromeController = AlpineChromeController(
        context = application,
        alpineRuntime = alpineRuntime,
        diagnosticLogger = diagnosticLogger,
    )
    val skillManager = AgentSkillManager(
        context = application,
        extensionsRepository = extensionsRepository,
    )
    val piExtensionManager = PiExtensionManager(
        context = application,
        alpineRuntime = alpineRuntime,
        piKernelBridge = piKernelBridge,
        skillManager = skillManager,
        stateRepository = piExtensionStateRepository,
    )
    val aetherAppExtensionManager = AetherAppExtensionManager(
        bridge = piKernelBridge,
        scope = appScope,
        diagnosticLogger = diagnosticLogger,
        modKernel = modKernel,
        loadOptionsProvider = piExtensionStateRepository::loadOptions,
    )
    val piAgentRunner = PiAgentRunner(
        bridge = piKernelBridge,
        settingsRepository = settingsRepository,
        piExtensionStateRepository = piExtensionStateRepository,
        appExtensionManager = aetherAppExtensionManager,
        alpineChromeController = alpineChromeController,
        termuxRuntimeOperations = TermuxRuntimeOperations(bashTool),
        diagnosticLogger = diagnosticLogger,
        toolExecutor = AetherToolExecutor(
            runtimeRouter = runtimeRouter,
            agentModeController = agentModeController,
        ),
    )
    val appForegroundTracker = AppForegroundTracker()
    val notificationController = AetherNotificationController(application)
    val scheduledTaskScheduler = ScheduledTaskScheduler(
        context = application,
        diagnosticLogger = diagnosticLogger,
    )
    val scheduledTaskManager = ScheduledTaskManager(
        repository = scheduledTaskRepository,
        scheduler = scheduledTaskScheduler,
    )
    val chatStateStore = ChatStateStore(
        scope = appScope,
        chatRepository = chatRepository,
    )
    val sessionExecutionManager = SessionExecutionManager(
        application = application,
        scope = appScope,
        settingsRepository = settingsRepository,
        extensionsRepository = extensionsRepository,
        chatStateStore = chatStateStore,
        chatRepository = chatRepository,
        bashTool = bashTool,
        runtimeRouter = runtimeRouter,
        workspaceFileBridge = workspaceFileBridge,
        rootSetupController = rootSetupController,
        agentModeController = agentModeController,
        skillManager = skillManager,
        piExtensionManager = piExtensionManager,
        scheduledTaskManager = scheduledTaskManager,
        notificationController = notificationController,
        appForegroundTracker = appForegroundTracker,
        diagnosticLogger = diagnosticLogger,
        piCompletionClient = piCompletionClient,
        piKernelBridge = piKernelBridge,
        piAgentRunner = piAgentRunner,
        onProviderTurnCompleted = { account ->
            appScope.launch { liveOpenCodeQuota.refresh(account, OpenCodeQuotaRefreshTrigger.Used) }
        },
    )

    fun initialize() {
        if (BuildConfig.SHOWCASE_MODE) {
            appScope.launch {
                val current = settingsRepository.settings.first()
                settingsRepository.replaceImportedSettings(
                    settings = current.copy(
                        onboardingSeenVersion = com.zhousl.aether.data.CurrentOnboardingVersion,
                        onboardingCompletedVersion = com.zhousl.aether.data.CurrentOnboardingVersion,
                        defaultChatModelKey = "showcase-openai::gpt-6-astra",
                        modelId = "gpt-6-astra", reasoningEffort = "low",
                        keepTasksRunningInBackground = false, notifyOnTaskCompletion = false,
                    ),
                    providerConfigs = com.zhousl.aether.data.ShowcaseCatalog.providers(),
                )
            }
            return
        }
        diagnosticLogger.installUncaughtExceptionHandler()
        diagnosticLogger.event(
            category = "app",
            event = "startup",
            details = mapOf(
                "version_name" to BuildConfig.VERSION_NAME,
                "version_code" to BuildConfig.VERSION_CODE,
                "debug" to BuildConfig.DEBUG,
            ),
        )
        notificationController.ensureChannels()
        ProcessLifecycleOwner.get().lifecycle.addObserver(appForegroundTracker)
        appScope.launch {
            nativeModManager.initialize()
        }
        appScope.launch {
            alpineRuntime.refreshApkRepositoriesForCurrentNetwork()
        }
        appScope.launch {
            settingsRepository.migrateLegacyProvidersToPi()
        }
        appScope.launch {
            settingsRepository.repairBuiltInSkillSelectionDefaults()
            skillManager.syncBuiltInSkills().onFailure { throwable ->
                diagnosticLogger.exception(
                    category = "skills",
                    event = "builtin_sync_failed",
                    throwable = throwable,
                )
            }
        }
        appScope.launch {
            if (settingsRepository.settings.first().privacyPolicyAccepted) {
                initializePostHog()
            }
        }
        appScope.launch {
            scheduledTaskManager.rescheduleAll()
        }
    }

    fun initializePostHog() {
        application.initializePostHog()
    }

    fun handleScheduledTaskAlarm(
        taskId: String,
        pendingResult: android.content.BroadcastReceiver.PendingResult,
    ) {
        diagnosticLogger.event(
            category = "scheduled_task",
            event = "alarm_received",
            details = mapOf("task_id" to taskId),
        )
        appScope.launch {
            try {
                val task = scheduledTaskManager.markTriggeredAndScheduleNext(taskId)
                if (task == null) {
                    diagnosticLogger.event(
                        category = "scheduled_task",
                        event = "trigger_missing_task",
                        level = "warn",
                        details = mapOf("task_id" to taskId),
                    )
                    return@launch
                }
                val started = startScheduledTaskFromAlarm(task)
                diagnosticLogger.event(
                    category = "scheduled_task",
                    event = if (started) "trigger_started" else "trigger_skipped",
                    level = if (started) "info" else "warn",
                    details = mapOf("task_id" to taskId),
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun startScheduledTaskFromAlarm(task: ScheduledTask): Boolean {
        return try {
            if (settingsRepository.settings.first().keepTasksRunningInBackground) {
                runCatchingCancellable {
                    AetherForegroundService.ensureRunning(application)
                }.onFailure { throwable ->
                    diagnosticLogger.exception(
                        category = "scheduled_task",
                        event = "foreground_service_start_failed",
                        throwable = throwable,
                        details = mapOf("task_id" to task.id),
                    )
                }
            }
            sessionExecutionManager.startScheduledTask(task)
        } catch (throwable: Throwable) {
            if (throwable is CancellationException) throw throwable
            diagnosticLogger.exception(
                category = "scheduled_task",
                event = "trigger_start_failed",
                throwable = throwable,
                details = mapOf("task_id" to task.id),
            )
            false
        }
    }

    fun rescheduleScheduledTasks(
        pendingResult: android.content.BroadcastReceiver.PendingResult,
    ) {
        appScope.launch {
            try {
                scheduledTaskManager.rescheduleAll()
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class AppForegroundTracker : DefaultLifecycleObserver {
    private val _isForeground = MutableStateFlow(false)

    val isForeground: StateFlow<Boolean> = _isForeground.asStateFlow()

    override fun onStart(owner: LifecycleOwner) {
        _isForeground.value = true
    }

    override fun onStop(owner: LifecycleOwner) {
        _isForeground.value = false
    }
}

val Context.aetherRuntime: AetherAppRuntime
    get() = (applicationContext as AetherApplication).runtime
