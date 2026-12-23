package app.pairlist

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.window.DialogProperties
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import app.pairlist.shared.State
import app.pairlist.shared.Task
import app.pairlist.ui.*
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.net.toUri
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

fun nightMode(appearance: String) = when (appearance) {
	"light" -> AppCompatDelegate.MODE_NIGHT_NO
	"dark" -> AppCompatDelegate.MODE_NIGHT_YES
	else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
}

class PairActivity : AppCompatActivity() {
	// Same ViewModelStore as viewModel() in PairApp, so both see one PairModel.
	private val model: PairModel by viewModels()

	override fun onCreate(savedInstanceState: Bundle?) {
		// The stored appearance and theme are read before the first frame, so window, bars and content agree from the start.
		val stored = runBlocking { preferences.data.first().settings() }
		AppCompatDelegate.setDefaultNightMode(nightMode(stored.appearance))
		super.onCreate(savedInstanceState)
		enableEdgeToEdge()
		// A recreated activity must not replay the widget tap that first started it.
		if (savedInstanceState == null) model.launch = parseLaunch(intent?.dataString)
		setContent { PairApp(stored) }
	}

	override fun onNewIntent(intent: android.content.Intent) {
		super.onNewIntent(intent)
		parseLaunch(intent.dataString)?.let { model.launch = it }
	}

	override fun onStart() {
		super.onStart()
		appVisible = true
	}

	// The launcher shows the icon of the chosen theme. It changes only once the app is out of sight; see setAppIcon.
	override fun onStop() {
		super.onStop()
		if (isChangingConfigurations) return
		appVisible = false
		val context = applicationContext
		background.launch { setAppIcon(context) }
	}
}

internal fun speakShortcut(context: android.content.Context, voice: Boolean, name: String) = runCatching {
	if (!voice) return@runCatching ShortcutManagerCompat.removeDynamicShortcuts(context, listOf("speak"))
	ShortcutManagerCompat.pushDynamicShortcut(context, ShortcutInfoCompat.Builder(context, "speak")
		.setShortLabel(name).setLongLabel(name).setIcon(IconCompat.createWithResource(context, R.drawable.ic_shortcut_mic))
		.setIntent(android.content.Intent(android.content.Intent.ACTION_VIEW, launchUri(Launch.Speak).toUri(), context, PairActivity::class.java))
		.build())
}

@Composable
private fun PairApp(stored: Settings, model: PairModel = viewModel()) {
	val prefs by Repo.settings.collectAsStateWithLifecycle()
	val look = if (model.ready) prefs else stored
	val status by Repo.status.collectAsStateWithLifecycle()
	val snapshot by Repo.state.collectAsStateWithLifecycle()
	val owner = LocalLifecycleOwner.current
	val scope = rememberCoroutineScope()
	if (model.ready) {
		LaunchedEffect(Unit) {
			if (prefs.language.isNotBlank() && AppCompatDelegate.getApplicationLocales().isEmpty)
				AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(prefs.language))
		}
		val context = LocalContext.current
		LaunchedEffect(prefs.appearance) { AppCompatDelegate.setDefaultNightMode(nightMode(prefs.appearance)) }
		LaunchedEffect(owner, prefs.local, prefs.live, status.signedIn) {
			if (prefs.local) setLiveService(context, false)
			else if (prefs.live && status.signedIn) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
				if (context.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled())
					runCatching { setLiveService(context, true) }
			}
		}
		LaunchedEffect(owner, prefs.updates) { owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { Updates.check(context) } }
		LaunchedEffect(owner, prefs.server, status.signedIn) {
			if (status.signedIn) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.watch() }
		}
	}
	val data = snapshot
	val startupError = model.startupError
	val inApp = model.ready && startupError == null && prefs.server.isNotEmpty() && status.signedIn && data != null
	// Choosing a mode, signing in and the introduction stand on the yellow stage, and move from one to the next like cards.
	// A fresh install sees the features first, then chooses this phone or a server.
	val step = when {
		startupError != null && prefs.local -> Step.Error
		startupError != null || !model.ready -> null
		prefs.server.isEmpty() && !prefs.introDone -> Step.Intro
		prefs.server.isEmpty() -> Step.Mode
		!status.signedIn && !prefs.introDone -> Step.Intro
		!status.signedIn -> Step.Auth
		!prefs.introDone -> Step.Intro
		else -> null
	}
	if (inApp) LaunchedEffect(prefs.server, data.me.id) { model.account(prefs.server, data.me.id) }
	PairTheme(look.appearance, look.theme) {
		if (step != null) Stage {
			Surface(Modifier.fillMaxSize()) {
				Toss(step, Modifier.safeDrawingPadding(), back = { from, to -> to.ordinal < from.ordinal }) { shown ->
					when (shown) {
						Step.Error -> ServerPicker(initialError = errorText(LocalContext.current, startupError.orEmpty()), onReady = { model.start() })
						Step.Mode -> ServerPicker()
						Step.Intro -> Intro(if (prefs.server.isEmpty()) null else prefs.local && status.signedIn) { scope.launch { Repo.setIntroDone(true) } }
						Step.Auth -> Auth()
					}
				}
			}
		} else Surface(Modifier.fillMaxSize()) {
			// The signed-in screens place themselves, so the bottom bar can reach the screen's edge.
			Box(if (inApp) Modifier else Modifier.safeDrawingPadding(), contentAlignment = Alignment.Center) {
				when {
					startupError != null -> PairButton({ model.start() }) { Text(stringResource(R.string.sync)) }
					!model.ready -> CircularProgressIndicator()
					data == null && status.offline -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
						Text(stringResource(R.string.error_server_unreachable))
						var picking by rememberSaveable { mutableStateOf(false) }
						TextButton({ picking = true }) { Text(stringResource(R.string.change_server)) }
						if (picking) ChangeServerDialog(prefs.server, status.pending) { picking = false }
					}
					data == null -> CircularProgressIndicator()
					else -> key(prefs.server, data.me.id) { Routes(model, data) }
				}
			}
		}
	}
}

// The screens on the yellow stage, in the order a first start passes them.
private enum class Step { Error, Intro, Mode, Auth }

@Composable
private fun Routes(model: PairModel, state: State) {
	val nav = rememberNavController()
	val host = remember { SnackbarHostState() }
	val scope = rememberCoroutineScope()
	val message: (String) -> Unit = {
		host.currentSnackbarData?.dismiss()
		scope.launch { host.showSnackbar(it) }
	}
	// A dialog destination keeps the lambda it was opened with, so it reads the state through this instead.
	val live by rememberUpdatedState(state)
	val retrying = stringResource(R.string.could_not_sync_retrying)
	LaunchedEffect(model.syncFailed) { if (model.syncFailed) message(retrying) }
	val close: () -> Unit = { nav.popBackStack() }
	// Existing tasks open as a sheet over the current screen, new ones (also subtasks and widget launches) as the quick-add sheet.
	var sheet by rememberSaveable { mutableStateOf<Long?>(null) }
	val open: (Task) -> Unit = {
		if (it.id == 0L) {
			model.draft = it
			model.images.clear()
			nav.navigate("add")
		} else sheet = it.id
	}
	// An open sheet covers this screen and shows the message itself.
	if (sheet == null) {
		AddedMessage(model, state, host, open)
		CompletedMessage(model, host, message)
		DoneMessage(model, host, message)
	}
	val addSubtask: (Task) -> Unit = { open(it.copy(due = model.newTask().due)) }
	// Long-pressing the app icon offers "Speak tasks" while the server has a speech service.
	val context = LocalContext.current
	val name = stringResource(R.string.speak_tasks)
	LaunchedEffect(state.voice, name) { speakShortcut(context, state.voice, name) }
	LaunchedEffect(model.launch) {
		val launch = model.launch ?: return@LaunchedEffect
		model.launch = null
		when (launch) {
			is Launch.OpenTask -> state.tasks.find { it.id == launch.id }?.let(open)
			is Launch.NewTask -> open(newTaskFor(widgetView(launch.key, state), model.today))
			// A recording or review that is already running stays where it is.
			Launch.Speak -> if (model.voice.isEmpty()) {
				model.voiceNext = state.voice
				open(newTaskFor(widgetView("inbox", state), model.today))
			}
			is Launch.OpenView -> {
				nav.popBackStack("main", false)
				model.view = widgetView(launch.key, state)
			}
		}
	}
	Box(Modifier.fillMaxSize()) {
		NavHost(nav, startDestination = "main") {
			composable("main") {
				Main(model, state, open, { nav.navigate("project/$it") }, { nav.navigate("account") }, host, message)
			}
			composable("task/{id}") { entry ->
				val id = entry.arguments?.getString("id")?.toLongOrNull()
				val task = remember(id) { state.tasks.find { it.id == id } }
				if (task == null) LaunchedEffect(Unit) { close() }
				else Editor(model, state, task, task, close, addSubtask, message)
			}
			// A sheet over the screen it was opened from. It reports to its own snackbar, which sits above it.
			dialog("add", dialogProperties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false,
				decorFitsSystemWindows = false)) {
				Editor(model, live, null, remember { model.draft }, close, addSubtask, message)
			}
			dialog("project/{id}?share={share}", listOf(navArgument("share") { nullable = true; defaultValue = null }), dialogProperties = wholeScreen) { entry ->
				val id = entry.arguments?.getString("id")?.toLongOrNull()
				val project = remember(id) { state.projects.find { it.id == id } }
				if (project == null && id != 0L) LaunchedEffect(Unit) { close() }
				else ProjectDialog(project, close, entry.arguments?.getString("share") != null) { model.view = app.pairlist.shared.View.ProjectView(it) }
			}
			composable("account") { Box(Modifier.safeDrawingPadding()) { Account(state, close, { nav.navigate("todoist") }, message) } }
			composable("todoist") { Box(Modifier.safeDrawingPadding()) { Todoist(state, close, message) } }
		}
		// Main shows the messages itself, above its bottom bar.
		sheet?.let { id ->
			key(id) {
				TaskSheet(model, state, id, open, { if (sheet == id) sheet = null }, { nav.navigate("task/${it.id}") }, addSubtask, {
					nav.popBackStack("main", false)
					model.view = it
				}, message)
			}
		}
		if (nav.currentBackStackEntryAsState().value?.destination?.route !in listOf("main", "add"))
			SnackbarHost(host, Modifier.align(Alignment.BottomCenter).safeDrawingPadding())
	}
}
