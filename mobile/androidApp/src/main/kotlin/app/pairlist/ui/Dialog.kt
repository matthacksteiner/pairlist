package app.pairlist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.TextFieldValue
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
	maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE, minLines: Int = 1) {
	val interaction = remember { MutableInteractionSource() }
	BasicTextField(value, onValueChange, modifier.defaultMinSize(TextFieldDefaults.MinWidth, Tokens.fieldHeight), enabled, readOnly, fieldStyle(enabled),
		keyboardOptions, keyboardActions, singleLine, maxLines, minLines, visualTransformation, interactionSource = interaction,
		cursorBrush = SolidColor(Tokens.ink)) {
		FieldLook(value, it, enabled, singleLine, visualTransformation, interaction, isError, label, placeholder, trailingIcon, supportingText)
	}
}

// The same for a value with a selection, as the task name in the editor has.
@Composable
internal fun PairField(value: TextFieldValue, onValueChange: (TextFieldValue) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
	label: (@Composable () -> Unit)? = null, placeholder: (@Composable () -> Unit)? = null, singleLine: Boolean = false,
	visualTransformation: VisualTransformation = VisualTransformation.None) {
	val interaction = remember { MutableInteractionSource() }
	BasicTextField(value, onValueChange, modifier.defaultMinSize(TextFieldDefaults.MinWidth, Tokens.fieldHeight), enabled, textStyle = fieldStyle(enabled),
		singleLine = singleLine, maxLines = if (singleLine) 1 else Int.MAX_VALUE, visualTransformation = visualTransformation,
		interactionSource = interaction, cursorBrush = SolidColor(Tokens.ink)) {
		FieldLook(value.text, it, enabled, singleLine, visualTransformation, interaction, false, label, placeholder, null, null)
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
