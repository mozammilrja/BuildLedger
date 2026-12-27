package com.buildledger.feature.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.VaultRepository
import com.buildledger.core.database.entity.AttachmentEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDivider
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlInfoNote
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.finance.ProjectSummary
import com.buildledger.core.model.AttachmentKind
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.ProjectStatus
import com.buildledger.core.navigation.S012CreateProject
import com.buildledger.core.navigation.S014ProjectOverview
import com.buildledger.core.navigation.S025ArchivedProjects
import com.buildledger.core.ui.LocalImage
import com.buildledger.core.ui.inr
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProjectCardState(val project: ProjectEntity, val summary: ProjectSummary, val cover: AttachmentEntity?)

@HiltViewModel
class ProjectListViewModel @Inject constructor(
    private val projects: ProjectRepository,
    private val finance: FinanceRepository,
    private val vault: VaultRepository,
) : ViewModel() {
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun cards(source: Flow<List<ProjectEntity>>, withCover: Boolean): Flow<List<ProjectCardState>?> = source.flatMapLatest { list ->
        if (list.isEmpty()) flowOf(emptyList())
        else combine(list.map { p ->
            val photos = if (withCover) vault.observeKind(p.id, AttachmentKind.PHOTO) else flowOf(emptyList())
            combine(finance.observeFinance(p.id), photos) { f, ph ->
                ProjectCardState(p, f.summary, ph.firstOrNull { it.id == p.coverAttachmentId } ?: ph.firstOrNull())
            }
        }) { it.toList() }
    }

    /** null while loading. */
    val active: StateFlow<List<ProjectCardState>?> = cards(projects.observeProjects(), withCover = true).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val archived: StateFlow<List<ProjectCardState>?> = cards(projects.observeArchived(), withCover = false).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun restore(id: Long) = viewModelScope.launch { projects.archive(id, archived = false) }

    /** Deletes the project, its records, and its stored photo/document files. */
    fun deletePermanently(id: Long) = viewModelScope.launch {
        vault.observeAttachments(id).first().forEach { vault.delete(it) }
        projects.deleteProject(id)
    }
}

private fun floorsLabel(p: ProjectEntity): String = when {
    p.floorsPlanned <= 0 -> p.projectType
    p.floorsPlanned == 1 -> "Ground floor"
    else -> "Ground + ${p.floorsPlanned - 1}"
}

/** 011 — All projects: active projects with live totals; link to 025 archived. */
@Composable
fun AllProjectsScreen(nav: NavController, vm: ProjectListViewModel = hiltViewModel()) {
    val active by vm.active.collectAsStateWithLifecycle()
    val archived by vm.archived.collectAsStateWithLifecycle()
    val list = active
    val archivedCount = archived?.size ?: 0
    BlListScreen(
        "Projects", loading = list == null,
        subtitle = "${list?.size ?: 0} active · $archivedCount archived",
        actions = { PillAction("New") { nav.navigate(S012CreateProject) } },
    ) {
        if (list != null && list.isEmpty()) item {
            BlEmptyState("architecture", "No active projects", "Create a house or renovation project to start tracking work, labour and payments.",
                primaryAction = "Create Project", onPrimary = { nav.navigate(S012CreateProject) })
        }
        items(list.orEmpty(), key = { it.project.id }) { card -> ProjectCard(card) { nav.navigate(S014ProjectOverview(card.project.id)) } }
        if (archivedCount > 0) item(key = "archived") {
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.lg, vertical = 0.dp)) {
                BlNavRow("Archived projects", icon = "inventory_2", subtitle = "Read-only local records", value = "$archivedCount") { nav.navigate(S025ArchivedProjects) }
            }
        }
    }
}

@Composable
private fun ProjectCard(card: ProjectCardState, onClick: () -> Unit) {
    val c = BlTheme.colors
    val p = card.project
    val s = card.summary
    BlCard(Modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(0.dp), verticalSpacing = 0.dp) {
        if (card.cover != null) LocalImage(card.cover.thumbnailPath ?: card.cover.relativePath, p.name, Modifier.fillMaxWidth().aspectRatio(2.8f))
        Column(Modifier.padding(BlSpace.lg), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    BlText(p.name, BlTheme.type.headlineSm, maxLines = 1)
                    BlText(listOf(p.location, floorsLabel(p)).filter { it.isNotBlank() }.joinToString(" · "), BlTheme.type.bodySm, color = c.onSurfaceSecondary, maxLines = 1)
                }
                Spacer(Modifier.width(BlSpace.sm))
                BlBadge(p.status.label, tone = p.status.tone())
            }
            BlDivider()
            if (s.totalCost.isZero && s.totalPaid.isZero) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BlText("Estimated budget", BlTheme.type.bodySm, Modifier.weight(1f).padding(end = BlSpace.sm), color = c.onSurfaceSecondary)
                    BlText(if (s.budget.isPositive) s.budget.inr() else "Not set", BlTheme.type.monoMd)
                }
            } else Row {
                listOf("Cost" to s.totalCost, "Paid" to s.totalPaid, "Dues" to s.grossDues).forEach { (label, value) ->
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText(label, BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                        BlText(value.inr(), BlTheme.type.monoSm, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** 025 — Archived projects: restore, or delete permanently after confirmation. */
@Composable
fun ArchivedProjectsScreen(nav: NavController, vm: ProjectListViewModel = hiltViewModel()) {
    val archived by vm.archived.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<ProjectEntity?>(null) }
    val c = BlTheme.colors
    BlListScreen("Archived projects", loading = archived == null, subtitle = "Read-only local records", onBack = { nav.popBackStack() }) {
        val list = archived
        if (list != null && list.isEmpty()) item {
            BlEmptyState("inventory_2", "No archived projects", "Archive a finished project from Edit project to keep its records here without cluttering your active list.")
        }
        items(list.orEmpty(), key = { it.project.id }) { card ->
            val p = card.project
            val s = card.summary
            BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(BlSpace.lg)) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f).padding(end = BlSpace.sm)) {
                        BlText(p.name, BlTheme.type.headlineSm, maxLines = 1)
                        BlText("Archived · ${p.archivedAt?.let { IndianFormat.dateTime(it).substringBefore(" ·") } ?: "—"}", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
                    }
                    BlBadge(ProjectStatus.ARCHIVED.label)
                }
                BlDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BlText("Total: ${s.totalCost.inr()} · Paid ${if (s.totalCost.isPositive) "${s.totalPaid.paise * 100 / s.totalCost.paise}%" else s.totalPaid.inr()}",
                        BlTheme.type.monoSm, Modifier.weight(1f), maxLines = 1)
                    LinkText("Delete", color = c.primary) { deleting = p }
                    Spacer(Modifier.width(BlSpace.md))
                    LinkText("Restore") { vm.restore(p.id) }
                }
                if (s.grossDues.isPositive || s.unverifiedOverpayment.isPositive)
                    BlText("Open balance: ${s.grossDues.inr()} due" + if (s.unverifiedOverpayment.isPositive) " · ${s.unverifiedOverpayment.inr()} unverified overpayment" else "",
                        BlTheme.type.bodySm, color = c.warning)
            }
        }
        if (!list.isNullOrEmpty()) item { BlInfoNote("Restoring brings the project back to your active list with all its records.", icon = "info") }
    }
    deleting?.let { p ->
        BlConfirmDialog(
            "Delete ${p.name} permanently?",
            "Every work account, attendance entry, payment, measurement, photo and document in this project will be removed from this device. This can't be undone.",
            "Delete",
            onConfirm = { vm.deletePermanently(p.id); deleting = null },
            onDismiss = { deleting = null },
        )
    }
}
