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
import androidx.navigation.compose.*
import app.pairlist.shared.State
import app.pairlist.shared.Task
import app.pairlist.ui.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

fun nightMode(appearance: String) = when (appearance) {
	"light" -> AppCompatDelegate.MODE_NIGHT_NO
	"dark" -> AppCompatDelegate.MODE_NIGHT_YES
	else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
}

class MainActivity : AppCompatActivity() {
	// Same ViewModelStore as viewModel() in PairApp, so both see one PairModel.
	private val model: PairModel by viewModels()

	override fun onCreate(savedInstanceState: Bundle?) {
		// The stored appearance is read before the first frame, so window, bars and content agree from the start.
		val stored = runBlocking { preferences.data.first().settings().appearance }
		AppCompatDelegate.setDefaultNightMode(nightMode(stored))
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
}

@Composable
private fun PairApp(storedAppearance: String, model: PairModel = viewModel()) {
	val prefs by Repo.settings.collectAsStateWithLifecycle()
	val appearance = if (model.ready) prefs.appearance else storedAppearance
	val status by Repo.status.collectAsStateWithLifecycle()
	val snapshot by Repo.state.collectAsStateWithLifecycle()
	val owner = LocalLifecycleOwner.current
	if (model.ready) {
		LaunchedEffect(Unit) {
			if (prefs.language.isNotBlank() && AppCompatDelegate.getApplicationLocales().isEmpty)
				AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(prefs.language))
		}
		val context = LocalContext.current
		LaunchedEffect(prefs.appearance) { AppCompatDelegate.setDefaultNightMode(nightMode(prefs.appearance)) }
		LaunchedEffect(owner, prefs.live, status.signedIn) {
			if (prefs.live && status.signedIn) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
				if (context.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled())
					runCatching { setLiveService(context, true) }
			}
		}
		LaunchedEffect(owner, prefs.server, status.signedIn) {
			if (status.signedIn) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { model.watch() }
		}
	}
	PairTheme(appearance) {
		Surface(Modifier.fillMaxSize()) {
			Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.Center) {
				val data = snapshot
				when {
					model.startupError -> Button({ model.start() }) { Text(stringResource(R.string.sync)) }
					!model.ready -> CircularProgressIndicator()
					prefs.server.isEmpty() -> ServerPicker()
					!status.signedIn -> Auth()
					data == null && status.offline -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
						Text(stringResource(R.string.error_server_unreachable))
						var picking by rememberSaveable { mutableStateOf(false) }
						TextButton({ picking = true }) { Text(stringResource(R.string.change_server)) }
						if (picking) ChangeServerDialog(prefs.server, status.pending) { picking = false }
					}
					data == null -> CircularProgressIndicator()
					else -> key(prefs.server, data.me.id) {
						LaunchedEffect(Unit) { model.account(prefs.server, data.me.id) }
						Routes(model, data)
					}
				}
			}
		}
	}
}

@Composable
private fun Routes(model: PairModel, state: State) {
	val nav = rememberNavController()
	val host = remember { SnackbarHostState() }
	val scope = rememberCoroutineScope()
	val message: (String) -> Unit = {
		host.currentSnackbarData?.dismiss()
		scope.launch { host.showSnackbar(it) }
	}
	val retrying = stringResource(R.string.could_not_sync_retrying)
	LaunchedEffect(model.syncFailed) { if (model.syncFailed) message(retrying) }
	val close: () -> Unit = { nav.popBackStack() }
	val open: (Task) -> Unit = {
		model.draft = it
		nav.navigate("task/${it.id}")
	}
	LaunchedEffect(model.launch) {
		val launch = model.launch ?: return@LaunchedEffect
		model.launch = null
		when (launch) {
			is Launch.OpenTask -> state.tasks.find { it.id == launch.id }?.let(open)
			is Launch.NewTask -> open(newTaskFor(widgetView(launch.key, state), model.today))
			is Launch.OpenView -> {
				nav.popBackStack("main", false)
				model.view = widgetView(launch.key, state)
			}
		}
	}
	Box(Modifier.fillMaxSize()) {
		NavHost(nav, startDestination = "main") {
			composable("main") {
				Main(model, state, open, { nav.navigate("project/$it") }, { nav.navigate("account") }, message)
			}
			composable("task/{id}") { entry ->
				val id = entry.arguments?.getString("id")?.toLongOrNull()
				val task = remember(id) { state.tasks.find { it.id == id } }
				if (task == null && id != 0L) LaunchedEffect(Unit) { close() }
				else Editor(model, state, task, remember(id) { model.draft }, close,
					{ open(if (it.id == 0L && it.parent != 0L) it.copy(due = model.newTask().due) else it) }, message)
			}
			dialog("project/{id}") { entry ->
				val id = entry.arguments?.getString("id")?.toLongOrNull()
				val project = remember(id) { state.projects.find { it.id == id } }
				if (project == null && id != 0L) LaunchedEffect(Unit) { close() }
				else ProjectDialog(project, close) { model.view = app.pairlist.shared.View.ProjectView(it) }
			}
			composable("account") { Account(state, close, { nav.navigate("todoist") }, message) }
			composable("todoist") { Todoist(state, close, message) }
		}
		SnackbarHost(host, Modifier.align(Alignment.BottomCenter))
	}
}
