package app.pairlist

import androidx.core.content.ContextCompat
import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.glance.*
import androidx.glance.action.clickable
import androidx.glance.appwidget.*
import androidx.glance.color.ColorProvider
import androidx.glance.layout.*
import app.pairlist.ui.theme

// 1×1 button that opens the editor for a new Inbox task.
class AddWidget : GlanceAppWidgetReceiver() {
	override val glanceAppWidget = AddGlance()
}

class AddGlance : GlanceAppWidget() {
	override suspend fun provideGlance(context: Context, id: GlanceId) {
		Repo.init(context)
		provideContent {
			val settings by Repo.settings.collectAsState()
			val theme = theme(settings.theme)
			// The whole cell takes the tap, but only a circle the size of an app icon shows.
			Box(GlanceModifier.fillMaxSize().clickable(openApp(context, Launch.NewTask("inbox"))), contentAlignment = Alignment.Center) {
				Box(GlanceModifier.size(48.dp).appWidgetBackground().background(ColorProvider(theme.light.accent, theme.dark.accent)).cornerRadius(24.dp),
					contentAlignment = Alignment.Center) {
					Image(
						ImageProvider(R.drawable.ic_plus), ContextCompat.getContextForLanguage(context).getString(R.string.add_task), GlanceModifier.size(24.dp),
						colorFilter = ColorFilter.tint(ColorProvider(theme.light.onAccent, theme.dark.onAccent)),
					)
				}
			}
		}
	}
}
