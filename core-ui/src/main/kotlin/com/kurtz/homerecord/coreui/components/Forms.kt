package com.kurtz.homerecord.coreui.components

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.kurtz.homerecord.core.units.Money
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.kurtz.homerecord.coreui.shell.LocalTagPrefix
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import com.kurtz.homerecord.core.units.LengthParser
import com.kurtz.homerecord.core.units.UnitSystem
import com.kurtz.homerecord.coreui.R
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.ZoneOffset

/**
 * Full-screen editor with Close and Save (AC-U6). When [dirty], Close and back ask before discarding.
 * A [placeholder] (loading or error state) replaces the body under the same bar, Close and a disabled Save, so the icon never flips once the form arrives (rule 3).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormScaffold(
    title: String,
    dirty: Boolean,
    saveEnabled: Boolean,
    onClose: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: (@Composable (Modifier) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val requestClose = { if (dirty) confirmDiscard = true else onClose() }
    BackHandler(enabled = dirty) { confirmDiscard = true }
    Scaffold(
        modifier = modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = requestClose, modifier = Modifier.testTag("${LocalTagPrefix.current}_close")) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.close))
                    }
                },
                actions = {
                    TextButton(onClick = onSave, enabled = saveEnabled && placeholder == null, modifier = Modifier.testTag("${LocalTagPrefix.current}_save")) { Text(stringResource(R.string.save)) }
                },
            )
        },
    ) { padding ->
        if (placeholder != null) {
            placeholder(Modifier.padding(padding))
            return@Scaffold
        }
        Column(
            Modifier
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
        ) { content() }
    }
    if (confirmDiscard) DiscardChangesDialog(onDiscard = { confirmDiscard = false; onClose() }, onKeepEditing = { confirmDiscard = false })
}

/** "Discard changes?" asked when a dirty form is closed (ui-standards rule 3); every form uses this one. */
@Composable
fun DiscardChangesDialog(onDiscard: () -> Unit, onKeepEditing: () -> Unit) {
    AlertDialog(
        modifier = Modifier.windowTestTags(),
        onDismissRequest = onKeepEditing,
        title = { Text(stringResource(R.string.discard_title)) },
        text = { Text(stringResource(R.string.discard_body)) },
        confirmButton = {
            TextButton(onClick = onDiscard, modifier = Modifier.heightIn(min = 48.dp).testTag("${LocalTagPrefix.current}_discard")) {
                Text(stringResource(R.string.discard))
            }
        },
        dismissButton = {
            TextButton(onClick = onKeepEditing, modifier = Modifier.heightIn(min = 48.dp).testTag("${LocalTagPrefix.current}_keep_editing")) {
                Text(stringResource(R.string.keep_editing))
            }
        },
    )
}

/** Text field with a real label, required marker and inline error (ui-standards 21). */
@Composable
fun LabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    required: Boolean = false,
    helper: String? = null,
    error: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    singleLine: Boolean = true,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    cursorAtEnd: Boolean = false,
    /** Applied to every edit before it is shown or sent (digits only, a length cap); a key it drops does nothing. */
    filter: (String) -> String = { it },
) {
    // The field owns what is typed. On a slow phone the hoisted [value] (a ViewModel's state) arrives several keys
    // late; showing that stale value made each key land on old text, so "123.71" saved as $1.00 or "23.711" (QA F18).
    // Values this field sent itself are only acknowledged as they arrive; any other value (restored draft, "Use
    // total", a reset) replaces the text with the cursor after it. [cursorAtEnd] (money) starts the cursor after the
    // text; other fields start at the beginning, as Material's String field, so a long prefilled value shows its start.
    var field by remember { mutableStateOf(TextFieldValue(value, if (cursorAtEnd) TextRange(value.length) else TextRange.Zero)) }
    val pending = remember { ArrayDeque<String>() }
    var seen by remember { mutableStateOf(value) }
    if (value != seen) {
        seen = value
        val at = pending.indexOf(value)
        if (at >= 0) {
            repeat(at + 1) { pending.removeFirst() }
        } else {
            pending.clear()
            if (value != field.text) field = TextFieldValue(value, TextRange(value.length))
        }
    }
    OutlinedTextField(
        value = field,
        onValueChange = { edit ->
            val text = filter(edit.text)
            val next = if (text == edit.text) edit else TextFieldValue(text, TextRange(text.length))
            val changed = next.text != field.text
            field = next
            if (changed) {
                pending.addLast(next.text)
                onValueChange(next.text)
            }
        },
        modifier = modifier.fillMaxWidth(),
        label = { Text(if (required) stringResource(R.string.required_label, label) else label) },
        supportingText = (error ?: helper)?.let { { Text(it) } },
        isError = error != null,
        singleLine = singleLine,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = keyboardActions,
    )
}

/** Length input in inches: accepts `12'6"`, `12.5`, `12 6` and metres in metric mode (AC-C4). */
@Composable
fun LengthField(
    label: String,
    inches: Int?,
    onInchesChange: (Int?) -> Unit,
    system: UnitSystem,
    modifier: Modifier = Modifier,
    required: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    var text by rememberSaveable { mutableStateOf(inches?.let { LengthParser.format(it, system) }.orEmpty()) }
    var touched by rememberSaveable { mutableStateOf(false) }
    val parsed = LengthParser.parse(text, system)
    val invalid = touched && text.isNotBlank() && parsed == null
    LabeledField(
        label = label,
        value = text,
        onValueChange = {
            text = it
            touched = true
            onInchesChange(LengthParser.parse(it, system))
        },
        modifier = modifier,
        required = required,
        helper = stringResource(if (system == UnitSystem.IMPERIAL) R.string.length_helper_imperial else R.string.length_helper_metric),
        error = if (invalid) stringResource(R.string.length_error) else null,
        keyboardType = KeyboardType.Text,
        imeAction = imeAction,
        keyboardActions = keyboardActions,
    )
}

/** Money input in cents with a numeric keypad. */
@Composable
fun MoneyField(
    label: String,
    cents: Long?,
    onCentsChange: (Long?) -> Unit,
    modifier: Modifier = Modifier,
    required: Boolean = false,
) {
    var text by rememberSaveable { mutableStateOf(cents?.let { Money.format(it) }.orEmpty()) }
    MoneyField(label, text, { text = it; onCentsChange(Money.parseCents(it)) }, modifier, required)
}

/**
 * Money input over a typed draft (forms that keep the text in SavedStateHandle and parse on save with
 * [Money.parseCents]); shows [error], or the standard money error when the text is not an amount.
 */
@Composable
fun MoneyField(
    label: String,
    text: String,
    onTextChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    required: Boolean = false,
    error: String? = null,
    imeAction: ImeAction = ImeAction.Next,
) {
    val invalid = text.isNotBlank() && Money.parseCents(text) == null
    // Read unconditionally: a stringResource call skipped or reached by `error ?: if (invalid) …` as the error cleared
    // shifted the field's remembered state, so the field lost focus after the first key and "123.71" saved as $1.00 (QA F18).
    val moneyError = stringResource(R.string.money_error)
    LabeledField(
        label = label,
        value = text,
        onValueChange = onTextChange,
        modifier = modifier,
        required = required,
        error = error ?: if (invalid) moneyError else null,
        keyboardType = KeyboardType.Decimal,
        imeAction = imeAction,
        cursorAtEnd = true,
    )
}

/**
 * Date field backed by the Material date picker. The value stays ISO `yyyy-MM-dd`; the field shows it as the
 * locale's medium date ("Nov 29, 2026"), as every read-only screen does (rule 22, QA judge:date-field-iso).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(
    label: String,
    isoDate: String?,
    onDateChange: (String?) -> Unit,
    modifier: Modifier = Modifier,
    required: Boolean = false,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value = isoDate?.let { displayDate(it) }.orEmpty(),
        onValueChange = {},
        readOnly = true,
        interactionSource = rememberOpensOnTap { open = true },
        modifier = modifier.fillMaxWidth(),
        label = { Text(if (required) stringResource(R.string.required_label, label) else label) },
        trailingIcon = {
            IconButton(onClick = { open = true }) {
                Icon(Icons.Rounded.CalendarMonth, contentDescription = stringResource(R.string.pick_date, label))
            }
        },
    )
    if (open) {
        val initial = isoDate?.let { runCatching { LocalDate.parse(it).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull() }
        val state = rememberDatePickerState(initialSelectedDateMillis = initial)
        DatePickerDialog(
            modifier = Modifier.windowTestTags(),
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    open = false
                    onDateChange(state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString() })
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(state) }
    }
}

/**
 * A read-only picker field opens its picker from a tap anywhere on the field, not only from the trailing icon:
 * a tap on the body otherwise just focuses a field that cannot be typed in (QA F11: Due stayed empty).
 */
@Composable
private fun rememberOpensOnTap(onTap: () -> Unit): MutableInteractionSource {
    val source = remember { MutableInteractionSource() }
    LaunchedEffect(source) {
        source.interactions.collect { if (it is PressInteraction.Release) onTap() }
    }
    return source
}

/**
 * Time of day shown read-only; the clock button opens the Material time picker (ui-standards rule 22).
 * The picker's open state is kept here, like [DateField].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeField(
    label: String,
    time: LocalTime,
    onTimeChange: (LocalTime) -> Unit,
    modifier: Modifier = Modifier,
    is24Hour: Boolean = android.text.format.DateFormat.is24HourFormat(androidx.compose.ui.platform.LocalContext.current),
) {
    var open by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value = time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)),
        onValueChange = {},
        readOnly = true,
        interactionSource = rememberOpensOnTap { open = true },
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        trailingIcon = {
            IconButton(onClick = { open = true }, modifier = Modifier.testTag("${LocalTagPrefix.current}_pick_time")) {
                Icon(Icons.Rounded.Schedule, contentDescription = stringResource(R.string.pick_time, label))
            }
        },
    )
    if (open) {
        val state = rememberTimePickerState(initialHour = time.hour, initialMinute = time.minute, is24Hour = is24Hour)
        TimePickerDialog(
            modifier = Modifier.windowTestTags(),
            onDismissRequest = { open = false },
            title = { Text(label) },
            confirmButton = {
                TextButton(onClick = {
                    open = false
                    onTimeChange(LocalTime.of(state.hour, state.minute))
                }, modifier = Modifier.testTag("${LocalTagPrefix.current}_pick_time_ok")) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } },
        ) { TimePicker(state) }
    }
}

/** Enum chooser as a segmented row (up to 4 options). Longer lists belong in an [OptionsSheet]. */
@Composable
fun <T> EnumPicker(
    options: List<T>,
    selected: T?,
    onSelect: (T) -> Unit,
    labelOf: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    tagOf: ((T) -> String)? = null,
) {
    require(options.size <= 4) { "EnumPicker holds at most 4 options; use OptionsSheet" }
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                modifier = Modifier.heightIn(min = 48.dp).then(tagOf?.let { Modifier.testTag(it(option)) } ?: Modifier),
            ) { Text(labelOf(option)) }
        }
    }
}
