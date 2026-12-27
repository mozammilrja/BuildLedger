package com.buildledger.feature.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.designsystem.BlRadius
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlIcon
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSegmented
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlWindow
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.designsystem.component.blClickable
import com.buildledger.core.model.Money
import com.buildledger.core.model.ProjectStatus
import com.buildledger.core.navigation.S001SplashScreen
import com.buildledger.core.navigation.S002OnboardingIntroduction
import com.buildledger.core.navigation.S003OnboardingConstructionManagement
import com.buildledger.core.navigation.S004OnboardingOfflinePrivacy
import com.buildledger.core.navigation.S005FirstProjectSetup
import com.buildledger.core.navigation.S006HomeDashboardDark
import com.buildledger.core.navigation.S007EmptyDashboard
import com.buildledger.core.ui.KeptForm
import com.buildledger.core.ui.Storing
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

fun NavGraphBuilder.onboardingGraph(nav: NavController) {
    composable<S001SplashScreen> { SplashScreen(nav) }
    composable<S002OnboardingIntroduction> { OnboardingIntro(nav) }
    composable<S003OnboardingConstructionManagement> { OnboardingAttendance(nav) }
    composable<S004OnboardingOfflinePrivacy> { OnboardingPrivacy(nav) }
    composable<S005FirstProjectSetup> { FirstProjectSetup(nav) }
}

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    handle: androidx.lifecycle.SavedStateHandle,
    private val prefs: UserPreferencesRepository,
    private val projects: ProjectRepository,
    private val time: TimeSource,
) : ViewModel() {
    private val storing = Storing()
    suspend fun onboardingDone(): Boolean = prefs.current().onboardingComplete
    fun complete(then: () -> Unit) = viewModelScope.launch { prefs.setOnboardingComplete(); then() }

    data class Form(
        val name: String = "", val location: String = "", val renovation: Boolean = false, val budget: String = "",
        val start: LocalDate? = null, val floors: String = "", val errors: Map<String, String> = emptyMap(), val saving: Boolean = false,
    )
    private val kept = KeptForm(handle)
    private val _form = MutableStateFlow(Form(start = time.today()).let { f -> kept.entries?.let { e -> f.copy(name = e.text("name", ""), location = e.text("location", ""), renovation = e.yes("renovation", false), budget = e.text("budget", ""), start = e.date("start") ?: f.start, floors = e.text("floors", "")) } ?: f })
    val form = _form.asStateFlow()
    init { kept.keep(viewModelScope, _form) { mapOf("name" to it.name, "location" to it.location, "renovation" to it.renovation, "budget" to it.budget, "start" to it.start, "floors" to it.floors) } }
    fun edit(f: (Form) -> Form) = _form.update(f)

    fun create(onDone: () -> Unit) = viewModelScope.launch { storing.once("create") {
        val f = _form.value
        val budget = if (f.budget.isBlank()) Money.ZERO else Money.parse(f.budget)
        if (budget == null) { _form.update { it.copy(errors = mapOf("budget" to "Enter a valid amount, e.g. 4,50,000")) }; return@launch }
        _form.update { it.copy(saving = true) }
        val floors = parseFloorsPlanned(f.floors)
        val result = projects.saveProject(ProjectEntity(
            name = f.name, location = f.location, projectType = if (f.renovation) "Renovation" else "New house",
            startEpochDay = (f.start ?: time.today()).toEpochDay(), budgetPaise = budget.paise, floorsPlanned = floors,
            notes = f.floors.takeIf { it.isNotBlank() }?.let { "Floors: $it" } ?: "", status = ProjectStatus.IN_PROGRESS,
            createdAt = 0, updatedAt = 0,
        ))
        when (result) {
            is Outcome.Success -> { prefs.setOnboardingComplete(); onDone() }
            is Outcome.Invalid -> _form.update { it.copy(errors = result.errors, saving = false) }
            is Outcome.Failure -> _form.update { it.copy(errors = mapOf("name" to result.message), saving = false) }
        }
    } }
}

private fun NavController.finishOnboarding(route: Any) = navigate(route) { popUpTo(0) { inclusive = true } }

/** 001 — Splash. Shown on first launch before onboarding (the system splash covers later cold starts). */
@Composable
fun SplashScreen(nav: NavController, vm: OnboardingViewModel = hiltViewModel()) {
    val c = BlTheme.colors
    LaunchedEffect(Unit) {
        delay(1200)
        if (vm.onboardingDone()) nav.finishOnboarding(S006HomeDashboardDark)
        else nav.navigate(S002OnboardingIntroduction) { popUpTo<S001SplashScreen> { inclusive = true } }
    }
    Column(Modifier.fillMaxSize().background(c.background).windowInsetsPadding(WindowInsets.safeDrawing).padding(BlSpace.xl),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(96.dp).clip(RoundedCornerShape(28.dp)).background(c.surface).border(1.dp, c.border, RoundedCornerShape(28.dp)), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Image(painterResource(R.drawable.bl_mark), contentDescription = "BuildLedger icon", modifier = Modifier.size(72.dp))
        }
        Spacer(Modifier.height(BlSpace.lg))
        Row(verticalAlignment = Alignment.Top) {
            BlText("BuildLedger", BlTheme.type.displayLg)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.padding(top = 6.dp).size(10.dp).clip(CircleShape).background(c.primary))
        }
        BlText("Every work. Every rupee.", BlTheme.type.bodyMd.copy(fontSize = 15.sp), color = c.onSurfaceSecondary)
        Spacer(Modifier.weight(1f))
        Row(Modifier.clip(RoundedCornerShape(50)).background(c.surface).border(1.dp, c.border, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            BlIcon("lock", size = 14.dp, tint = c.onSurfaceSecondary); Spacer(Modifier.width(6.dp))
            BlText("100% Offline · On-Device Storage", BlTheme.type.labelMd, color = c.onSurfaceSecondary)
        }
        Spacer(Modifier.height(BlSpace.md))
        val context = androidx.compose.ui.platform.LocalContext.current; val version = androidx.compose.runtime.remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty().substringBefore('-') }
        BlText("v$version · Android ${android.os.Build.VERSION.RELEASE}", BlTheme.type.monoSm, color = c.onSurfaceSecondary)
    }
}

@Composable
private fun OnboardingFrame(step: Int, nav: NavController, vm: OnboardingViewModel, footer: @Composable () -> Unit, content: @Composable () -> Unit) {
    val c = BlTheme.colors
    Column(Modifier.fillMaxSize().background(c.background).windowInsetsPadding(WindowInsets.safeDrawing), horizontalAlignment = Alignment.CenterHorizontally) {
        val low = BlWindow.low; val wide = Modifier.widthIn(max = BlWindow.READING).fillMaxWidth()
        Row(Modifier.fillMaxWidth().padding(horizontal = BlSpace.page, vertical = if (low) 0.dp else BlSpace.lg), verticalAlignment = Alignment.CenterVertically) {
            repeat(3) { i -> Box(Modifier.padding(end = 6.dp).height(4.dp).width(if (i == step) 24.dp else 6.dp).clip(RoundedCornerShape(50)).background(if (i == step) c.primary else c.onSurfaceMuted)) }
            Spacer(Modifier.weight(1f))
            BlText("Skip", BlTheme.type.labelLg, Modifier.heightIn(min = 48.dp).blClickable { vm.complete { nav.finishOnboarding(S006HomeDashboardDark) } }.padding(12.dp), color = c.onSurfaceSecondary)
        }
        Column(Modifier.weight(1f).then(wide).verticalScroll(rememberScrollState()).padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.xl, Alignment.CenterVertically)) { content(); if (low) Box(Modifier.padding(bottom = BlSpace.page)) { footer() } }
        if (!low) Box(wide.padding(BlSpace.page)) { footer() }
    }
}

@Composable
private fun FeatureTile(icon: String, title: String, sub: String, modifier: Modifier) {
    BlCard(modifier, background = BlTheme.colors.background, radius = BlRadius.default, verticalSpacing = 2.dp) {
        BlIcon(icon, size = 20.dp)
        Spacer(Modifier.height(BlSpace.sm))
        BlText(title, BlTheme.type.titleMd)
        BlText(sub, BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
    }
}

/** The sentence each of the three pages opens with: a little larger than the largest heading, on every size of screen. */
private val opening: TextStyle @Composable get() = BlTheme.type.headlineLg.let { it.copy(fontSize = it.fontSize * 26 / 24, lineHeight = it.lineHeight * 32 / 30) }

/** 002 — Onboarding introduction. */
@Composable
fun OnboardingIntro(nav: NavController, vm: OnboardingViewModel = hiltViewModel()) = OnboardingFrame(0, nav, vm, footer = {
    BlButton("Continue", Modifier.fillMaxWidth()) { nav.navigate(S003OnboardingConstructionManagement) }
}) {
    Spacer(Modifier.height(BlSpace.xl))
    BlCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) { BlOverline("Foundation to finishing", Modifier.weight(1f)); BlIcon("foundation", tint = BlTheme.colors.primary) }
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            FeatureTile("groups", "Attendance", "Labour & Mistri", Modifier.weight(1f))
            FeatureTile("account_balance_wallet", "Ledger", "Every rupee", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            FeatureTile("straighten", "Calculators", "Tiles, steel, RCC", Modifier.weight(1f))
            FeatureTile("photo_library", "Site Proof", "Bills & photos", Modifier.weight(1f))
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
        BlText("Manage your entire build without spreadsheets or WhatsApp notes.", opening)
        BlText("Track civil work, daily Mistri wages, material stock, measurements, and contractor balances from one private ledger.", BlTheme.type.bodyMd.copy(fontSize = 15.sp), color = BlTheme.colors.onSurfaceSecondary)
    }
}

/** 003 — Onboarding: attendance & wages explainer (illustrative figures, not stored data). */
@Composable
fun OnboardingAttendance(nav: NavController, vm: OnboardingViewModel = hiltViewModel()) = OnboardingFrame(1, nav, vm, footer = {
    Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
        BlButton("Back", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { nav.popBackStack() }
        BlButton("Continue", Modifier.weight(1f)) { nav.navigate(S004OnboardingOfflinePrivacy) }
    }
}) {
    Spacer(Modifier.height(BlSpace.xl))
    val c = BlTheme.colors
    BlCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) { BlOverline("Daily attendance & wages", Modifier.weight(1f)); BlIcon("how_to_reg", tint = c.primary) }
        listOf(Triple("2 Labour · 1 Day", "Rate: ₹500/day", "₹1,000"), Triple("1 Mistri · 1 Day", "Rate: ₹800/day", "₹800")).forEach { (a, b, v) ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(BlRadius.default)).background(c.background).padding(BlSpace.md), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = BlSpace.sm)) { BlText(a, BlTheme.type.titleSm); BlText(b, BlTheme.type.monoSm, color = c.onSurfaceSecondary) }
                BlText(v, BlTheme.type.monoMd)
            }
        }
        Row(Modifier.fillMaxWidth()) { BlText("Daily total", BlTheme.type.titleSm, Modifier.weight(1f).padding(end = BlSpace.sm)); BlText("₹1,800", BlTheme.type.displayMdMobile, color = c.primary) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
        BlText("Track Mistri attendance, fractional days, and auto-calculated balances.", opening)
        BlText("Record full, half, or hourly attendance in seconds. Every rupee paid is reconciled against actual work and rates.", BlTheme.type.bodyMd.copy(fontSize = 15.sp), color = c.onSurfaceSecondary)
    }
}

/** 004 — Onboarding: offline & privacy. */
@Composable
fun OnboardingPrivacy(nav: NavController, vm: OnboardingViewModel = hiltViewModel()) = OnboardingFrame(2, nav, vm, footer = {
    Column(verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
        BlButton("Open Dashboard", Modifier.fillMaxWidth()) { vm.complete { nav.finishOnboarding(S006HomeDashboardDark) } }
        BlButton("Create First Project", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY) { nav.navigate(S005FirstProjectSetup) }
    }
}) {
    val c = BlTheme.colors
    Spacer(Modifier.height(BlSpace.lg))
    BlCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BlIcon("shield", size = 28.dp, tint = c.primary)
            Spacer(Modifier.width(BlSpace.md))
            BlText("Device-Only Architecture", BlTheme.type.titleMd, Modifier.weight(1f))
            Box(Modifier.clip(RoundedCornerShape(50)).background(c.surfaceElevated).padding(horizontal = 8.dp, vertical = 2.dp)) { BlText("SQLite", BlTheme.type.monoSm) }
        }
        listOf(
            "No account, phone, or OTP" to "Start recording immediately without sign-up.",
            "Works in airplane mode" to "All calculations, OCR, and reports run locally.",
            "Encrypted local backups" to "Export and restore your full ledger anytime.",
        ).forEach { (t, d) ->
            Row(verticalAlignment = Alignment.Top) {
                BlIcon("check_circle", size = 20.dp, tint = c.success, filled = true)
                Spacer(Modifier.width(BlSpace.md))
                Column { BlText(t, BlTheme.type.titleSm); BlText(d, BlTheme.type.bodySm, color = c.onSurfaceSecondary) }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
        BlText("Your construction records never leave your phone.", opening)
        BlText("Photos, payment screenshots, wages, and contracts stay private on your Android device.", BlTheme.type.bodyMd.copy(fontSize = 15.sp), color = c.onSurfaceSecondary)
    }
}

/** 005 — First project setup. Creates a real project; "Skip" opens the empty dashboard (007). */
@Composable
fun FirstProjectSetup(nav: NavController, vm: OnboardingViewModel = hiltViewModel()) {
    val f by vm.form.collectAsStateWithLifecycle()
    BlScreen(
        title = "First project setup", subtitle = "Stored locally on device", onBack = { nav.popBackStack() },
        actions = { BlText("Skip", BlTheme.type.labelLg, Modifier.heightIn(min = 48.dp).blClickable { vm.complete { nav.finishOnboarding(S007EmptyDashboard) } }.padding(8.dp), color = BlTheme.colors.onSurfaceSecondary) },
        bottomBar = { BlButton(if (f.saving) "Creating…" else "Create Project", Modifier.fillMaxWidth(), enabled = !f.saving) { vm.create { nav.finishOnboarding(S006HomeDashboardDark) } } },
    ) {
        BlTextField(f.name, { v -> vm.edit { it.copy(name = v, errors = it.errors - "name") } }, label = "Project name", required = true, placeholder = "e.g. Sharma Residence — G+1", error = f.errors["name"])
        BlTextField(f.location, { v -> vm.edit { it.copy(location = v) } }, label = "Location / Address", placeholder = "Plot, street, or city")
        Column(verticalArrangement = Arrangement.spacedBy(BlSpace.xs)) {
            com.buildledger.core.designsystem.component.BlFieldLabel("Construction type")
            BlSegmented(listOf(false to "New house", true to "Renovation"), f.renovation, { v -> vm.edit { it.copy(renovation = v) } }, height = 48.dp, accent = true)
        }
        BlTextField(f.budget, { v -> vm.edit { it.copy(budget = v, errors = it.errors - "budget") } }, label = "Estimated budget (₹)", placeholder = "4,50,000",
            style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal, leadingIcon = "currency_rupee", error = f.errors["budget"])
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlDateField(f.start, { d -> vm.edit { it.copy(start = d) } }, Modifier.weight(1f), label = "Start date", error = f.errors["start"])
            BlTextField(f.floors, { v -> vm.edit { it.copy(floors = v) } }, Modifier.weight(1f), label = "Floors", placeholder = "Ground + 1")
        }
    }
}

/**
 * Floors planned from the free-text "Floors" field: "G+1" / "Ground + 1" → 2 (ground plus n), "G+2 with shops" → 3,
 * a plain "2" → 2. Uses the first number after '+', else the first standalone number; clamped to 1..60, default 1.
 */
internal fun parseFloorsPlanned(text: String): Int {
    val plus = Regex("""\+\s*(\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()?.let { it + 1 }
    val n = plus ?: Regex("""\b(\d+)\b""").find(text)?.groupValues?.get(1)?.toIntOrNull()
    return (n ?: 1).coerceIn(1, 60)
}
