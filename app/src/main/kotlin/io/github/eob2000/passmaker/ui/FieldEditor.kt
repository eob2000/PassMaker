package io.github.eob2000.passmaker.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.eob2000.passmaker.model.DraftField
import io.github.eob2000.passmaker.model.FieldAlign
import io.github.eob2000.passmaker.model.FieldKind
import io.github.eob2000.passmaker.model.PassDraft
import io.github.eob2000.passmaker.model.Section
import io.github.eob2000.passmaker.model.isOverfilled
import io.github.eob2000.passmaker.model.maxFields
import io.github.eob2000.passmaker.pkpass.isCurrency
import io.github.eob2000.passmaker.pkpass.isMoney
import io.github.eob2000.passmaker.pkpass.parseLocal
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

@Composable
fun SectionEditor(
    draft: PassDraft,
    section: Section,
    focus: String?,
    onFocused: () -> Unit,
    onChange: (List<DraftField>) -> Unit,
) {
    val fields = draft.section(section)
    val max = draft.style.maxFields(section)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(section.label, style = MaterialTheme.typography.titleMedium)
                Text(section.help, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            if (fields.size < max) {
                TextButton({ onChange(fields + DraftField()) }) {
                    Icon(Icons.Filled.Add, null)
                    Text("Add")
                }
            }
        }
        if (draft.isOverfilled(section)) {
            Text(
                "${draft.style.label} passes take at most $max here",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        fields.forEachIndexed { index, field ->
            key(field.id) {
                FieldCard(
                    field = field,
                    focus = field.id == focus,
                    onFocused = onFocused,
                    canAlign = section != Section.Primary && section != Section.Back,
                    onChange = { new -> onChange(fields.map { if (it.id == new.id) new else it }) },
                    onDelete = { onChange(fields - field) },
                    onUp = if (index > 0) ({ onChange(fields.swapped(index, index - 1)) }) else null,
                    onDown = if (index < fields.lastIndex) ({ onChange(fields.swapped(index, index + 1)) }) else null,
                )
            }
        }
    }
}

/** Moves the cursor here, scrolling it into view, when a tap on the preview asked for it. */
@Composable
fun Modifier.focusWhen(asked: Boolean, onFocused: () -> Unit): Modifier {
    val requester = remember { FocusRequester() }
    LaunchedEffect(asked) {
        if (asked) {
            requester.requestFocus()
            onFocused()
        }
    }
    return focusRequester(requester)
}

private fun <T> List<T>.swapped(a: Int, b: Int) = toMutableList().also {
    it[a] = this[b]
    it[b] = this[a]
}

@Composable
private fun FieldCard(
    field: DraftField,
    focus: Boolean,
    onFocused: () -> Unit,
    canAlign: Boolean,
    onChange: (DraftField) -> Unit,
    onDelete: () -> Unit,
    onUp: (() -> Unit)?,
    onDown: (() -> Unit)?,
) {
    OutlinedCard {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    field.label, { onChange(field.copy(label = it)) }, Modifier.weight(0.42f),
                    label = { Text("Label") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                ValueInput(field, onChange, Modifier.weight(0.58f).focusWhen(focus, onFocused))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Choice(field.kind.label, FieldKind.entries, { it.label }) { kind ->
                    // A date and a time share one stored form; anything else would be left holding the wrong text.
                    val keep = kind == field.kind || kind.isTemporal && field.kind.isTemporal ||
                        kind == FieldKind.Text && field.kind == FieldKind.Currency
                    onChange(field.copy(kind = kind, value = if (keep) field.value else ""))
                }
                if (field.kind == FieldKind.Currency) {
                    val common = listOf("GBP", "EUR", "USD", "CAD", "AUD", "JPY", "CHF", "SEK", "NOK", "DKK", "PLN", "INR").filter(::isCurrency)
                    Choice(field.currency, common, { it }) { onChange(field.copy(currency = it)) }
                }
                if (canAlign) Choice(field.align.label, FieldAlign.entries, { it.label }) { onChange(field.copy(align = it)) }
                Spacer(Modifier.weight(1f))
                if (onUp != null || onDown != null) {
                    IconButton(onUp ?: {}, enabled = onUp != null) { Icon(Icons.Filled.KeyboardArrowUp, "Move up") }
                    IconButton(onDown ?: {}, enabled = onDown != null) { Icon(Icons.Filled.KeyboardArrowDown, "Move down") }
                }
                IconButton(onDelete) { Icon(Icons.Outlined.Delete, "Delete field") }
            }
        }
    }
}

@Composable
fun <T> Choice(current: String, options: List<T>, name: (T) -> String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton({ open = true }, contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text(current)
            Icon(Icons.Filled.ArrowDropDown, null)
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { option ->
                DropdownMenuItem({ Text(name(option)) }, {
                    open = false
                    onPick(option)
                })
            }
        }
    }
}

@Composable
private fun ValueInput(field: DraftField, onChange: (DraftField) -> Unit, modifier: Modifier) {
    if (field.kind.isTemporal) {
        MomentInput("Value", field.value, field.kind, field.hint, modifier) { onChange(field.copy(value = it)) }
        return
    }
    val money = field.kind == FieldKind.Currency
    var focused by remember { mutableStateOf(false) }
    OutlinedTextField(
        field.value,
        { typed -> onChange(field.copy(value = if (money) typed.replace(',', '.').filter { it.isDigit() || it in ".-" } else typed)) },
        modifier.onFocusChanged { focused = it.hasFocus },
        label = {
            // Resting in an empty box, the label shows the example that the preview shows.
            val example = field.value.isEmpty() && !focused && field.hint.isNotEmpty()
            Text(if (example) "e.g. ${field.hint}" else if (money) "Amount" else "Value", maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        placeholder = { if (field.hint.isNotEmpty()) Text(field.hint, maxLines = 1) },
        isError = money && field.value.isNotEmpty() && !isMoney(field.value),
        maxLines = 4,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            keyboardType = if (money) KeyboardType.Decimal else KeyboardType.Text,
        ),
    )
}

/** A date, a time or both, chosen with Material's pickers and kept as an ISO local date-time. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MomentInput(label: String, value: String, kind: FieldKind, hint: String, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    val current = parseLocal(value)
    var pickingDate by remember { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf(false) }
    // Holds the chosen day until its time is chosen too.
    var base by remember { mutableStateOf(current) }

    fun begin() {
        base = current
        if (kind == FieldKind.Time) pickingTime = true else pickingDate = true
    }
    Box(modifier) {
        OutlinedTextField(
            if (current == null) "" else DraftField(value = value, kind = kind).formatted(), {}, Modifier.fillMaxWidth(),
            readOnly = true, label = { Text(if (current == null && hint.isNotEmpty()) "e.g. $hint" else label, maxLines = 1) }, singleLine = true,
            placeholder = { Text(hint, maxLines = 1) },
            trailingIcon = { Icon(Icons.Outlined.CalendarMonth, null) },
        )
        // Over the text field, which would otherwise take the tap for itself.
        Box(
            Modifier.matchParentSize().clickable(role = Role.Button) { begin() }
                .semantics { contentDescription = "Choose ${kind.label.lowercase()}" },
        )
    }
    if (pickingDate) {
        val start = base ?: LocalDateTime.now()
        val state = rememberDatePickerState(start.toLocalDate().atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickingDate = false },
            confirmButton = {
                TextButton({
                    val day = state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate() }
                    pickingDate = false
                    if (day != null) {
                        val chosen = day.atTime(base?.toLocalTime() ?: LocalTime.NOON)
                        if (kind == FieldKind.DateTime) {
                            base = chosen
                            pickingTime = true
                        } else {
                            onPick(chosen.toString())
                        }
                    }
                }) { Text(if (kind == FieldKind.DateTime) "Next" else "OK") }
            },
            dismissButton = { TextButton({ pickingDate = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
    if (pickingTime) {
        val start = base ?: LocalDateTime.now().withMinute(0)
        val state = rememberTimePickerState(start.hour, start.minute)
        AlertDialog(
            onDismissRequest = { pickingTime = false },
            confirmButton = {
                TextButton({
                    pickingTime = false
                    onPick(start.toLocalDate().atTime(state.hour, state.minute).toString())
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ pickingTime = false }) { Text("Cancel") } },
            text = { TimePicker(state) },
        )
    }
}
