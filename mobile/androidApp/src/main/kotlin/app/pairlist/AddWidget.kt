package app.pairlist

import android.content.Context
import androidx.compose.ui.unit.dp
import androidx.glance.*
import androidx.glance.action.clickable
import androidx.glance.appwidget.*
import androidx.glance.layout.*
import androidx.glance.unit.ColorProvider
import app.pairlist.ui.Tokens

// 1×1 button that opens the editor for a new Inbox task.
class AddWidget : GlanceAppWidgetReceiver() {
	override val glanceAppWidget = AddGlance()
}

class AddGlance : GlanceAppWidget() {
	override suspend fun provideGlance(context: Context, id: GlanceId) {
		provideContent {
			Box(
				GlanceModifier.fillMaxSize().appWidgetBackground().background(Tokens.accent).cornerRadius(Tokens.s16)
					.clickable(openApp(context, Launch.NewTask("inbox"))),
				contentAlignment = Alignment.Center,
			) {
				Image(
					ImageProvider(R.drawable.ic_plus), context.getString(R.string.add_task), GlanceModifier.size(28.dp),
					colorFilter = ColorFilter.tint(ColorProvider(Tokens.onAccent)),
				)
			}
		}
	}
}
