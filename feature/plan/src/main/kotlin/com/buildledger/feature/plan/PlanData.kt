package com.buildledger.feature.plan

import android.content.Context
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.PlanRepository
import com.buildledger.core.data.repo.PlanSnapshot
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlLoading
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.model.Money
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

data class PlanState(val loaded: Boolean = false, val plan: PlanSnapshot? = null)

/** Shared by all planning screens: the active project's plan, kept up to date, and what can be done with it. */
@HiltViewModel
class PlanViewModel @Inject constructor(@ApplicationContext private val context: Context, projects: ProjectRepository, val repo: PlanRepository, time: TimeSource) : ViewModel() {
    private val storing = Storing()
    val today: LocalDate = time.today()
    @OptIn(ExperimentalCoroutinesApi::class)
    val state = projects.observeActiveProject().map { it?.id }.flatMapLatest { id -> if (id == null) flowOf(PlanState(true)) else repo.observe(id).map { PlanState(true, it) } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlanState())
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    fun text(id: Int, vararg a: Any) = context.getString(id, *a)
    fun run(block: suspend () -> Unit) = viewModelScope.launch { block() }
    /** Errors by field; done only when it worked. */
    fun <T> save(errors: (Map<String, String>) -> Unit, done: (T) -> Unit, what: String = "save", block: suspend () -> Outcome<T>) = viewModelScope.launch { storing.once(what) {
        when (val r = block()) { is Outcome.Success -> { errors(emptyMap()); done(r.value) }; is Outcome.Invalid -> errors(r.errors); is Outcome.Failure -> messages.tryEmit(r.message) }
    } }
}

/** Frame of every planning screen: loading, no project, messages. */
@Composable
internal fun PlanScreen(title: String, nav: NavController, vm: PlanViewModel, subtitle: String? = null, wide: Boolean = false, content: @Composable (PlanSnapshot) -> Unit) {
    val s by vm.state.collectAsStateWithLifecycle(); val snack = remember { SnackbarHostState() }; LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    BlScreen(title, subtitle = subtitle ?: s.plan?.finance?.ledger?.project?.name, onBack = { nav.popBackStack() }, snackbar = snack, wide = wide) {
        when { !s.loaded -> BlLoading(""); s.plan == null || s.plan?.projectId == 0L -> BlEmptyState("home", stringResource(R.string.plan_no_project), stringResource(R.string.plan_no_project_body)); else -> content(s.plan!!) }
    }
}

internal fun money(v: String): Money? = if (v.isBlank()) Money.ZERO else Money.parse(v)
/** "8.5" becomes 850. */
internal fun basisPoints(v: String): Int? = v.trim().ifEmpty { "0" }.toBigDecimalOrNull()?.takeIf { it.stripTrailingZeros().scale() <= 2 && it.signum() >= 0 && it <= BigDecimal(100) }?.movePointRight(2)?.toInt()
internal fun percentText(bp: Int): String = BigDecimal(bp).movePointLeft(2).stripTrailingZeros().toPlainString()
