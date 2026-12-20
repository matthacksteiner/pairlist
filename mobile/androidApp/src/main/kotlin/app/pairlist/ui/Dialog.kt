package app.pairlist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import app.pairlist.R
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.window.DialogProperties

// A dialog with the measure of the task list: 20 dp inside, a title one step above the text, the actions in one row
// that wraps when the labels are long. Takes the same slots as AlertDialog.
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PairDialog(onDismissRequest: () -> Unit, confirmButton: @Composable () -> Unit, modifier: Modifier = Modifier,
	dismissButton: (@Composable () -> Unit)? = null, title: (@Composable () -> Unit)? = null, text: (@Composable () -> Unit)? = null,
	properties: DialogProperties = DialogProperties()) {
	BasicAlertDialog(onDismissRequest, modifier, properties) {
		// Ink, not the muted color the theme derives for this surface: titles and questions are the content here.
		Surface(shape = RoundedCornerShape(Tokens.dialogRadius), color = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = Tokens.ink) {
			Column(Modifier.padding(Tokens.dialogPadding)) {
				title?.let {
					ProvideTextStyle(MaterialTheme.typography.titleLarge) { Box(Modifier.padding(bottom = Tokens.s12)) { it() } }
				}
				text?.let {
					ProvideTextStyle(MaterialTheme.typography.bodyLarge) { Box(Modifier.weight(1f, false)) { it() } }
				}
				FlowRow(Modifier.fillMaxWidth().padding(top = Tokens.s16), Arrangement.spacedBy(Tokens.s8, Alignment.End),
					Arrangement.spacedBy(Tokens.s4), itemVerticalAlignment = Alignment.CenterVertically) {
					dismissButton?.invoke()
					confirmButton()
				}
			}
		}
	}
}

// A text field without a frame: a tinted area, 44 dp high without a label. Takes the same arguments as OutlinedTextField.
@Composable
internal fun PairField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
	readOnly: Boolean = false, label: (@Composable () -> Unit)? = null, placeholder: (@Composable () -> Unit)? = null,
	trailingIcon: (@Composable () -> Unit)? = null, supportingText: (@Composable () -> Unit)? = null, isError: Boolean = false,
	visualTransformation: VisualTransformation = VisualTransformation.None, keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
	keyboardActions: KeyboardActions = KeyboardActions.Default, singleLine: Boolean = false,
	maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE, minLines: Int = 1, title: String? = null) {
	val interaction = remember { MutableInteractionSource() }
	@Composable fun field(at: Modifier) = BasicTextField(value, onValueChange, at.defaultMinSize(TextFieldDefaults.MinWidth, Tokens.fieldHeight),
		enabled, readOnly, fieldStyle(enabled), keyboardOptions, keyboardActions, singleLine, maxLines, minLines, visualTransformation,
		interactionSource = interaction, cursorBrush = SolidColor(Tokens.ink)) {
		FieldLook(value, it, enabled, singleLine, visualTransformation, interaction, isError, label, placeholder, trailingIcon, supportingText)
	}
	// [title] stands above the field, as in a form on its own screen; [label] sits inside it.
	if (title == null) field(modifier)
	else Column(modifier) {
		Text(title, Modifier.padding(bottom = Tokens.s6).clearAndSetSemantics {}, color = Tokens.muted, style = MaterialTheme.typography.labelLarge)
		field(Modifier.fillMaxWidth().semantics { contentDescription = title })
	}
}

// The same for a value with a selection, as the task name in the editor has.
@Composable
internal fun PairField(value: TextFieldValue, onValueChange: (TextFieldValue) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
	label: (@Composable () -> Unit)? = null, placeholder: (@Composable () -> Unit)? = null, singleLine: Boolean = false,
	visualTransformation: VisualTransformation = VisualTransformation.None, keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
	title: String? = null) {
	val interaction = remember { MutableInteractionSource() }
	@Composable fun field(at: Modifier) = BasicTextField(value, onValueChange, at.defaultMinSize(TextFieldDefaults.MinWidth, Tokens.fieldHeight), enabled,
		textStyle = fieldStyle(enabled), keyboardOptions = keyboardOptions, singleLine = singleLine, maxLines = if (singleLine) 1 else Int.MAX_VALUE,
		visualTransformation = visualTransformation, interactionSource = interaction, cursorBrush = SolidColor(Tokens.ink)) {
		FieldLook(value.text, it, enabled, singleLine, visualTransformation, interaction, false, label, placeholder, null, null)
	}
	if (title == null) field(modifier)
	else Column(modifier) {
		Text(title, Modifier.padding(bottom = Tokens.s6).clearAndSetSemantics {}, color = Tokens.muted, style = MaterialTheme.typography.labelLarge)
		field(Modifier.fillMaxWidth().semantics { contentDescription = title })
	}
}

@Composable
private fun fieldStyle(enabled: Boolean) = MaterialTheme.typography.bodyLarge.copy(color = if (enabled) Tokens.ink else Tokens.muted)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FieldLook(text: String, inner: @Composable () -> Unit, enabled: Boolean, singleLine: Boolean, visualTransformation: VisualTransformation,
	interaction: MutableInteractionSource, isError: Boolean, label: (@Composable () -> Unit)?, placeholder: (@Composable () -> Unit)?,
	trailingIcon: (@Composable () -> Unit)?, supportingText: (@Composable () -> Unit)?) {
	val focused by interaction.collectIsFocusedAsState()
	val shape = RoundedCornerShape(Tokens.fieldRadius)
	val tint = Tokens.ink.copy(alpha = if (focused) .09f else .06f)
	val edge = when {
		isError -> Tokens.danger
		focused -> Tokens.ink.copy(alpha = .5f)
		else -> tint.copy(alpha = 0f)
	}
	TextFieldDefaults.DecorationBox(text, inner, enabled, singleLine, visualTransformation, interaction, isError,
		label = label, placeholder = placeholder, trailingIcon = trailingIcon, supportingText = supportingText, shape = shape,
		contentPadding = if (label == null) TextFieldDefaults.contentPaddingWithoutLabel(Tokens.fieldPadding, Tokens.s10, Tokens.fieldPadding, Tokens.s10)
		else TextFieldDefaults.contentPaddingWithLabel(Tokens.fieldPadding, Tokens.fieldPadding, Tokens.s6, Tokens.s6),
		container = { Box(Modifier.fillMaxSize().background(tint, shape).border(Tokens.s1, edge, shape)) })
}

// One of several choices as a line: the radio button, a name and an optional second line.
@Composable
internal fun ChoiceRow(selected: Boolean, name: String, detail: String = "", enabled: Boolean = true, choose: () -> Unit) {
	Row(Modifier.fillMaxWidth().selectable(selected, enabled, Role.RadioButton, onClick = choose).heightIn(min = Tokens.s48),
		Arrangement.spacedBy(Tokens.s12), Alignment.CenterVertically) {
		RadioButton(selected, null, enabled = enabled)
		Column(Modifier.weight(1f).padding(vertical = Tokens.s6)) {
			Text(name, color = if (enabled) Tokens.ink else Tokens.muted)
			if (detail.isNotEmpty()) Text(detail, color = Tokens.muted, style = MaterialTheme.typography.bodySmall)
		}
	}
}

// A window over the whole screen, edge to edge: its bars follow the app's appearance, [dim] darkens what is behind.
@Composable
internal fun WindowLook(dim: Float) {
	val view = LocalView.current
	val dark = LocalDark.current
	val window = (view.parent as? DialogWindowProvider)?.window
	SideEffect {
		window?.let {
			it.setDimAmount(dim)
			WindowCompat.getInsetsController(it, view).apply {
				isAppearanceLightStatusBars = !dark
				isAppearanceLightNavigationBars = !dark
			}
		}
	}
}

internal val wholeScreen = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)

// Wide windows keep forms in a centered panel; phones give them the whole screen.
@Composable
private fun wide() = LocalConfiguration.current.screenWidthDp >= 600

// A form on its own screen: a bar with close, title and the main action; the content below scrolls.
// Inside a window that already covers the screen; FullScreenForm opens one.
@Composable
internal fun FormScreen(title: String, close: () -> Unit, action: String? = null, actionEnabled: Boolean = true, onAction: () -> Unit = {},
	closeEnabled: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
	val wide = wide()
	WindowLook(if (wide) .4f else 0f)
	Box(Modifier.fillMaxSize().then(if (wide) Modifier.clickable(interactionSource = null, indication = null) { if (closeEnabled) close() } else Modifier),
		contentAlignment = Alignment.Center) {
		Surface(if (wide) Modifier.widthIn(max = Tokens.formWidth).fillMaxHeight(.85f).clickable(interactionSource = null, indication = null) {}
			else Modifier.fillMaxSize(), shape = RoundedCornerShape(if (wide) Tokens.sheetRadius else Tokens.gapNone), color = Tokens.bg, contentColor = Tokens.ink) {
			Column(if (wide) Modifier else Modifier.systemBarsPadding().imePadding()) {
				// The bar holds only close and the main action; the title stands below it across the full width,
				// so a long word or large text never has to share a line with the button.
				Row(Modifier.fillMaxWidth().heightIn(min = Tokens.s56).padding(start = Tokens.s4, end = Tokens.s12), verticalAlignment = Alignment.CenterVertically) {
					IconButton(close, enabled = closeEnabled) {
						Icon(painterResource(R.drawable.ic_x), stringResource(R.string.close), Modifier.size(Tokens.s22))
					}
					Spacer(Modifier.weight(1f))
					if (action != null) PairButton(onAction, enabled = actionEnabled) { Text(action, maxLines = 1) }
				}
				Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = Tokens.s20, end = Tokens.s20, top = Tokens.s4, bottom = Tokens.s24),
					verticalArrangement = Arrangement.spacedBy(Tokens.s12)) {
					Text(title, Modifier.padding(bottom = Tokens.s4).semantics { heading() },
						style = MaterialTheme.typography.headlineSmall.copy(hyphens = Hyphens.Auto, lineBreak = LineBreak.Heading))
					content()
				}
			}
		}
	}
}

@Composable
internal fun FullScreenForm(title: String, close: () -> Unit, action: String? = null, actionEnabled: Boolean = true, onAction: () -> Unit = {},
	closeEnabled: Boolean = true, content: @Composable ColumnScope.() -> Unit) =
	Dialog({ if (closeEnabled) close() }, wholeScreen) { FormScreen(title, close, action, actionEnabled, onAction, closeEnabled, content) }

// A short input at the bottom, above the keyboard, like the sheet for a new task. The list stays visible behind it.
// Inside a window that already covers the screen; InputSheet opens one.
@Composable
internal fun SheetScreen(close: () -> Unit, closeEnabled: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
	WindowLook(.4f)
	Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.BottomCenter) {
		Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) { if (closeEnabled) close() })
		Surface(Modifier.widthIn(max = Tokens.formWidth).fillMaxWidth(), RoundedCornerShape(topStart = Tokens.sheetRadius, topEnd = Tokens.sheetRadius),
			if (LocalDark.current) Tokens.surface else Tokens.bg, Tokens.ink, shadowElevation = Tokens.s8) {
			Column(Modifier.navigationBarsPadding().padding(start = Tokens.s16, end = Tokens.s16, top = Tokens.s12, bottom = Tokens.s12),
				verticalArrangement = Arrangement.spacedBy(Tokens.s8), content = content)
		}
	}
}

@Composable
internal fun InputSheet(close: () -> Unit, closeEnabled: Boolean = true, content: @Composable ColumnScope.() -> Unit) =
	Dialog({ if (closeEnabled) close() }, wholeScreen) { SheetScreen(close, closeEnabled, content) }

// The round send button of the sheets: dark with a bright arrow, faded while it cannot send. A tap clicks lightly.
@Composable
internal fun SendButton(label: String, enabled: Boolean, send: () -> Unit) {
	val haptics = LocalHapticFeedback.current
	Box(Modifier.size(Tokens.s44).clip(CircleShape).background(Tokens.brand.copy(alpha = if (enabled) 1f else .4f))
		.clickable(enabled, role = Role.Button, onClickLabel = label) { haptics.performHapticFeedback(HapticFeedbackType.VirtualKey); send() },
		contentAlignment = Alignment.Center) {
		Icon(painterResource(R.drawable.ic_arrow_up), label, Modifier.size(Tokens.s22), tint = Tokens.onBrand)
	}
}

// A heading inside a form: muted and small, with room above.
@Composable
internal fun FormHeading(text: String) =
	Text(text, Modifier.padding(top = Tokens.s12).semantics { heading() }, color = Tokens.muted, style = MaterialTheme.typography.labelLarge)

// A filled button with the corners of the other controls instead of a pill. As the main action of a screen, a tap clicks lightly.
@Composable
internal fun PairButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
	colors: ButtonColors = ButtonDefaults.buttonColors(), content: @Composable RowScope.() -> Unit) {
	val haptics = LocalHapticFeedback.current
	Button({ haptics.performHapticFeedback(HapticFeedbackType.VirtualKey); onClick() }, modifier, enabled, RoundedCornerShape(Tokens.controlRadius), colors, content = content)
}
