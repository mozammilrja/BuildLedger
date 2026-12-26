package com.buildledger.feature.plan

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.HouseRepository
import com.buildledger.core.data.repo.HouseSnapshot
import com.buildledger.core.data.repo.MaterialRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.SiteRepository
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlLoading
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.ui.Storing
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate
import javax.inject.Inject

data class HouseState(val loaded: Boolean = false, val house: HouseSnapshot? = null)

/** Quotations, estimate, rooms, quality, warranty, handover and formulas of the active project. */
@HiltViewModel
class HouseViewModel @Inject constructor(@ApplicationContext private val context: Context, projects: ProjectRepository, materials: MaterialRepository, site: SiteRepository, val repo: HouseRepository, time: TimeSource) : ViewModel() {
    private val storing = Storing()
    val today: LocalDate = time.today()
    @OptIn(ExperimentalCoroutinesApi::class)
    val state = projects.observeActiveProject().map { it?.id }.flatMapLatest { id -> if (id == null) flowOf(HouseState(true)) else repo.observe(id).map { HouseState(true, it) } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HouseState())
    val categories = projects.observeCategories().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val suppliers = materials.observeSuppliers().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    @OptIn(ExperimentalCoroutinesApi::class)
    val materialList = projects.observeActiveProject().flatMapLatest { p -> if (p == null) flowOf(emptyList()) else materials.observeMaterials(p.id) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    @OptIn(ExperimentalCoroutinesApi::class)
    val stages = projects.observeActiveProject().flatMapLatest { p -> if (p == null) flowOf(emptyList()) else site.observeProgress(p.id) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val formulas = repo.observeFormulas().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    fun text(id: Int, vararg a: Any) = context.getString(id, *a)
    fun run(block: suspend () -> Unit) = viewModelScope.launch { block() }
    fun <T> save(errors: (Map<String, String>) -> Unit, done: (T) -> Unit, block: suspend () -> Outcome<T>) = viewModelScope.launch { storing.once("save") {
        when (val r = block()) { is Outcome.Success -> { errors(emptyMap()); done(r.value) }; is Outcome.Invalid -> errors(r.errors); is Outcome.Failure -> messages.tryEmit(r.message) }
    } }
}

@Composable
internal fun HouseScreen(title: String, nav: NavController, vm: HouseViewModel, wide: Boolean = false, content: @Composable (HouseSnapshot) -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle(); val snack = remember { SnackbarHostState() }; LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    BlScreen(title, subtitle = s.house?.finance?.ledger?.project?.name, onBack = { nav.popBackStack() }, snackbar = snack, wide = wide) {
        when { !s.loaded -> BlLoading(""); s.house == null || s.house?.projectId == 0L -> BlEmptyState("home", stringResource(R.string.plan_no_project), stringResource(R.string.plan_no_project_body)); else -> content(s.house!!) }
    }
}

/** A line with an optional way to remove it. */
@Composable
internal fun Item(title: String, line: String?, open: (() -> Unit)? = null, remove: (() -> Unit)? = null) = BlCard(Modifier.fillMaxWidth(), onClick = open) {
    Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { BlText(title, BlTheme.type.titleMd); if (!line.isNullOrBlank()) BlText(line, BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary) }
        if (remove != null) BlIconButton("delete", stringResource(R.string.remove_item, title)) { remove() } }
}
@Composable internal fun Primary(text: Int, icon: String? = null, onClick: () -> Unit) = BlButton(stringResource(text), Modifier.fillMaxWidth(), icon = icon, onClick = onClick)
@Composable internal fun Second(text: Int, icon: String? = null, enabled: Boolean = true, onClick: () -> Unit) = BlButton(stringResource(text), Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = icon, enabled = enabled, onClick = onClick)
@Composable internal fun Quiet(text: Int, onClick: () -> Unit) = BlButton(stringResource(text), Modifier.fillMaxWidth(), style = BlButtonStyle.OUTLINED, onClick = onClick)
@Composable internal fun Field(label: Int, v: String, error: String? = null, number: Boolean = false, set: (String) -> Unit) = BlTextField(v, set, label = stringResource(label), error = error, keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text)
internal fun decimal(v: String): BigDecimal = v.replace(",", "").trim().toBigDecimalOrNull() ?: BigDecimal.ZERO
