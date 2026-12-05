package eu.kanade.presentation.util

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import eu.kanade.tachiyomi.util.system.isPreviewBuildType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.plus
import logcat.LogPriority
import soup.compose.material.motion.animation.materialSharedAxisX
import soup.compose.material.motion.animation.rememberSlideDistance
import tachiyomi.core.common.util.system.logcat
import java.io.Serializable
import java.util.UUID

/**
 * For invoking back press to the parent activity
 */
val LocalBackPress: ProvidableCompositionLocal<(() -> Unit)?> = staticCompositionLocalOf { null }

// ANK -->
// Navigation 3 replaces Voyager (Mihon c0d3aeaeb, Komi-kun #116). Screens stay classes and are their own
// Navigation 3 keys, so a screen keeps its arguments and Content() and call sites keep the Voyager-shaped
// navigator API. Screens must stay java.io.Serializable: the back stack is saved with them, as Voyager did.

/** A destination: its arguments, a [key] unique on the back stack, and its content. */
interface NavScreen :
    NavKey,
    Serializable {
    val key: String get() = this::class.qualifiedName ?: this::class.java.name

    @Composable
    fun Content()
}

enum class StackEvent { Push, Replace, Pop, Idle }

val LocalNavigator: ProvidableCompositionLocal<Navigator?> = staticCompositionLocalOf { null }

val <T : Any> ProvidableCompositionLocal<T?>.currentOrThrow: T
    @Composable
    get() = current ?: error("CompositionLocal not provided")

/**
 * A back stack of [NavScreen]s. The root can't be popped, so a display never gets an empty stack.
 * Shown by [DefaultNavigatorScreenTransition] through Navigation 3's NavDisplay, or by [ScreenTransition].
 */
@Stable
class Navigator internal constructor(
    initial: List<NavScreen>,
    val key: String,
    val parent: Navigator?,
) {
    private val stack = mutableStateListOf<NavScreen>().apply { addAll(initial) }

    /** View models of the screens shown by [saveableState]; NavDisplay keeps its own per entry. */
    internal var stores: NavigatorViewModelStores? = null
    internal var stateHolder: SaveableStateHolder? = null

    private fun storeKey(screen: NavScreen) = "navigator:$key/${screen.key}"

    val items: List<NavScreen> get() = stack
    val lastItem: NavScreen get() = stack.last()
    val lastItemOrNull: NavScreen? get() = stack.lastOrNull()
    val size: Int get() = stack.size
    val isEmpty: Boolean get() = stack.isEmpty()
    val canPop: Boolean get() = stack.size > 1

    var lastEvent: StackEvent by mutableStateOf(StackEvent.Idle)
        private set

    infix fun push(screen: NavScreen) {
        stack.add(screen)
        lastEvent = StackEvent.Push
    }

    infix fun push(screens: List<NavScreen>) {
        stack.addAll(screens)
        lastEvent = StackEvent.Push
    }

    infix fun replace(screen: NavScreen) {
        if (stack.isEmpty()) {
            push(screen)
            return
        }
        dispose(stack.removeAt(stack.lastIndex))
        stack.add(screen)
        lastEvent = StackEvent.Replace
    }

    infix fun replaceAll(screen: NavScreen) = replaceAll(listOf(screen))

    infix fun replaceAll(screens: List<NavScreen>) {
        val old = stack.toList()
        stack.clear()
        stack.addAll(screens)
        old.forEach(::dispose)
        lastEvent = StackEvent.Replace
    }

    fun pop(): Boolean {
        if (!canPop) return false
        dispose(stack.removeAt(stack.lastIndex))
        lastEvent = StackEvent.Pop
        return true
    }

    /** Pops until [predicate] matches the top screen. Returns whether one matched. */
    fun popUntil(predicate: (NavScreen) -> Boolean): Boolean {
        while (!predicate(lastItem)) {
            if (!pop()) return false
        }
        return true
    }

    fun popUntilRoot() {
        while (pop()) Unit
    }

    fun popAll() = popUntilRoot()

    /** Voyager's semantics: a pop or replace reads as Idle once the new stack is shown; a push stays. */
    internal fun clearEvent() {
        if (lastEvent == StackEvent.Pop || lastEvent == StackEvent.Replace) lastEvent = StackEvent.Idle
    }

    private fun dispose(screen: NavScreen) {
        if (stack.any { it.key == screen.key }) return
        stores?.clear(storeKey(screen))
        stateHolder?.removeState("screen-transition:${screen.key}")
    }

    /** Clears the view models of the screens still on the stack; popped ones were cleared as they left. */
    internal fun disposeAll() {
        stack.forEach { stores?.clear(storeKey(it)) }
    }

    /** Gives [screen] its saved state and view models while it's on the stack. */
    @Composable
    fun saveableState(key: String, screen: NavScreen, content: @Composable () -> Unit) {
        val holder = checkNotNull(stateHolder) { "saveableState outside its Navigator" }
        val stores = checkNotNull(stores) { "saveableState outside its Navigator" }
        val owner = remember(stores, screen.key) {
            val store = stores.get(storeKey(screen))
            object : ViewModelStoreOwner {
                override val viewModelStore = store
            }
        }
        CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
            holder.SaveableStateProvider("$key:${screen.key}", content)
        }
    }

    companion object {
        internal fun saver(key: String, parent: Navigator?) = Saver<Navigator, ArrayList<NavScreen>>(
            save = { ArrayList(it.items) },
            restore = { Navigator(it, key, parent) },
        )
    }
}

/** Creates a navigator for [screens], saved across configuration changes and process death. */
@Composable
fun Navigator(
    screens: List<NavScreen>,
    key: String = "navigator",
    content: @Composable (Navigator) -> Unit = { DefaultNavigatorScreenTransition(it) },
) {
    val parent = LocalNavigator.current
    val navigator = rememberSaveable(key, saver = Navigator.saver(key, parent)) {
        Navigator(screens, key, parent)
    }
    // One holder for the whole stack, so a screen's saved state survives a push and pop above it
    navigator.stateHolder = rememberSaveableStateHolder()
    navigator.stores = navigatorViewModelStores()
    val activity = LocalActivity.current
    DisposableEffect(navigator) {
        // Like Voyager: a configuration change keeps the view models, which the retained stores outlive
        onDispose { if (activity?.isChangingConfigurations != true) navigator.disposeAll() }
    }
    val shown = navigator.items.toList()
    LaunchedEffect(shown) { navigator.clearEvent() }
    CompositionLocalProvider(LocalNavigator provides navigator) {
        content(navigator)
    }
}

@Composable
fun Navigator(
    screen: NavScreen,
    key: String = "navigator",
    content: @Composable (Navigator) -> Unit = { DefaultNavigatorScreenTransition(it) },
) = Navigator(listOf(screen), key, content)

// Tabs

data class TabOptions(
    val index: UShort,
    val title: String,
    val icon: Painter? = null,
)

interface Tab : NavScreen {
    val options: TabOptions
        @Composable get

    suspend fun onReselect(navigator: Navigator) {}

    // SY -->
    @Composable
    fun isEnabled(): Boolean = true
    // SY <--
}

/**
 * Holds the selected tab. Each tab keeps its saved state and view models for as long as the screen holding
 * the tabs is on the back stack, also while another screen covers it.
 */
@Stable
class TabNavigator internal constructor(initial: Tab, private val key: String) {
    var current: Tab by mutableStateOf(initial)

    internal var stores: NavigatorViewModelStores? = null
    internal var stateHolder: SaveableStateHolder? = null

    private val prefix get() = "tabs:$key/"

    @Composable
    fun saveableState(key: String, tab: Tab, content: @Composable () -> Unit) {
        val holder = checkNotNull(stateHolder) { "saveableState outside its TabNavigator" }
        val stores = checkNotNull(stores) { "saveableState outside its TabNavigator" }
        val owner = remember(stores, tab.key) {
            val store = stores.get(prefix + tab.key)
            object : ViewModelStoreOwner {
                override val viewModelStore = store
            }
        }
        CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
            holder.SaveableStateProvider("$key:${tab.key}", content)
        }
    }
}

/**
 * The view model stores of the screens and tabs that navigators show outside NavDisplay. They live in the
 * enclosing view model store, so they outlive a configuration change and are cleared with it at the latest.
 */
internal class NavigatorViewModelStores : ViewModel() {
    private val stores = mutableMapOf<String, ViewModelStore>()

    fun get(key: String): ViewModelStore = stores.getOrPut(key) { ViewModelStore() }

    fun clear(key: String) {
        stores.remove(key)?.clear()
    }

    override fun onCleared() {
        stores.values.forEach(ViewModelStore::clear)
        stores.clear()
    }
}

@Composable
internal fun navigatorViewModelStores(): NavigatorViewModelStores = viewModel(
    key = "anikku-navigator-stores",
    factory = viewModelFactory { initializer { NavigatorViewModelStores() } },
)

val LocalTabNavigator: ProvidableCompositionLocal<TabNavigator> =
    staticCompositionLocalOf { error("LocalTabNavigator not initialized") }

@Composable
fun TabNavigator(
    tab: Tab,
    key: String,
    content: @Composable (TabNavigator) -> Unit,
) {
    val tabNavigator = rememberSaveable(
        key,
        saver = Saver<TabNavigator, Tab>(save = { it.current }, restore = { TabNavigator(it, key) }),
    ) { TabNavigator(tab, key) }
    // Scoped to the enclosing back stack entry: cleared when it is popped, not when another screen covers it
    tabNavigator.stores = navigatorViewModelStores()
    tabNavigator.stateHolder = rememberSaveableStateHolder()
    CompositionLocalProvider(LocalTabNavigator provides tabNavigator) {
        content(tabNavigator)
    }
}
// ANK <--

abstract class Screen : NavScreen {
    // known bug: https://github.com/mihonapp/mihon/issues/712
    // ANK -->
    // A unique key per instance, so the same kind of screen can be on the stack twice. A singleton screen
    // keeps its class name: a random key would change with each process, losing its saved state.
    override val key: String = if (isSingleton(javaClass)) {
        javaClass.name
    } else {
        "${UUID.randomUUID()}#${this::class.simpleName}"
    }
    // ANK <--
}

// ANK -->
private fun isSingleton(clazz: Class<*>): Boolean = clazz.declaredFields.any {
    it.name == "INSTANCE" && java.lang.reflect.Modifier.isStatic(it.modifiers) && it.type == clazz
}
// ANK <--

// ANK -->
/**
 * A variant of [viewModelScope] using the IO dispatcher. It is cancelled with the ViewModel.
 */
val ViewModel.ioCoroutineScope: CoroutineScope
    get() = viewModelScope + Dispatchers.IO
// ANK <--

interface AssistContentScreen {
    fun onProvideAssistUrl(): String?
}

/** Screen that owns a concrete, actionable initial focus destination on TV. */
interface TvInitialFocusScreen

// ANK -->
/**
 * Shows [navigator]'s stack through Navigation 3: each screen is a NavEntry with its own saved state and
 * view models, back and predictive back pop the stack, and pushes slide in on the shared X axis.
 */
@Composable
fun DefaultNavigatorScreenTransition(
    navigator: Navigator,
    modifier: Modifier = Modifier,
) {
    val slideDistance = rememberSlideDistance()
    val routes = navigator.items.toList()
    // A screen object pushed twice gets a distinct content key, as NavDisplay needs them unique
    val navEntries = remember(routes) {
        val counts = mutableMapOf<String, Int>()
        routes.map { screen ->
            val count = (counts[screen.key] ?: 0) + 1
            counts[screen.key] = count
            val contentKey = if (count == 1) screen.key else "${screen.key}#$count"
            NavEntry<NavKey>(screen, contentKey = contentKey) {
                if (isPreviewBuildType) {
                    screen.logcat(LogPriority.ERROR) { "ScreenTransition: ${screen.key}" }
                }
                screen.Content()
            }
        }
    }
    val entries = rememberDecoratedNavEntries(
        entries = navEntries,
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
    )
    NavDisplay(
        entries = entries,
        modifier = modifier,
        onBack = { navigator.pop() },
        transitionSpec = { materialSharedAxisX(forward = true, slideDistance = slideDistance) },
        popTransitionSpec = { materialSharedAxisX(forward = false, slideDistance = slideDistance) },
        predictivePopTransitionSpec = { materialSharedAxisX(forward = false, slideDistance = slideDistance) },
    )
}
// ANK <--

/** Shows the top screen without Navigation 3's back handling, for stacks inside sheets and dialogs. */
@Composable
fun ScreenTransition(
    navigator: Navigator,
    transition: AnimatedContentTransitionScope<NavScreen>.() -> ContentTransform,
    modifier: Modifier = Modifier,
    content: @Composable (NavScreen) -> Unit = { it.Content() },
) {
    AnimatedContent(
        targetState = navigator.lastItem,
        transitionSpec = transition,
        modifier = modifier,
        label = "screen-transition",
        contentKey = { it.key },
    ) { screen ->
        if (isPreviewBuildType) {
            logcat(LogPriority.ERROR) { "ScreenTransition: ${screen.key}" }
        }
        navigator.saveableState("screen-transition", screen) {
            content(screen)
        }
    }
}
