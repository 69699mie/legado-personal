package io.legado.app.ui.main

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.text.format.DateUtils
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.graphics.scale
import androidx.core.view.ViewCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.ui.NavDisplay
import coil3.compose.AsyncImage
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.DynamicColorsOptions
import io.legado.app.BuildConfig
import io.legado.app.R
import io.legado.app.base.BaseComposeActivity
import io.legado.app.constant.AppConst.appInfo
import io.legado.app.constant.EventBus
import io.legado.app.constant.PreferKey
import io.legado.app.core.ui.player.playerUnderlaySemantics
import io.legado.app.data.repository.ReadAloudSettingsRepository
import io.legado.app.domain.gateway.BackupSettingsGateway
import io.legado.app.domain.gateway.MangaSettingsGateway
import io.legado.app.domain.gateway.OtherSettingsGateway
import io.legado.app.domain.gateway.PlaybackCapsuleGateway
import io.legado.app.domain.gateway.ThemeSettingsGateway
import io.legado.app.domain.model.PlaybackCapsuleSource
import io.legado.app.domain.model.PlaybackCapsuleState
import io.legado.app.help.LocalNetworkAccess
import io.legado.app.help.book.BookHelp
import io.legado.app.help.config.LocalConfig
import io.legado.app.help.coroutine.Coroutine
import io.legado.app.help.http.LocalNetworkBlockedNotifier
import io.legado.app.help.AppWebDav
import io.legado.app.help.storage.Backup
import org.json.JSONObject
import io.legado.app.help.update.AppUpdateGitHub
import io.legado.app.lib.dialogs.alert
import io.legado.app.lib.theme.primaryColor
import io.legado.app.model.AudioPlay
import io.legado.app.service.WebService
import io.legado.app.ui.about.MarkdownSheet
import io.legado.app.ui.about.UpdateDialog
import io.legado.app.ui.book.audio.AudioPlayViewModel
import io.legado.app.ui.book.read.ReadAloudControlsRequestBus
import io.legado.app.ui.book.read.ReadBookInputHandler
import io.legado.app.ui.book.read.ReadBookRouteHost
import io.legado.app.ui.book.read.page.entities.PageDirection
import io.legado.app.ui.book.readaloud.ReadAloudPlayerMorphHost
import io.legado.app.ui.book.readaloud.ReadAloudPlayerOverlayBus
import io.legado.app.ui.book.readaloud.ReadAloudShellHost
import io.legado.app.ui.book.readaloud.morph.CapsuleAnchorKind
import io.legado.app.ui.book.readaloud.morph.LocalReadAloudMorph
import io.legado.app.ui.book.readaloud.morph.rememberReadAloudMorphState
import io.legado.app.ui.book.readaloud.player.ReadAloudPlayerViewModel
import io.legado.app.ui.main.bookshelf.BookshelfCoverPreloader
import io.legado.app.ui.main.video.LocalVideoPlayerViewModel
import io.legado.app.ui.main.video.VideoScraperViewModel
import io.legado.app.ui.theme.LocalAppUiConfiguration
import io.legado.app.ui.widget.components.privacy.PrivateAppStartGate
import io.legado.app.utils.LogUtils
import io.legado.app.utils.eventBus.FlowEventBus
import io.legado.app.utils.getPrefString
import io.legado.app.utils.showDialogFragment
import io.legado.app.utils.startActivity
import io.legado.app.utils.toastOnUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers.IO
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import org.koin.androidx.compose.koinViewModel
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

open class MainActivity : BaseComposeActivity(), AudioPlay.CallBack {

    private data class RouteEvent(
        val route: NavKey,
        val resetToHome: Boolean,
    )

    internal var activeAudioPlayViewModel: AudioPlayViewModel? = null
    private val textSheetFlow = MutableStateFlow<TextSheetData?>(null)

    fun showTextSheet(title: String, content: String, onDismiss: (() -> Unit)? = null) {
        textSheetFlow.value = TextSheetData(title, content, onDismiss)
    }

    companion object {
        private const val KEY_RESTORE_READ_ROUTE = "restoreReadRoute"
        private const val KEY_RESTORE_READ_BOOK_URL = "restoreReadBookUrl"
        private const val KEY_RESTORE_READ_ALOUD = "restoreReadAloud"
        private const val KEY_RESTORE_READ_IN_BOOKSHELF = "restoreReadInBookshelf"
        private const val KEY_RESTORE_READ_CHAPTER_CHANGED = "restoreReadChapterChanged"
        private val startupUpdateCheckGate = ProcessStartupUpdateCheckGate()

        @Volatile var hasActiveReadBookRoute: Boolean = false
        @Volatile var hasActiveAudioPlayRoute: Boolean = false
        @Volatile var hasActiveSourceLoginRoute: Boolean = false

        fun createLauncherIntent(context: Context): Intent = MainIntent.createLauncherIntent(context)
        fun createHomeIntent(context: Context): Intent = MainIntent.createHomeIntent(context)
        fun createSourceLoginIntent(context: Context, type: io.legado.app.ui.login.SourceLoginType, sourceKey: String? = null, bookUrl: String? = null): Intent = MainIntent.createSourceLoginIntent(context, type, sourceKey, bookUrl)
        fun createWebViewIntent(context: Context, title: String? = null, url: String, sourceOrigin: String? = null, sourceName: String? = null, sourceType: Int? = null, sourceVerificationEnable: Boolean = false, refetchAfterSuccess: Boolean = true, html: String? = null): Intent = MainIntent.createWebViewIntent(context, title, url, sourceOrigin, sourceName, sourceType, sourceVerificationEnable, refetchAfterSuccess, html)
        fun createBookSourceManageIntent(context: Context, importSource: String? = null) = MainIntent.createBookSourceManageIntent(context, importSource)
        fun createBookSourceEditIntent(context: Context, sourceUrl: String? = null) = MainIntent.createBookSourceEditIntent(context, sourceUrl)
        fun createRssSourceManageIntent(context: Context) = MainIntent.createRssSourceManageIntent(context)
        fun createRssSourceEditIntent(context: Context, sourceUrl: String? = null) = MainIntent.createRssSourceEditIntent(context, sourceUrl)
        fun createBookSourceDebugIntent(context: Context, sourceUrl: String?) = MainIntent.createBookSourceDebugIntent(context, sourceUrl)
        fun createRssSourceDebugIntent(context: Context, sourceUrl: String?) = MainIntent.createRssSourceDebugIntent(context, sourceUrl)
        fun createIntent(context: Context, configTag: String? = null): Intent = MainIntent.createIntent(context, configTag)
        fun createRssSortIntent(context: Context, sourceUrl: String, sortUrl: String? = null, key: String? = null): Intent = MainIntent.createRssSortIntent(context, sourceUrl, sortUrl, key)
        fun createRssReadIntent(context: Context, title: String? = null, origin: String, link: String? = null, openUrl: String? = null): Intent = MainIntent.createRssReadIntent(context, title, origin, link, openUrl)
        fun createBookshelfManageScreenIntent(context: Context, groupId: Long = -1L): Intent = MainIntent.createBookshelfManageScreenIntent(context, groupId)
        fun createCacheIntent(context: Context, groupId: Long = -1L): Intent = MainIntent.createCacheIntent(context, groupId)
        fun createBookCacheManageIntent(context: Context): Intent = MainIntent.createBookCacheManageIntent(context)
        fun createReadBookIntent(context: Context, bookUrl: String? = null, readAloud: Boolean = false, inBookshelf: Boolean = true, chapterChanged: Boolean = false): Intent = MainIntent.createReadBookIntent(context, bookUrl, readAloud, inBookshelf, chapterChanged)
        fun createReadBookMediaControlIntent(context: Context): Intent = MainIntent.createReadBookMediaControlIntent(context)
        fun createReadMangaIntent(context: Context, bookUrl: String? = null, inBookshelf: Boolean = true, chapterChanged: Boolean = false): Intent = MainIntent.createReadMangaIntent(context, bookUrl, inBookshelf, chapterChanged)
        fun createAudioPlayIntent(context: Context, bookUrl: String? = null, inBookshelf: Boolean = true): Intent = MainIntent.createAudioPlayIntent(context, bookUrl, inBookshelf)
        fun createSearchIntent(context: Context, key: String? = null, scopeRaw: String? = null): Intent = MainIntent.createSearchIntent(context, key, scopeRaw)
        fun createBookInfoIntent(context: Context, name: String? = null, author: String? = null, bookUrl: String, origin: String? = null, coverPath: String? = null): Intent = MainIntent.createBookInfoIntent(context, name, author, bookUrl, origin, coverPath)
        fun createBookCharacterDetailIntent(context: Context, bookUrl: String, characterId: String? = null): Intent = MainIntent.createBookCharacterDetailIntent(context, bookUrl, characterId)
        fun createBookCharacterNetworkIntent(context: Context, bookUrl: String): Intent = MainIntent.createBookCharacterNetworkIntent(context, bookUrl)
        fun createBookKnowledgeListIntent(context: Context, bookUrl: String): Intent = MainIntent.createBookKnowledgeListIntent(context, bookUrl)
        fun createBookCharacterListIntent(context: Context, bookUrl: String): Intent = MainIntent.createBookCharacterListIntent(context, bookUrl)
        fun createBookKnowledgeDetailIntent(context: Context, bookUrl: String, entryId: String? = null): Intent = MainIntent.createBookKnowledgeDetailIntent(context, bookUrl, entryId)
        fun createBookEventListIntent(context: Context, bookUrl: String): Intent = MainIntent.createBookEventListIntent(context, bookUrl)
        fun createBookEventDetailIntent(context: Context, bookUrl: String, eventId: String? = null): Intent = MainIntent.createBookEventDetailIntent(context, bookUrl, eventId)
        fun createExploreShowIntent(context: Context, exploreName: String? = null, sourceUrl: String, exploreUrl: String? = null): Intent = MainIntent.createExploreShowIntent(context, exploreName, sourceUrl, exploreUrl)
    }

    private val viewModel by viewModel<MainViewModel>()
    private val bookshelfCoverPreloader by inject<BookshelfCoverPreloader>()
    private val otherSettingsGateway by inject<OtherSettingsGateway>()
    private val mangaSettingsGateway by inject<MangaSettingsGateway>()
    private val backupSettingsGateway by inject<BackupSettingsGateway>()
    private val readAloudSettingsRepository by inject<ReadAloudSettingsRepository>()
    private val themeGateway by inject<ThemeSettingsGateway>()
    internal val navRouteTracker by inject<MainNavRouteTracker>()
    private val routeEvents = MutableSharedFlow<RouteEvent>(extraBufferCapacity = 1)
    
    private val webServiceLocalNetworkPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) WebService.startForeground(this) else toastOnUi(R.string.web_service_local_network_permission_denied) }
    private val localNetworkRequestPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (!granted) toastOnUi(R.string.local_network_permission_required) }
    
    private var shouldApplyDefaultToRead = true
    private var restoredReadBookRoute: MainRouteReadBook? = null
    internal var activeReadBookInputHandler: ReadBookInputHandler? = null
    internal var activeReadBookRoute: MainRouteReadBook? = null
    internal var activeMangaKeyHandler: ((Int) -> Boolean)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        shouldApplyDefaultToRead = savedInstanceState == null
        restoredReadBookRoute = savedInstanceState?.restoreReadBookRoute() ?: navRouteTracker.lastReadBookRoute()
        super.onCreate(savedInstanceState)

        if (getPrefString("app_theme", "0") == "12") {
            if (themeGateway.currentSettings.customMode == "accent") setTheme(R.style.ThemeOverlay_WhiteBackground)
            val colorImagePath = getPrefString(PreferKey.colorImage)
            if (!colorImagePath.isNullOrBlank()) {
                val file = File(colorImagePath)
                if (file.exists()) {
                    val bitmap = BitmapFactory.decodeFile(file.absolutePath)
                    if (bitmap != null) {
                        val targetWidth = (bitmap.width / 4).coerceAtMost(256)
                        val targetHeight = (bitmap.height / 4).coerceAtMost(256)
                        val scaledBitmap = bitmap.scale(targetWidth, targetHeight, false)
                        DynamicColors.applyToActivitiesIfAvailable(application, DynamicColorsOptions.Builder().setContentBasedSource(scaledBitmap).build())
                        bitmap.recycle()
                    }
                }
            } else {
                DynamicColors.applyToActivitiesIfAvailable(application, DynamicColorsOptions.Builder().setContentBasedSource(this.primaryColor).build())
            }
        }

        if (checkStartupRoute()) return
        val shouldAutoCheckUpdate = startupUpdateCheckGate.consume(otherSettingsGateway.currentSettings.autoCheckUpdateOnStart)
        val requestWebService = otherSettingsGateway.currentSettings.webServiceAutoStart || intent?.getBooleanExtra(MainIntent.EXTRA_WEB_SERVICE_LOCAL_NETWORK, false) == true
        if (requestWebService) startWebServiceWithLocalNetworkPermission()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                FlowEventBus.with<Unit>(EventBus.LOCAL_NETWORK_PERMISSION_REQUIRED).collect { requestLocalNetworkPermissionIfBlocked() }
            }
        }
        lifecycleScope.launch {
            upVersion(); backupSync()
            val isAutoRefreshedBook = savedInstanceState?.getBoolean("isAutoRefreshedBook") ?: false
            if (otherSettingsGateway.currentSettings.autoRefresh && !isAutoRefreshedBook) viewModel.upAllBookToc()
            if (shouldAutoCheckUpdate) checkUpdateOnStart()
        }
        lifecycleScope.launch { runCatching { bookshelfCoverPreloader.preloadCurrentGroupFirstScreen() } }

        // 🌟 启动后自动备份：此前 autoBack 只在 onDestroy 触发，
        // 导致设置里的"每次启动/每小时"等间隔选项实际不生效。
        if (!BuildConfig.DEBUG) {
            lifecycleScope.launch {
                kotlinx.coroutines.delay(10_000)
                Backup.autoBack(this@MainActivity)
            }
        }
    }

    private fun startWebServiceWithLocalNetworkPermission() {
        if (LocalNetworkAccess.isGranted(this)) WebService.startForeground(this) else webServiceLocalNetworkPermissionLauncher.launch("android.permission.ACCESS_LOCAL_NETWORK")
    }

    override fun onResume() {
        super.onResume()
        requestLocalNetworkPermissionIfBlocked()
        requestInsetsAndLayout()
    }

    /**
     * 🌟 切到后台时收尾备份：按 Home、切到别的 App 都走这里。
     * 指纹没变化会自动跳过，不会重复上传。
     */
    override fun onStop() {
        super.onStop()
        if (!BuildConfig.DEBUG) Backup.backupNow(this)
    }

    private fun requestLocalNetworkPermissionIfBlocked() {
        if (!LocalNetworkBlockedNotifier.consumePermissionRequest()) return
        if (LocalNetworkAccess.isGranted(this)) return
        localNetworkRequestPermissionLauncher.launch("android.permission.ACCESS_LOCAL_NETWORK")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent); setIntent(intent)
        if (intent.getBooleanExtra(MainIntent.EXTRA_OPEN_READ_ALOUD_PLAYER, false)) { ReadAloudPlayerOverlayBus.request(); return }
        if (intent.getBooleanExtra(MainIntent.EXTRA_WEB_SERVICE_LOCAL_NETWORK, false)) { startWebServiceWithLocalNetworkPermission(); return }
        if (!intent.hasExplicitStartRoute()) return
        routeEvents.tryEmit(RouteEvent(route = MainNavigator.resolveStartRoute(intent), resetToHome = MainIntent.shouldOpenRouteWithHomeParent(intent)))
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig); requestInsetsAndLayout()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig); requestInsetsAndLayout()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (!isInPictureInPictureMode) {
            window?.decorView?.postDelayed({ if (window?.decorView?.isAttachedToWindow == true) requestInsetsAndLayout() }, 300L)
        }
    }

    private fun requestInsetsAndLayout() {
        window?.decorView?.let { decorView -> ViewCompat.requestApplyInsets(decorView); decorView.requestLayout() }
    }

    @OptIn(ExperimentalSharedTransitionApi::class)
    @Composable
    override fun Content() {
        val videoViewModel: VideoScraperViewModel = koinViewModel()
        val videoUiState by videoViewModel.uiState.collectAsStateWithLifecycle()

        var showSplashOverlay by remember { mutableStateOf(true) }

        // 启动遮罩时序（509）：
        // 1) 最短展示 1200ms，保证底部三点动画完整播一轮，避免“一闪而过”；
        // 2) 最短时长到且首页内容就绪（加载结束或已有列表）后再撤，撤前留一点点渲染时间；
        // 3) 3000ms 无条件兜底，弱网/首次隐私门/异常状态下绝不永久挡住操作。
        // 计时类 effect 一律用 Unit 键只跑一次；数据就绪判断单独放一个 effect，
        // 避免 seriesList 刷新把 delay 计时反复重置。
        var splashMinElapsed by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(1200)
            splashMinElapsed = true
        }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(3000)
            showSplashOverlay = false
        }
        LaunchedEffect(splashMinElapsed, videoUiState.isLoading, videoUiState.seriesList) {
            if (splashMinElapsed && (!videoUiState.isLoading || videoUiState.seriesList.isNotEmpty())) {
                kotlinx.coroutines.delay(50) // 留一点点给系统渲染
                showSplashOverlay = false
            }
        }

        val orientation = resources.configuration.orientation
        val smallestWidthDp = resources.configuration.smallestScreenWidthDp
        val configuration = LocalAppUiConfiguration.current
        val predictiveBackEnabled by rememberUpdatedState(configuration.appShell.predictiveBackEnabled)
        val tabletInterface = configuration.appShell.tabletInterface
        val defaultToReadFlow = remember(otherSettingsGateway) { otherSettingsGateway.settings.map { it.defaultToRead }.distinctUntilChanged() }
        val defaultToRead by defaultToReadFlow.collectAsStateWithLifecycle(otherSettingsGateway.currentSettings.defaultToRead)
        val mangaSettings by mangaSettingsGateway.settings.collectAsStateWithLifecycle(mangaSettingsGateway.currentSettings)

        val useRail = when (tabletInterface) {
            "always" -> true; "landscape" -> orientation == Configuration.ORIENTATION_LANDSCAPE; "off" -> false; "auto" -> smallestWidthDp >= 600; else -> false
        }

        val startRoutes = remember(defaultToRead) {
            val resolved = MainNavigator.resolveStartRoute(intent)
            val hasExplicitStartRoute = intent?.hasExplicitStartRoute() == true
            when {
                resolved is MainRouteAudioPlay -> arrayOf(MainRouteHome)
                MainIntent.shouldOpenRouteWithHomeParent(intent) -> if (resolved == MainRouteHome) arrayOf(MainRouteHome) else arrayOf(MainRouteHome, resolved)
                !hasExplicitStartRoute && restoredReadBookRoute != null -> arrayOf(MainRouteHome, restoredReadBookRoute!!)
                shouldApplyDefaultToRead && defaultToRead && resolved == MainRouteHome -> arrayOf(MainRouteHome, MainRouteReadBook())
                resolved is MainRouteSourceLogin -> arrayOf(MainRouteHome, resolved)
                else -> arrayOf(resolved)
            }
        }
        val backStack = rememberNavBackStack(*startRoutes)
        SideEffect { navRouteTracker.onBackStackChanged(backStack) }

        val pageShellPlayerViewModel: ReadAloudPlayerViewModel = org.koin.compose.koinInject()
        val pageShellPlayerState by pageShellPlayerViewModel.uiState.collectAsStateWithLifecycle()
        val pageShellAloudSettings by pageShellPlayerViewModel.readAloudSettings.collectAsStateWithLifecycle()
        val pageShellShowCapsule = pageShellAloudSettings.showReadAloudCapsule
        val pageShellCapsuleScope = rememberCoroutineScope()

        val initialAudioRoute = remember { MainNavigator.resolveStartRoute(intent) as? MainRouteAudioPlay }
        var initialAudioHandled by rememberSaveable { mutableStateOf(false) }
        var readAloudPlayerVisible by rememberSaveable { mutableStateOf(initialAudioRoute == null && intent.getBooleanExtra(MainIntent.EXTRA_OPEN_READ_ALOUD_PLAYER, false)) }
        var audioPlayerVisible by rememberSaveable { mutableStateOf(initialAudioRoute != null) }
        var audioPlayerBookUrl by rememberSaveable { mutableStateOf(initialAudioRoute?.bookUrl.orEmpty()) }
        var audioPlayerInBookshelf by rememberSaveable { mutableStateOf(initialAudioRoute?.inBookshelf ?: true) }
        var playerSource by rememberSaveable { mutableStateOf(if (initialAudioRoute != null) PlaybackCapsuleSource.AudioBook else PlaybackCapsuleSource.ReadAloud) }
        val readAloudMorph = rememberReadAloudMorphState()
        val playbackGateway: PlaybackCapsuleGateway = org.koin.compose.koinInject()
        val playbackCapsuleState by playbackGateway.state.collectAsStateWithLifecycle()
        val playerOpenMutex = remember { Mutex() }
        val morphPresent by remember { derivedStateOf { readAloudMorph.progress.value > 0f } }

        suspend fun openPlayer(request: PlaybackCapsuleState) = playerOpenMutex.withLock {
            val source = request.source ?: PlaybackCapsuleSource.ReadAloud
            val switchingPlayer = playerSource != source || (source == PlaybackCapsuleSource.AudioBook && audioPlayerBookUrl != request.bookUrl)
            if (switchingPlayer && readAloudMorph.progress.value > 0f) {
                readAloudPlayerVisible = false; audioPlayerVisible = false; snapshotFlow { readAloudMorph.progress.value }.first { it <= 0f }
            }
            playerSource = source
            if (source == PlaybackCapsuleSource.AudioBook) { audioPlayerBookUrl = request.bookUrl; audioPlayerInBookshelf = request.inBookshelf; audioPlayerVisible = true; readAloudPlayerVisible = false } else { readAloudPlayerVisible = true; audioPlayerVisible = false }
        }
        LaunchedEffect(Unit) {
            if (!initialAudioHandled) { initialAudioHandled = true; initialAudioRoute?.let { openPlayer(PlaybackCapsuleState(source = PlaybackCapsuleSource.AudioBook, bookUrl = it.bookUrl.orEmpty(), inBookshelf = it.inBookshelf)) } }
            ReadAloudPlayerOverlayBus.events.collect { openPlayer(it) }
        }
        val playerVisible = readAloudPlayerVisible || audioPlayerVisible
        val matchingCapsule = !playerVisible || capsuleMatchesPlayer(playbackCapsuleState, playerSource, audioPlayerBookUrl)
        SideEffect { readAloudMorph.reportCapsuleCoverLinked(playbackCapsuleState.source == null || matchingCapsule); if (!pageShellShowCapsule) readAloudMorph.clearStartAnchors() }
        val capsuleAnchorPreview = if (playerVisible && pageShellShowCapsule) PlaybackCapsuleState(source = playerSource) else null
        val currentRoute = backStack.lastOrNull()
        val onMainRoute = currentRoute is MainRouteHome
        val useFloatingBottomBar = LocalAppUiConfiguration.current.appShell.useFloatingBottomBar
        val useHomeCapsule = shouldUseHomePlaybackCapsule(onMainRoute, configuration.appShell.showBottomView, useFloatingBottomBar, useRail)
        SideEffect { readAloudMorph.expectCapsuleAnchors(if (!pageShellShowCapsule) null else if (useHomeCapsule) CapsuleAnchorKind.HomeBar else CapsuleAnchorKind.Global) }
        SideEffect { shouldApplyDefaultToRead = false }

        LaunchedEffect(backStack) {
            routeEvents.collect { event ->
                val audioRoute = event.route as? MainRouteAudioPlay
                if (audioRoute != null) openPlayer(PlaybackCapsuleState(source = PlaybackCapsuleSource.AudioBook, bookUrl = audioRoute.bookUrl.orEmpty(), inBookshelf = audioRoute.inBookshelf))
                else MainNavigator.navigateToRoute(backStack, event.route, navRouteTracker, event.resetToHome)
            }
        }
        LaunchedEffect(backStack) {
            snapshotFlow { backStack.toList() }.collect { navRouteTracker.onBackStackChanged(it); MainNavigator.onBackStackChanged() }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            SharedTransitionLayout {
                PrivateAppStartGate {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxSize().playerUnderlaySemantics(playerVisible || morphPresent)) {
                            CompositionLocalProvider(LocalVideoPlayerViewModel provides videoViewModel) {
                            NavDisplay(
                                backStack = backStack,
                                sharedTransitionScope = this@SharedTransitionLayout,
                                entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
                                sceneStrategies = listOf(
                                    remember { ModalOverlaySceneStrategy(isTopEntry = { backStack.lastOrNull()?.let { top -> NavEntry(top) {}.contentKey == it } == true }, predictiveBackEnabled = { predictiveBackEnabled }) },
                                    SinglePaneSceneStrategy()
                                ),
                                transitionSpec = { 
                                    (slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(durationMillis = NAV_SLIDE_DURATION_MILLIS, easing = FastOutSlowInEasing), initialOffset = { it }) + fadeIn(tween(durationMillis = NAV_FADE_DURATION_MILLIS, easing = LinearOutSlowInEasing))) togetherWith 
                                    (slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(durationMillis = NAV_SLIDE_DURATION_MILLIS, easing = FastOutSlowInEasing), targetOffset = { it / 4 }) + fadeOut(tween(durationMillis = NAV_FADE_DURATION_MILLIS, easing = LinearOutSlowInEasing))) 
                                },
                                popTransitionSpec = { 
                                    (slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(durationMillis = NAV_SLIDE_DURATION_MILLIS, easing = FastOutSlowInEasing), initialOffset = { -it / 4 }) + fadeIn(tween(durationMillis = NAV_FADE_DURATION_MILLIS, easing = LinearOutSlowInEasing))) togetherWith 
                                    (scaleOut(targetScale = 0.8f, animationSpec = tween(durationMillis = NAV_SLIDE_DURATION_MILLIS, easing = FastOutSlowInEasing)) + fadeOut(tween(durationMillis = NAV_FADE_DURATION_MILLIS))) 
                                },
                                predictivePopTransitionSpec = { 
                                    (slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(easing = FastOutSlowInEasing), initialOffset = { -it / 4 }) + fadeIn(tween(easing = LinearOutSlowInEasing))) togetherWith 
                                    (scaleOut(targetScale = 0.8f, animationSpec = tween(easing = FastOutSlowInEasing)) + fadeOut(tween())) 
                                },
                                onBack = { MainNavigator.navigateBack(this@MainActivity, backStack) },
                                entryProvider = mainEntryProvider(
                                    backStack = backStack,
                                    configuration = configuration,
                                    showMangaUi = mangaSettings.showMangaUi,
                                    useRail = useRail,
                                    sharedTransitionScope = this@SharedTransitionLayout,
                                    onNavigateToRoute = { route -> if (route is MainRouteAudioPlay) pageShellCapsuleScope.launch { openPlayer(PlaybackCapsuleState(source = PlaybackCapsuleSource.AudioBook, bookUrl = route.bookUrl.orEmpty(), inBookshelf = route.inBookshelf)) } else MainNavigator.navigateToRoute(backStack, route, navRouteTracker) },
                                    onNavigateBack = { MainNavigator.navigateBack(this@MainActivity, backStack, navRouteTracker) },
                                    readAloudMorph = readAloudMorph.takeIf { useHomeCapsule },
                                    homePlaybackCapsuleEnabled = useHomeCapsule,
                                    capsuleAnchorPreview = capsuleAnchorPreview
                                )
                            )
                            }
                        }
                        CompositionLocalProvider(LocalReadAloudMorph provides readAloudMorph.takeIf { !useHomeCapsule && (playerVisible || readAloudMorph.progress.isRunning) }) {
                            ReadAloudShellHost(
                                showCapsule = pageShellShowCapsule,
                                hidden = useHomeCapsule,
                                anchorPreview = capsuleAnchorPreview,
                                onCapsulePositionChanged = { x, y -> pageShellCapsuleScope.launch { readAloudSettingsRepository.putCapsulePosition(x, y) } },
                                onOpenPlayer = { ReadAloudPlayerOverlayBus.request(it) }
                            )
                        }
                        if (playerSource == PlaybackCapsuleSource.ReadAloud) {
                            ReadAloudPlayerMorphHost(
                                playerViewModel = pageShellPlayerViewModel,
                                playerState = pageShellPlayerState,
                                morph = readAloudMorph,
                                visible = readAloudPlayerVisible,
                                awaitCapsuleAnchor = pageShellShowCapsule,
                                predictiveBackEnabled = configuration.appShell.predictiveBackEnabled,
                                onDismiss = { readAloudPlayerVisible = false },
                                onSwitchToClassic = { bookUrl -> if (isReaderOnTop(backStack)) ReadAloudControlsRequestBus.request() else MainNavigator.navigateToRoute(backStack, MainRouteReadBook(bookUrl = bookUrl.ifBlank { null }), navRouteTracker) },
                                onOpenTtsEnginesAndVoices = { bookUrl -> MainNavigator.navigateToRoute(backStack, MainRouteCloudTtsEngines(bookUrl.takeIf(String::isNotBlank)), navRouteTracker) },
                                onOpenTtsCache = { MainNavigator.navigateToRoute(backStack, MainRouteTtsCache, navRouteTracker) },
                                onOpenBookVoiceCasting = { bookUrl -> if (bookUrl.isNotBlank()) MainNavigator.navigateToRoute(backStack, MainRouteBookVoiceCasting(bookUrl), navRouteTracker) },
                                onOpenReadAloudSubPage = { page -> MainNavigator.navigateToRoute(backStack, page.toMainRoute(), navRouteTracker) }
                            )
                        }
                        if (playerSource == PlaybackCapsuleSource.AudioBook && (audioPlayerVisible || morphPresent)) {
                            key(audioPlayerBookUrl, audioPlayerInBookshelf) { AudioPlayerMorphOverlay(audioPlayerBookUrl, audioPlayerInBookshelf, readAloudMorph, audioPlayerVisible, pageShellShowCapsule, configuration.appShell.predictiveBackEnabled, { audioPlayerVisible = false }) }
                        }
                    }
                    BackHandler(enabled = shouldHandleActivityBack(configuration.appShell.predictiveBackEnabled, playerVisible || morphPresent, backStack.size <= 1)) { MainNavigator.navigateBack(this@MainActivity, backStack) }
                }
            }
            TextSheetHost()

            AnimatedVisibility(
                visible = showSplashOverlay,
                enter = fadeIn(animationSpec = tween(durationMillis = 0)),
                // 509：首页已在不透明遮罩下完成首帧，退出只做 150ms 极短淡出，避免长时间与首页叠影
                exit = fadeOut(animationSpec = tween(durationMillis = 150))
            ) {
                SplashOverlay()
            }
        }
    }

    @Composable
    private fun TextSheetHost() {
        val sheet by textSheetFlow.collectAsStateWithLifecycle()
        sheet?.let { data -> MarkdownSheet(show = true, title = data.title, content = data.content, onDismissRequest = { textSheetFlow.value = null; data.onDismiss?.invoke() }) }
    }

    /**
     * 首启不再插入引导页：原来会先把 MainActivity finish 掉再跳 WelcomeActivity，
     * 用户就看到「引导页 → 启动页 → 主页」闪两次。
     * 现在首启直接进主页，启动画面只走一次。
     * 协议全文与设置入口都保留（关于 → 用户隐私与协议）；privacyPolicyOk 放后台补记，
     * 避免在主线程 runBlocking 写 DataStore 拖慢启动、甚至拖出 ANR。
     */
    private fun checkStartupRoute(): Boolean {
        if (!LocalConfig.isFirstOpenApp) return false
        Thread {
            runCatching { LocalConfig.privacyPolicyOk = true }
        }.apply {
            isDaemon = true
            start()
        }
        return false
    }
    private fun checkUpdateOnStart() { AppUpdateGitHub.check(lifecycleScope).onSuccess { showDialogFragment(UpdateDialog(it)) } }
    private suspend fun upVersion() = suspendCoroutine<Unit?> { block ->
        if (LocalConfig.versionCode == appInfo.versionCode) { block.resume(null); return@suspendCoroutine }
        LocalConfig.versionCode = appInfo.versionCode
        if (!BuildConfig.DEBUG) {
            lifecycleScope.launch {
                try {
                    val info = AppUpdateGitHub.getReleaseByTag(BuildConfig.VERSION_NAME)
                    if (info != null) { val dialog = UpdateDialog(info, UpdateDialog.Mode.VIEW_LOG); dialog.setOnDismissListener { block.resume(null) }; showDialogFragment(dialog) } else block.resume(null)
                } catch (e: Exception) { block.resume(null) }
            }
        } else block.resume(null)
    }
    private fun backupSync() {
        if (!backupSettingsGateway.currentSettings.autoCheckNewBackup) return
        lifecycleScope.launch {
            val file = try { withContext(IO) { viewModel.getLatestWebDavBackup() } } catch (e: Exception) { return@launch } ?: return@launch
            // 先看云端"时间 + 数据"，再决定提示恢复还是允许本机上传
            val meta = runCatching { withContext(IO) { AppWebDav.downloadBackupMeta() } }.getOrNull()
            val cloudContent = meta?.let {
                runCatching { JSONObject(it).optString("content") }.getOrNull()
            }
            val localContent = runCatching { Backup.contentFingerprint() }.getOrNull()
            if (!cloudContent.isNullOrEmpty() && cloudContent == localContent) {
                // 数据一致：只更新时间戳，不打断用户，也不限制上传
                LocalConfig.lastBackup = file.lastModify
                return@launch
            }
            if (file.lastModify - LocalConfig.lastBackup > DateUtils.MINUTE_IN_MILLIS) {
                // 云端比本机新且数据不同：先暂停自动上传，避免旧数据立刻覆盖云端
                Backup.suppressAutoBack(30 * 60 * 1000L)
                LocalConfig.lastBackup = file.lastModify
                alert(R.string.restore, R.string.webdav_after_local_restore_confirm) { cancelButton(); okButton { viewModel.restoreWebDav(file.name) } }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (otherSettingsGateway.currentSettings.autoRefresh) outState.putBoolean("isAutoRefreshedBook", true)
        val readRoute = navRouteTracker.backStack.value.lastOrNull() as? MainRouteReadBook ?: activeReadBookRoute
        if (readRoute != null) {
            outState.putBoolean(KEY_RESTORE_READ_ROUTE, true)
            outState.putString(KEY_RESTORE_READ_BOOK_URL, readRoute.bookUrl)
            outState.putBoolean(KEY_RESTORE_READ_ALOUD, readRoute.readAloud)
            outState.putBoolean(KEY_RESTORE_READ_IN_BOOKSHELF, readRoute.inBookshelf)
            outState.putBoolean(KEY_RESTORE_READ_CHAPTER_CHANGED, readRoute.chapterChanged)
        }
    }
    private fun Bundle.restoreReadBookRoute(): MainRouteReadBook? {
        if (!getBoolean(KEY_RESTORE_READ_ROUTE, false)) return null
        return MainRouteReadBook(getString(KEY_RESTORE_READ_BOOK_URL), getBoolean(KEY_RESTORE_READ_ALOUD, false), getBoolean(KEY_RESTORE_READ_IN_BOOKSHELF, true), getBoolean(KEY_RESTORE_READ_CHAPTER_CHANGED, false))
    }
    private fun Intent.hasExplicitStartRoute(): Boolean = hasExtra(MainIntent.EXTRA_START_ROUTE)
    
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_MENU && event.action == KeyEvent.ACTION_DOWN) { activeReadBookInputHandler?.toggleMenu(); if (activeReadBookInputHandler != null) return true }
        return super.dispatchKeyEvent(event)
    }
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val controller = activeReadBookInputHandler ?: return super.onGenericMotionEvent(event)
        if (0 != (event.source and InputDevice.SOURCE_CLASS_POINTER) && event.action == MotionEvent.ACTION_SCROLL) { controller.mouseWheelPage(if (event.getAxisValue(MotionEvent.AXIS_VSCROLL) < 0.0f) PageDirection.NEXT else PageDirection.PREV); return true }
        if (0 != (event.source and InputDevice.SOURCE_CLASS_JOYSTICK) && event.action == MotionEvent.ACTION_MOVE) { val yAxis = event.getAxisValue(MotionEvent.AXIS_Y); if (kotlin.math.abs(yAxis) > 0.5f) { controller.handleKeyPage(if (yAxis > 0) PageDirection.NEXT else PageDirection.PREV); return true } }
        return super.onGenericMotionEvent(event)
    }
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = if (activeMangaKeyHandler?.invoke(keyCode) == true || activeReadBookInputHandler?.onKeyDown(keyCode, event) == true) true else super.onKeyDown(keyCode, event)
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = if (activeReadBookInputHandler?.onKeyUp(keyCode, event) == true) true else super.onKeyUp(keyCode, event)

    override fun setupSystemBar() {
        val host = activeReadBookInputHandler as? ReadBookRouteHost
        if (host != null) host.upSystemUiVisibility() else super.setupSystemBar()
    }
    override fun onDestroy() {
        window?.decorView?.let { ViewCompat.setWindowInsetsAnimationCallback(it, null); ViewCompat.setOnApplyWindowInsetsListener(it, null) }
        super.onDestroy()
        Coroutine.async { BookHelp.clearInvalidCache() }
        if (!BuildConfig.DEBUG) Backup.backupNow(this)
    }
    override fun upLoading(loading: Boolean) { activeAudioPlayViewModel?.onLoadingChanged(loading) }
    override fun upLyric(lyric: String?) { activeAudioPlayViewModel?.onLyricChanged() }
    override fun upLyricP(position: Int) {}
}

@Composable
fun SplashOverlay() {
    val scale = remember { Animatable(1f) }
    val dotAlpha1 = remember { Animatable(0.2f) }
    val dotAlpha2 = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        launch {
            while (true) {
                scale.animateTo(1.06f, animationSpec = tween(durationMillis = 1500, easing = FastOutSlowInEasing))
                scale.animateTo(1f, animationSpec = tween(durationMillis = 1500, easing = FastOutSlowInEasing))
            }
        }
        launch {
            while (true) {
                dotAlpha1.animateTo(1f, animationSpec = tween(durationMillis = 600))
                dotAlpha1.animateTo(0.2f, animationSpec = tween(durationMillis = 600))
            }
        }
        launch {
            while (true) {
                dotAlpha2.animateTo(0.2f, animationSpec = tween(durationMillis = 600))
                dotAlpha2.animateTo(1f, animationSpec = tween(durationMillis = 600))
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF7F8FA))
            .pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            AsyncImage(
                model = R.mipmap.launcher4,
                contentDescription = null,
                modifier = Modifier
                    .size(88.dp)
                    .clip(RoundedCornerShape(22.dp)) // 核心修复：强制切出与系统一致的圆角
                    .graphicsLayer(scaleX = scale.value, scaleY = scale.value)
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 80.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(Color(0xFF333333).copy(alpha = dotAlpha1.value)))
            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(Color(0xFF333333).copy(alpha = dotAlpha2.value)))
            Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(Color(0xFF333333).copy(alpha = dotAlpha1.value)))
        }
    }
}

data class TextSheetData(
    val title: String,
    val content: String,
    val onDismiss: (() -> Unit)? = null,
)

class LauncherW : MainActivity()
class Launcher1 : MainActivity()
class Launcher2 : MainActivity()
class Launcher3 : MainActivity()
class Launcher4 : MainActivity()
class Launcher5 : MainActivity()
class Launcher6 : MainActivity()
class Launcher0 : MainActivity()