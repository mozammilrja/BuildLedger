package com.buildledger.core.designsystem.component

import androidx.compose.runtime.SideEffect
import com.buildledger.core.designsystem.HideWindowWhileLocked
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.sp
import com.buildledger.core.designsystem.BlRadius
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.LocalAppLocked
import com.buildledger.core.designsystem.LocalTextScale
import com.buildledger.core.designsystem.SameTextSize
import com.buildledger.core.designsystem.withText
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

enum class FieldStyle { BODY, MONO, DISPLAY }

/** Label shown above a field ("Amount (₹) *"). */
@Composable
fun BlFieldLabel(label: String, required: Boolean = false, modifier: Modifier = Modifier) =
    BlText(label + if (required) " *" else "", BlTheme.type.labelMd.copy(fontSize = 13.sp), modifier, color = BlTheme.colors.onSurface)

@Composable
private fun FieldBox(error: String?, focused: Boolean, minHeight: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val c = BlTheme.colors
    val shape = RoundedCornerShape(BlRadius.default)
    Box(
        modifier.fillMaxWidth().heightIn(min = minHeight).clip(shape)
            .background(if (c.isDark) c.backgroundSecondary else c.surface, shape)
            .border(1.dp, when { error != null -> c.error; focused -> c.primary; else -> c.border }, shape),
        contentAlignment = Alignment.CenterStart,
    ) { content() }
}

/**
 * 48dp text input with label above, optional unit suffix and inline error (input-field spec).
 * [style] MONO is used for amounts/dates/measurements; DISPLAY for the big dot-matrix amount on payment screens.
 */
@Composable
fun BlTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String = "",
    required: Boolean = false,
    error: String? = null,
    suffix: String? = null,
    leadingIcon: String? = null,
    style: FieldStyle = FieldStyle.BODY,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    singleLine: Boolean = true,
    minLines: Int = 1,
    enabled: Boolean = true,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    onDone: (() -> Unit)? = null,
    /** The placeholder is a default the screen is really using (calculators), so it is shown like a value, not like an example. */
    placeholderInUse: Boolean = false,
    /** Name for a screen reader where the design shows no label. */
    description: String? = null,
) {
    val c = BlTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val textStyle: TextStyle = when (style) {
        FieldStyle.BODY -> BlTheme.type.bodyMd
        FieldStyle.MONO -> BlTheme.type.monoMd
        FieldStyle.DISPLAY -> BlTheme.type.displayMdMobile
    }.copy(color = if (enabled) c.onSurface else c.onSurfaceSecondary)
    Column(Modifier.widthIn(max = BlWindow.READING).then(modifier).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
        if (label != null) BlFieldLabel(label, required)
        FieldBox(error, focused, if (style == FieldStyle.DISPLAY) 56.dp else if (singleLine) 48.dp else 96.dp) {
            Row(Modifier.fillMaxWidth().padding(horizontal = if (BlWindow.tight) BlSpace.sm else BlSpace.lg, vertical = if (singleLine) 0.dp else BlSpace.md), verticalAlignment = Alignment.CenterVertically) {
                if (leadingIcon != null) { BlIcon(leadingIcon, size = 18.dp, tint = c.onSurfaceSecondary); Spacer(Modifier.width(BlSpace.sm)) }
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) BlText(placeholder, textStyle, color = if (placeholderInUse) c.onSurface else c.onSurfaceMuted, maxLines = if (singleLine) 1 else 4)
                    BasicTextField(
                        value = value, onValueChange = onValueChange, enabled = enabled, singleLine = singleLine, minLines = minLines,
                        textStyle = textStyle, cursorBrush = SolidColor(c.primary), interactionSource = interaction,
                        visualTransformation = visualTransformation,
                        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = if (onDone != null) ImeAction.Done else imeAction),
                        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
                        modifier = Modifier.fillMaxWidth().semantics {
                            (label ?: description ?: placeholder.ifEmpty { null })?.let { contentDescription = it }
                            if (error != null) error(error)
                        },
                    )
                }
                val voice = LocalVoiceEntry.current
                if (voice != null && enabled && keyboardType == KeyboardType.Text && visualTransformation === VisualTransformation.None) {
                    val now by androidx.compose.runtime.rememberUpdatedState(value); val set by androidx.compose.runtime.rememberUpdatedState(onValueChange); val name = label ?: description ?: placeholder
                    Box(Modifier.size(40.dp).clip(CircleShape).blClickable { voice.listen(name) { said -> set(if (now.isBlank()) said else now.trimEnd() + " " + said) } }.semantics { contentDescription = "Speak: $name" }, contentAlignment = Alignment.Center) { BlIcon("mic", size = 20.dp, tint = c.onSurfaceSecondary) }
                }
                if (suffix != null) { Spacer(Modifier.width(BlSpace.sm)); val large = LocalDensity.current.fontScale > 1.05f // a long unit must not push the number out
                    BlText(suffix, BlTheme.type.monoSm, if (large) Modifier.weight(1f) else Modifier, color = c.onSurfaceSecondary, maxLines = if (large) 2 else 1, textAlign = if (large) androidx.compose.ui.text.style.TextAlign.End else null) }
            }
        }
        if (error != null) BlText(error, BlTheme.type.bodySm, color = c.error)
    }
}

/** Read-only field that opens a picker (dropdown sheet, date picker). */
@Composable
fun BlPickerField(
    value: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String = "Select",
    required: Boolean = false,
    error: String? = null,
    trailingIcon: String = "expand_more",
    mono: Boolean = false,
    onClick: () -> Unit,
) {
    val c = BlTheme.colors
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
        if (label != null) BlFieldLabel(label, required)
        FieldBox(error, false, 48.dp, Modifier.clip(RoundedCornerShape(BlRadius.default)).blClickable(role = Role.DropdownList, onClick = onClick)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = BlSpace.md), verticalAlignment = Alignment.CenterVertically) {
                BlText(value.ifEmpty { placeholder }, if (mono) BlTheme.type.monoMd else BlTheme.type.bodyMd, Modifier.weight(1f),
                    color = if (value.isEmpty()) c.onSurfaceMuted else c.onSurface, maxLines = 1, whole = true)
                BlIcon(trailingIcon, size = 18.dp, tint = c.onSurfaceSecondary)
            }
        }
        if (error != null) BlText(error, BlTheme.type.bodySm, color = c.error)
    }
}

/** Dropdown backed by a bottom sheet of options. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> BlDropdown(
    options: List<T>,
    selected: T?,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    fieldLabel: String? = null,
    placeholder: String = "Select",
    required: Boolean = false,
    error: String? = null,
    sheetTitle: String = fieldLabel ?: "Select",
) {
    var open by remember { mutableStateOf(false) }
    BlPickerField(selected?.let(label) ?: "", modifier, fieldLabel, placeholder, required, error) { open = true }
    if (open) {
        BlBottomSheet(title = sheetTitle, onDismiss = { open = false }) {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                items(options) { o ->
                    val sel = o == selected
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).blClickable(role = Role.RadioButton, selected = sel) { onSelect(o); open = false }
                            .padding(horizontal = BlSpace.page),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BlText(label(o), BlTheme.type.bodyMd, Modifier.weight(1f))
                        if (sel) BlIcon("check", size = 20.dp, tint = BlTheme.colors.primary)
                    }
                }
            }
        }
    }
}

val DMY: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

/** DD/MM/YYYY date field with the Material 3 date picker. [maxDate] blocks future dates where required. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlDateField(
    date: LocalDate?,
    onDate: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    required: Boolean = false,
    error: String? = null,
    maxDate: LocalDate? = null,
    placeholder: String = "DD/MM/YYYY",
) {
    var open by remember { mutableStateOf(false) }
    BlPickerField(date?.format(DMY) ?: "", modifier, label, placeholder, required, error, trailingIcon = "calendar_month", mono = true) { open = true }
    if (open && !LocalAppLocked.current) {
        // A whole month needs height. On a phone on its side the date is typed instead.
        val low = BlWindow.low
        val state = rememberDatePickerState(
            initialSelectedDateMillis = (date ?: LocalDate.now()).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
            initialDisplayMode = if (low) DisplayMode.Input else DisplayMode.Picker,
            selectableDates = object : androidx.compose.material3.SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                    maxDate == null || Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate() <= maxDate
            },
        )
        LaunchedEffect(low) { if (low) state.displayMode = DisplayMode.Input }
        val select = { state.selectedDateMillis?.let { onDate(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }; open = false }
        val yes = @Composable { TextButton(onClick = select) { BlText("Select", BlTheme.type.labelLg, color = BlTheme.colors.primary) } }; val no = @Composable { TextButton(onClick = { open = false }) { BlText("Cancel", BlTheme.type.labelLg) } }
        if (BlWindow.width >= CALENDAR) DatePickerDialog(onDismissRequest = { open = false }, confirmButton = { SameTextSize(yes) }, dismissButton = { SameTextSize(no) }) { SameTextSize { DatePicker(state, showModeToggle = !low) } }
        // Android's calendar is 360 dp wide whatever the screen. On a narrower one, the smallest phones and a closed foldable, it is drawn a little smaller, so that its buttons stay inside.
        // Its text gets smaller with it, so only larger text that was asked for in the app is added.
        else { val part = BlWindow.width / CALENDAR; Dialog(onDismissRequest = { open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            val here = LocalDensity.current.withText(LocalTextScale.current.coerceAtLeast(1f))
            CompositionLocalProvider(LocalDensity provides Density(here.density * part, here.fontScale)) {
                Column(Modifier.width(360.dp).clip(DatePickerDefaults.shape).background(DatePickerDefaults.colors().containerColor).verticalScroll(rememberScrollState())) {
                    DatePicker(state, showModeToggle = !low); Row(Modifier.align(Alignment.End).padding(bottom = 8.dp, end = 6.dp)) { no(); yes() } }
            }
        } }
    }
}

private val CALENDAR = 368.dp

/** Settings-style row with a switch (screens 251–255). */
@Composable
fun BlSwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, subtitle: String? = null, icon: String? = null, enabled: Boolean = true) {
    val c = BlTheme.colors
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).padding(vertical = BlSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { BlIcon(icon, size = 20.dp, tint = c.onSurfaceSecondary); Spacer(Modifier.width(BlSpace.md)) }
        Column(Modifier.weight(1f).padding(end = BlSpace.md)) {
            BlText(title, BlTheme.type.titleSm.copy(fontSize = 14.sp))
            if (subtitle != null) BlText(subtitle, BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        }
        Switch(
            checked = checked, onCheckedChange = null, enabled = enabled, // the whole row is the switch
            colors = SwitchDefaults.colors(
                checkedThumbColor = c.onPrimary, checkedTrackColor = c.primary, uncheckedThumbColor = c.onSurfaceSecondary,
                uncheckedTrackColor = c.surfaceElevated, uncheckedBorderColor = c.border,
            ),
        )
    }
}

/** Navigation row inside a settings/hub card ("Theme & appearance  >"). */
@Composable
fun BlNavRow(title: String, modifier: Modifier = Modifier, icon: String? = null, subtitle: String? = null, value: String? = null, danger: Boolean = false, onClick: () -> Unit) {
    val c = BlTheme.colors
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).blClickable(onClick = onClick).padding(vertical = BlSpace.sm), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { BlIcon(icon, size = 20.dp, tint = if (danger) c.primary else c.onSurfaceSecondary); Spacer(Modifier.width(BlSpace.md)) }
        Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
            BlText(title, BlTheme.type.titleSm.copy(fontSize = 14.sp), color = if (danger) c.primary else c.onSurface)
            if (subtitle != null) BlText(subtitle, BlTheme.type.bodySm, color = c.onSurfaceSecondary)
        }
        if (value != null) { BlText(value, BlTheme.type.monoSm, Modifier.blAtMost(0.6f), color = c.onSurfaceSecondary, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.End); Spacer(Modifier.width(BlSpace.xs)) }
        BlIcon("chevron_right", size = 18.dp, tint = c.onSurfaceSecondary)
    }
}

/** Search input with leading search icon and clear action (global offline search, filter bars). */
@Composable
fun BlSearchField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = "Search", onSearch: (() -> Unit)? = null) {
    BlTextField(value, onValueChange, modifier, placeholder = placeholder, leadingIcon = "search", imeAction = ImeAction.Search, onDone = onSearch)
}

/**
 * Modal bottom sheet on the elevated surface with a title row (filter sheets, export sheets). It scrolls when it is taller than the screen, as many are in landscape
 * or with large text; a list inside it needs a greatest height of its own.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlBottomSheet(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    // Never opened while locked; one that is already open is hidden, keeping what was typed in it.
    var opened by remember { mutableStateOf(false) }
    if (LocalAppLocked.current && !opened) return
    SideEffect { opened = true }
    val c = BlTheme.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surfaceElevated,
        scrimColor = c.scrim,
        shape = RoundedCornerShape(topStart = BlRadius.xl, topEnd = BlRadius.xl),
    ) { SameTextSize {
        HideWindowWhileLocked()
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = BlSpace.xl), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
            BlText(title, BlTheme.type.headlineSm, Modifier.padding(horizontal = BlSpace.page))
            BlWindowMessage(Modifier.padding(horizontal = BlSpace.page))
            content()
        }
    } }
}
