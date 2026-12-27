package com.buildledger.feature.work

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.toRoute
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlChip
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlOutline
import com.buildledger.core.designsystem.component.BlSegmented
import com.buildledger.core.designsystem.component.BlSkeletonBody
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.BlTopBar
import com.buildledger.core.designsystem.component.BlWindow
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.navigation.S031WorkOverview
import com.buildledger.core.navigation.S032WorkAttendanceTab
import com.buildledger.core.navigation.S033WorkMeasurementsTab
import com.buildledger.core.navigation.S034WorkMaterialsTab
import com.buildledger.core.navigation.S035WorkPaymentsTab
import com.buildledger.core.navigation.S036WorkProgressTab
import com.buildledger.core.navigation.S037WorkPhotosTab
import com.buildledger.core.navigation.S038WorkDocumentsTab
import com.buildledger.core.navigation.S039WorkHistoryTab

/** Compact crimson pill used in top bars ("+ New") on 026, or neutral ("+ Custom") on 027. */
@Composable
internal fun PillAction(text: String, icon: String? = "add", primary: Boolean = true, onClick: () -> Unit) {
    val c = BlTheme.colors
    val shape = RoundedCornerShape(50)
    val fg = if (primary) c.onPrimary else c.onSurface
    Row(
        Modifier.heightIn(min = 40.dp).clip(shape).background(if (primary) c.primary else c.surface)
            .then(if (primary) Modifier else Modifier.border(1.dp, c.border, shape))
            .blClickable(onClick = onClick).padding(horizontal = BlSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { BlIcon(icon, size = 18.dp, tint = fg); Spacer(Modifier.width(BlSpace.xs)) }
        BlText(text, BlTheme.type.labelLg.copy(fontSize = 13.sp), color = fg, maxLines = 1)
    }
}

/** Short chip label for a category group ("Civil & structural" → "Civil"). */
internal fun groupShort(group: String) = when (group) {
    "Civil & structural" -> "Civil"
    "Finishing work" -> "Finishing"
    "Electrical, plumbing & interior" -> "Electrical"
    "Other work" -> "Other"
    else -> group
}

internal val ACCOUNT_TABS = listOf("Overview", "Attendance", "Measurements", "Materials", "Payments", "Progress", "Photos", "Documents", "History")

private fun tabRoute(index: Int, id: Long): Any = when (index) {
    1 -> S032WorkAttendanceTab(id); 2 -> S033WorkMeasurementsTab(id); 3 -> S034WorkMaterialsTab(id); 4 -> S035WorkPaymentsTab(id)
    5 -> S036WorkProgressTab(id); 6 -> S037WorkPhotosTab(id); 7 -> S038WorkDocumentsTab(id); 8 -> S039WorkHistoryTab(id)
    else -> S031WorkOverview(id)
}

/** Switches account tabs without stacking them: every tab sits directly above 031, so Back returns to the overview. */
internal fun NavController.openAccountTab(index: Int, accountId: Long, current: Int) {
    if (index == current) return
    if (index == 0) {
        // Pop only to this account's overview directly below; another account's 031 further down must not be reached.
        val prev = previousBackStackEntry
        val prevIsSameOverview = prev != null && prev.destination.hasRoute<S031WorkOverview>() &&
            runCatching { prev.toRoute<S031WorkOverview>().accountId }.getOrNull() == accountId
        if (prevIsSameOverview) popBackStack()
        else navigate(S031WorkOverview(accountId)) { popUpTo(currentBackStackEntry?.destination?.id ?: 0) { inclusive = true } }
        return
    }
    navigate(tabRoute(index, accountId)) {
        if (current == 0) launchSingleTop = true
        else popUpTo(currentBackStackEntry?.destination?.id ?: 0) { inclusive = true }
    }
}

/** Horizontal pill tabs shared by 031–039; scrolls so the selected tab is visible. */
@Composable
internal fun AccountTabRow(selected: Int, onSelect: (Int) -> Unit) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (selected - 1).coerceAtLeast(0))
    Column {
        LazyRow(Modifier.fillMaxWidth().padding(vertical = BlSpace.sm), state = state, contentPadding = PaddingValues(horizontal = BlSpace.page),
            horizontalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            itemsIndexed(ACCOUNT_TABS) { i, t -> BlChip(t, i == selected) { onSelect(i) } }
        }
        BlDivider()
    }
}

/**
 * Frame for the work account screens 031–039: sticky top bar, the tab row, and a lazy body.
 */
@Composable
internal fun AccountScaffold(
    title: String,
    subtitle: String?,
    tab: Int,
    accountId: Long,
    nav: NavController,
    actions: @Composable RowScope.() -> Unit = {},
    snackbar: SnackbarHostState? = null,
    loading: Boolean = false,
    content: LazyListScope.() -> Unit,
) {
    val c = BlTheme.colors
    Box(Modifier.fillMaxSize().background(c.background)) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).imePadding()) {
            BlTopBar(title, subtitle = subtitle, onBack = { nav.popBackStack() }, actions = actions)
            AccountTabRow(tab) { nav.openAccountTab(it, accountId, tab) }
            if (loading) BlSkeletonBody(BlOutline.PAGE, Modifier.weight(1f).fillMaxWidth(), Modifier.padding(start = BlSpace.page + BlWindow.margin, end = BlSpace.page + BlWindow.margin, top = BlSpace.lg), mayBeGone = true)
            else LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = BlSpace.page + BlWindow.margin, end = BlSpace.page + BlWindow.margin, top = BlSpace.lg, bottom = BlSpace.xl),
                verticalArrangement = Arrangement.spacedBy(BlSpace.md),
                content = content,
            )
        }
        if (snackbar != null) com.buildledger.core.designsystem.component.BlSpeaks(snackbar)
        if (snackbar != null) SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = BlSpace.xl))
    }
}

/**
 * Bottom sheet to set a 0–100 % value (account completion, stage progress). [onSave] gets the value and a callback that
 * shows a save error in the sheet; the caller closes the sheet only on success.
 */
@Composable
internal fun PercentSheet(title: String, initial: Int, onDismiss: () -> Unit, onSave: (value: Int, onError: (String) -> Unit) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial.toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    BlBottomSheet(title, onDismiss) {
        Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
            BlSegmented(listOf(0, 25, 50, 75, 100).map { it to "$it%" }, text.toIntOrNull() ?: -1, { text = it.toString(); error = null })
            BlTextField(text, { v -> text = v.filter(Char::isDigit).take(3); error = null }, label = "Progress (%)", style = FieldStyle.MONO, keyboardType = KeyboardType.Number,
                suffix = "%", error = error)
            BlButton("Save", Modifier.fillMaxWidth()) {
                val v = text.toIntOrNull()
                if (v == null || v !in 0..100) error = "Enter a value from 0 to 100" else onSave(v) { e -> error = e }
            }
        }
    }
}

/** Simple sheet body wrapper with page padding. */
@Composable
internal fun SheetBody(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md), content = content)
