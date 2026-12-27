package com.macedonga.visor

import android.content.Context
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.macedonga.visor.prism.*
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.macedonga.visor.connection.GlassesService
import com.macedonga.visor.core.connection.GlassesTarget
import com.macedonga.visor.core.design.Visor
import com.macedonga.visor.device.DiagnosticsPage
import com.macedonga.visor.display.CaptionsRoute
import com.macedonga.visor.display.DisplayTool
import com.macedonga.visor.display.GesturesRoute
import com.macedonga.visor.display.PrompterRoute
import com.macedonga.visor.features.ConversationFocusRoute
import com.macedonga.visor.features.HearingCorrectionRoute
import com.macedonga.visor.features.HearingTestRoute
import com.macedonga.visor.home.HomeReturn
import com.macedonga.visor.home.HomeRoute
import com.macedonga.visor.language.LanguageRoute
import com.macedonga.visor.log.EventLogScreen
import com.macedonga.visor.log.RequestLogScreen
import com.macedonga.visor.login.NativeLoginPage
import com.macedonga.visor.media.LiveRoute
import com.macedonga.visor.media.LiveSettingsRoute
import com.macedonga.visor.media.MirrorScreen
import com.macedonga.visor.metaai.LiveSessionScreen
import com.macedonga.visor.metaai.MemoriesScreen
import com.macedonga.visor.settings.AboutScreen
import com.macedonga.visor.settings.AccountsScreen
import com.macedonga.visor.settings.AdvancedScreen
import com.macedonga.visor.link.ComputersScreen
import com.macedonga.visor.settings.AppsScreen
import com.macedonga.visor.settings.AssistantSettingsScreen
import com.macedonga.visor.settings.BackupScreen
import com.macedonga.visor.settings.FlagsScreen
import com.macedonga.visor.settings.GlassesRoute
import com.macedonga.visor.settings.IntegrationScreen
import com.macedonga.visor.settings.IntegrationsScreen
import com.macedonga.visor.settings.LocalBack
import com.macedonga.visor.settings.NotifyAppsScreen
import com.macedonga.visor.settings.SettingsGroupScreen
import com.macedonga.visor.settings.SettingsScreen
import com.macedonga.visor.settings.TopicScreen
import com.macedonga.visor.settings.WifiNetworksScreen
import com.macedonga.visor.setup.OnboardingRoute
import com.macedonga.visor.stage.LocalStage
import com.macedonga.visor.stage.SETTLE_EASE
import com.macedonga.visor.stage.SharedStage
import com.macedonga.visor.stage.rememberStageHolder
import com.macedonga.visor.settings.LocalSettingsDeck
import com.macedonga.visor.settings.rememberSettingsDeck
import com.macedonga.visor.ui.LocalBackTaker
import kotlinx.coroutines.flow.Flow

/** Keep Meta in charge until the wearer deliberately enters direct setup. */
@Composable
fun VisorNav(opens: Flow<String>, onDemo: () -> Unit, prism: PrismViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val backStack = rememberNavBackStack(PrismKey)
    val permissions = remember { PermissionRequests() }
    val stage = rememberStageHolder(false)
    val homeReturn = remember { HomeReturn() }
    fun hasStage(key: NavKey?) = key == HomeKey || key == SettingsKey || key == LiveKey ||
        key == HearingTestKey || key is OnboardingKey
    val open: (NavKey) -> Unit = { key ->
        val next = when {
            key == HandsFreeKey || key == VoiceKey -> VoiceHubKey
            key == BluetoothKey || key == ControllerKey -> DevicesKey
            key == LibraryKey -> MediaKey
            key == GeminiKey -> ProvidersKey
            key == WakeWordKey -> WakeKey
            key == LiveKey && !context.directGlasses() -> DevicesKey
            key is OnboardingKey && !canEnroll -> TransferKey
            key is OnboardingKey && !context.directGlasses() -> DevicesKey
            else -> key
        }
        if ((next == PhoneAccessKey || next == PrismKey || next == ProvidersKey || next == VoiceHubKey || next == DevicesKey) && next in backStack) {
            while (backStack.size > 1 && backStack.lastOrNull() != next) {
                if (backStack.removeLastOrNull() == AccountKey) prism.accountClosed()
            }
        } else if (backStack.lastOrNull() != next) backStack.add(next)
    }
    // A notification, a launcher shortcut or the tile opens its place over whatever is showing.
    LaunchedEffect(Unit) {
        opens.collect { place ->
            val key: NavKey = when (place) {
                "prism_talk" -> VoiceHubKey
                MainActivity.OPEN_HOME -> PrismKey
                MainActivity.OPEN_GLASSES -> DevicesKey
                MainActivity.OPEN_GALLERY -> MediaKey
                MainActivity.OPEN_META_AI -> MetaAiKey
                MainActivity.OPEN_ACCOUNTS -> AccountsKey
                MainActivity.OPEN_LIVE -> LiveKey
                MainActivity.OPEN_COMPUTERS -> ComputersKey
                else -> return@collect
            }
            if (backStack.lastOrNull() == key) return@collect
            if (key == LiveKey) homeReturn.toTop = true
            open(key)
        }
    }

    // Keeps the last screen: a second tap on back during the pop fade must not empty the stack.
    val back: () -> Unit = {
        if (backStack.size > 1) {
            val leaving = backStack.removeLastOrNull()
            if (leaving == AccountKey) prism.accountClosed()
            if (leaving is OnboardingKey && prism.pairs.stored.value.isNullOrEmpty()) {
                prism.mode.switch(Route.IDLE)
            }
        }
    }
    CompositionLocalProvider(
        LocalStage provides stage, LocalBack provides back,
        LocalPermissionRequests provides permissions,
        LocalBackTaker provides { enabled, onBack -> androidx.activity.compose.BackHandler(enabled, onBack) },
        LocalSettingsDeck provides rememberSettingsDeck(),
    ) {
        // The one stage under every screen: those that show the pair leave it a hole and say where it goes.
        Box(Modifier.fillMaxSize().background(Visor.colors.canvas)) {
            if (backStack.any(::hasStage)) SharedStage(stage, shown = hasStage(backStack.lastOrNull()))
            NavDisplay(
                backStack = backStack,
                onBack = back,
                // Screens dissolve into one another: the outgoing one leaves first, the incoming settles in from a hair smaller.
                transitionSpec = {
                    (fadeIn(tween(ENTER_MS, delayMillis = OVERLAP_MS, easing = SETTLE_EASE)) + scaleIn(tween(ENTER_MS, delayMillis = OVERLAP_MS, easing = SETTLE_EASE), initialScale = 0.96f))
                        .togetherWith(fadeOut(tween(LEAVE_MS)) + scaleOut(tween(LEAVE_MS), targetScale = 1.02f))
                },
                // Going back, the screen underneath is simply there: only the one being left dissolves, above it.
                popTransitionSpec = {
                    (EnterTransition.None togetherWith fadeOut(tween(LEAVE_MS * 2, easing = SETTLE_EASE)) + scaleOut(tween(LEAVE_MS * 2, easing = SETTLE_EASE), targetScale = 0.97f))
                        .apply { targetContentZIndex = -1f }
                },
                predictivePopTransitionSpec = {
                    (EnterTransition.None togetherWith fadeOut(tween(ENTER_MS)) + scaleOut(tween(ENTER_MS), targetScale = 0.9f))
                        .apply { targetContentZIndex = -1f }
                },
                entryProvider = entryProvider {
                    entry<PrismKey> { PrismRoute(prism, open) }
                    entry<DevicesKey> { DevicesPage(prism, open, back) }
                    entry<BluetoothKey> { DevicesPage(prism, open, back) }
                    entry<VoiceHubKey> { VoiceHub(prism, open, back) }
                    entry<NoticeKey> { NoticePage(prism, open, back) }
                    entry<GeminiKey> { ProvidersPage(prism, open, back) }
                    entry<VisionKey> { VisionPage(prism, open, back) }
                    entry<WakeKey> { WakePage(prism, open, back) }
                    entry<HandsFreeKey> { VoiceHub(prism, open, back) }
                    entry<TransferKey> { TransferPage(prism, back) { open(PhoneAccessKey) } }
                    entry<ProvidersKey> { ProvidersPage(prism, open, back) }
                    entry<AccountKey> { AccountPage(prism, open, back) }
                    entry<VoiceKey> { VoiceHub(prism, open, back) }
                    entry<MessagesKey> { MessagesPage(prism, open, back) }
                    entry<MoreKey> { MorePage(prism, open, back) }
                    entry<ControllerKey> { DevicesPage(prism, open, back) }
                    entry<OptionsKey> { OptionsPage(prism, open, back) }
                    entry<CreditsKey> { CreditsPage(open, back) }
                    entry<NoticesKey> { NoticesPage(back) }
                    entry<LibraryKey> { PrismGallery(back, { open(DevicesKey) }) }
                    entry<HomeKey> {
                        HomeRoute(
                            returning = homeReturn,
                            onSetUp = { open(OnboardingKey()) },
                            onChangeOwner = { open(OnboardingKey(login = true, address = it)) },
                            onMedia = { backStack.add(MediaKey) },
                            onLive = {
                                homeReturn.toTop = true
                                backStack.add(LiveKey)
                            },
                            onMetaAi = { backStack.add(MetaAiKey) },
                            onSettings = { backStack.add(SettingsKey) },
                            onDisplayTool = { tool ->
                                when (tool) {
                                    DisplayTool.TELEPROMPTER -> backStack.add(PrompterKey)
                                    DisplayTool.CAPTIONS -> backStack.add(CaptionsKey)
                                    DisplayTool.GESTURES -> backStack.add(GesturesKey)
                                    DisplayTool.MIRROR -> backStack.add(MirrorKey)
                                }
                            },
                        )
                    }
                    entry<DeviceKey> { DiagnosticsPage() }
                    entry<OnboardingKey> { key ->
                        OnboardingRoute(
                            welcome = key.welcome,
                            login = key.login,
                            address = key.address,
                            onLogin = { backStack.add(LoginKey) },
                            onRestore = { backStack.add(BackupKey(onboarding = true)) },
                            onEventLog = { backStack.add(EventLogKey) },
                            onDone = { target ->
                                prism.pairs.refresh()
                                finishSetUp(context, backStack, target)
                            },
                            onLeave = {
                                if (backStack.lastOrNull() == key) back()
                            },
                            onDemo = onDemo.takeIf { key.welcome },
                        )
                    }
                    entry<LoginKey> { NativeLoginPage(onDone = back) }
                    entry<EventLogKey> { EventLogScreen() }
                    entry<RequestLogKey> { RequestLogScreen() }
                    entry<MediaKey> { PrismGallery(back, { open(DevicesKey) }) }
                    entry<SettingsKey>(metadata = crossFade(SETTINGS_FADE_MS)) { SettingsScreen(open) }
                    entry<TopicKey> { TopicScreen(it.name, open) }
                    entry<AdvancedKey> { AdvancedScreen(open) }
                    entry<AppsKey> { AppsScreen() }
                    entry<SettingsGroupKey> { SettingsGroupScreen(it.group) }
                    entry<GlassesKey> { GlassesRoute(open) }
                    entry<BackupKey> { key ->
                        BackupScreen(
                            onboarding = key.onboarding,
                            onContinue = {
                                prism.pairs.refresh()
                                backStack.retainAll { it == PrismKey }
                                if (context.directGlasses()) backStack.add(HomeKey)
                            },
                        )
                    }
                    entry<AboutKey> { AboutScreen() }
                    entry<PhoneAccessKey> { PrismSetup(prism, open, back) { open(PrismKey) } }
                    entry<MusicSettingsKey> { MusicSettings(back) }
                    entry<SoundKey> { SoundPage(prism, open, back) }
                    entry<StyleKey> { StylePage(prism, open, back) }
                    entry<ButtonsKey> { ButtonsPage(back) }
                    entry<VoiceTermsKey> { NoticesPage(back, voiceOnly = true) }
                    entry<ComputersKey> { ComputersScreen() }
                    entry<NotifyAppsKey> { NotifyAppsScreen() }
                    entry<PrompterKey> { PrompterRoute() }
                    entry<GesturesKey> { GesturesRoute(open) }
                    entry<CaptionsKey> { CaptionsRoute() }
                    entry<WifiNetworksKey> { WifiNetworksScreen() }
                    entry<AccountsKey> { AccountsScreen() }
                    entry<MetaAiKey> {
                        PrismChats(
                            back = back,
                            onSettings = { open(VoiceHubKey) },
                            onMemories = { backStack.add(MemoriesKey) },
                            onSession = { backStack.add(LiveSessionKey(it)) },
                        )
                    }
                    entry<MemoriesKey> { MemoriesScreen() }
                    entry<LiveSessionKey> { key -> LiveSessionScreen(key.conversation, onMemories = { backStack.add(MemoriesKey) }) }
                    entry<LiveKey>(metadata = crossFade(LIVE_FADE_MS)) {
                        LiveRoute(
                            onClose = { streamed ->
                                if (streamed) homeReturn.fromLive = true
                                back()
                            },
                            onSettings = { backStack.add(LiveSettingsKey) },
                            onOpen = { backStack.add(MediaKey) },
                        )
                    }
                    entry<LiveSettingsKey> { LiveSettingsRoute() }
                    entry<MirrorKey> { MirrorScreen() }
                    entry<LanguageKey> { LanguageRoute() }
                    entry<FlagsKey> { FlagsScreen() }
                    entry<ConversationFocusKey> { ConversationFocusRoute() }
                    entry<HearingCorrectionKey> { HearingCorrectionRoute(open) }
                    entry<HearingTestKey> { HearingTestRoute() }
                    entry<WakeWordKey> { WakePage(prism, open, back) }
                    entry<AssistantSettingsKey> { AssistantSettingsScreen(open) }
                    entry<IntegrationsKey> { IntegrationsScreen(open) }
                    entry<IntegrationKey> { key ->
                        IntegrationScreen(key.id, onGone = { if (backStack.lastOrNull() == key) backStack.removeLastOrNull() })
                    }
                },
            )
            PermissionOverlay(permissions, prism, open)
        }
    }
}

private const val LIVE_FADE_MS = 260
private const val SETTINGS_FADE_MS = 220
private const val ENTER_MS = 205
private const val LEAVE_MS = 100
private const val OVERLAP_MS = 28

/** Screens the pair travels to on the one stage only cross-fade, both ways. */
private fun crossFade(ms: Int) =
    NavDisplay.transitionSpec { fadeIn(tween(ms)) togetherWith fadeOut(tween(ms)) } +
        NavDisplay.popTransitionSpec { (EnterTransition.None togetherWith fadeOut(tween(ms))).apply { targetContentZIndex = -1f } } +
        NavDisplay.predictivePopTransitionSpec { (EnterTransition.None togetherWith fadeOut(tween(ms))).apply { targetContentZIndex = -1f } }

/** Back home with nothing above it, connecting to the glasses just set up. */
private fun finishSetUp(context: Context, backStack: NavBackStack<NavKey>, target: GlassesTarget) {
    backStack.retainAll { it == PrismKey }
    backStack.add(HomeKey)
    GlassesService.start(context, target)
}
