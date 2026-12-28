package com.buildledger.feature.vault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.VaultRepository
import com.buildledger.core.database.entity.AttachmentEntity
import com.buildledger.core.database.entity.DocumentEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.designsystem.BlRadius
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlMessages
import com.buildledger.core.designsystem.component.BadgeTone
import com.buildledger.core.designsystem.component.BlBadge
import com.buildledger.core.designsystem.component.BlBottomSheet
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlDateField
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlListCard
import com.buildledger.core.designsystem.component.BlListScreen
import com.buildledger.core.designsystem.component.BlNavRow
import com.buildledger.core.designsystem.component.BlOverline
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlSwitchRow
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.FieldStyle
import com.buildledger.core.model.AttachmentKind
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.Money
import com.buildledger.core.model.OwnerType
import com.buildledger.core.navigation.S207SitePhotosGallery
import com.buildledger.core.navigation.S208PhotoDetailViewer
import com.buildledger.core.navigation.S209TagSaveSitePhoto
import com.buildledger.core.navigation.S210BeforeAfterComparison
import com.buildledger.core.navigation.S211BillsReceiptsVault
import com.buildledger.core.navigation.S212BillDocumentDetail
import com.buildledger.core.security.SecureFiles
import com.buildledger.core.navigation.S213AttachBillOrPdf
import com.buildledger.core.navigation.S214ArchitecturalDrawings
import com.buildledger.core.navigation.S215OfflineDrawingViewer
import com.buildledger.core.navigation.S216SignedAgreementsVault
import com.buildledger.core.navigation.S218ExportDocumentSheet
import com.buildledger.core.navigation.S219DeleteDocumentDialog
import com.buildledger.core.navigation.S222OfflineBillOcrScanner
import com.buildledger.core.ui.LocalImage
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.rememberOpen
import com.buildledger.core.ui.shareFile
import com.buildledger.core.ui.viewFile
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

data class VaultState(
    val loaded: Boolean = false,
    val project: ProjectEntity? = null,
    val attachments: List<AttachmentEntity> = emptyList(),
    val documents: List<DocumentEntity> = emptyList(),
    val accounts: List<WorkAccountEntity> = emptyList(),
) {
    fun of(vararg kinds: AttachmentKind) = attachments.filter { it.kind in kinds }
    val photos get() = of(AttachmentKind.PHOTO)
    val bills get() = of(AttachmentKind.BILL, AttachmentKind.RECEIPT)
    val drawings get() = of(AttachmentKind.DRAWING)
    val agreements get() = of(AttachmentKind.AGREEMENT)
    fun attachment(id: Long) = attachments.firstOrNull { it.id == id }
    fun doc(attachmentId: Long) = documents.firstOrNull { it.attachmentId == attachmentId }
    fun account(id: Long?) = accounts.firstOrNull { it.id == id }
}

/** Day an attachment was taken / added. */
internal fun AttachmentEntity.day(): LocalDate = Instant.ofEpochMilli(takenAt ?: createdAt).atZone(ZoneId.systemDefault()).toLocalDate()
internal fun AttachmentEntity.isImage() = mimeType.startsWith("image/")
internal fun AttachmentEntity.isPdf() = mimeType == "application/pdf"

/** Back-stack keys: vault filter (217 → 207) and the attachment to export (→ 218). */
const val VAULT_FILTER = "vault.filter"
const val EXPORT_ATTACHMENT = "vault.export"

@HiltViewModel
class VaultViewModel @Inject constructor(
    private val projects: ProjectRepository,
    private val vault: VaultRepository,
    private val time: TimeSource,
) : ViewModel() {
    private val storing = Storing()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val today: LocalDate get() = time.today()

    @OptIn(ExperimentalCoroutinesApi::class)
    val state = projects.observeActiveProject().flatMapLatest { p ->
        if (p == null) flowOf(VaultState(loaded = true))
        else combine(vault.observeAttachments(p.id), vault.observeDocuments(p.id), projects.observeAccounts(p.id)) { a, d, acc ->
            VaultState(true, p, a.sortedByDescending { it.takenAt ?: it.createdAt }, d, acc)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VaultState())

    fun file(a: AttachmentEntity): File = vault.file(a)

    /**
     * 213: copy a picked photo/PDF into private storage and record its document details. The same file (same SHA-256) is
     * stored once per project: if it already has document details it is opened instead of duplicated; otherwise the
     * existing attachment takes the chosen type and link and gets these details.
     */
    fun attach(uri: Uri, kind: AttachmentKind, doc: DocumentEntity, owner: Pair<OwnerType, Long>?, done: (Long, AttachmentKind) -> Unit) = viewModelScope.launch { storing.once("$uri") {
        val pid = state.value.project?.id ?: return@launch run { messages.tryEmit("Create a project first") }
        when (val r = vault.importUri(uri, pid, kind, doc.title.trim(), owner)) {
            is Outcome.Success -> {
                val id = r.value
                val existing = vault.observeAttachment(id).first()
                val existingDoc = vault.observeDocumentFor(id).first()
                if (existingDoc != null) {
                    // Stay on this screen so the message is seen; nothing is duplicated or overwritten.
                    messages.tryEmit("This file is already in the vault as \"${existingDoc.title}\" (${(existing?.kind ?: kind).label}). Nothing was changed.")
                    return@launch
                }
                if (existing != null && (existing.kind != kind || (owner != null && (existing.ownerType != owner.first || existing.ownerId != owner.second)))) {
                    vault.update(existing.copy(kind = kind, ownerType = owner?.first ?: existing.ownerType, ownerId = owner?.second ?: existing.ownerId,
                        caption = existing.caption.ifBlank { doc.title.trim() }))
                }
                when (val d = vault.saveDocument(doc.copy(attachmentId = id, projectId = pid, title = doc.title.trim()))) {
                    is Outcome.Success -> done(id, kind)
                    is Outcome.Invalid -> messages.tryEmit(d.errors.values.first())
                    is Outcome.Failure -> messages.tryEmit(d.message)
                }
            }
            is Outcome.Invalid -> messages.tryEmit(r.errors.values.first())
            is Outcome.Failure -> messages.tryEmit(r.message)
        }
    } }

    fun saveDocument(d: DocumentEntity, done: () -> Unit) = viewModelScope.launch { storing.once("saveDocument") {
        when (val r = vault.saveDocument(d)) { is Outcome.Success -> done(); is Outcome.Invalid -> messages.tryEmit(r.errors.values.first()); is Outcome.Failure -> messages.tryEmit(r.message) }
    } }

    fun setGroup(ids: List<Long>, group: String, done: () -> Unit) = viewModelScope.launch {
        ids.mapNotNull { state.value.attachment(it) }.forEach { vault.update(it.copy(comparisonGroup = group.trim())) }; done()
    }

    fun delete(a: AttachmentEntity, then: () -> Unit) = viewModelScope.launch { vault.delete(a); then() }

    /**
     * 218: writes the attachment as a PDF to a user-chosen location. PDFs are copied; images become one A4 page (595×842 pt),
     * decoded bounded to ~2000 px with their EXIF rotation and scaled to fit the page. A failed export removes the partial file.
     */
    fun exportPdf(context: Context, a: AttachmentEntity, target: Uri) = viewModelScope.launch {
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openOutputStream(target, "wt")?.use { out ->
                    if (a.isPdf()) vault.open(a).use { it.copyTo(out) }
                    else {
                        val bmp = com.buildledger.core.reporting.ReportExporter.loadPhoto(2000) { vault.open(a) } ?: error("Not an image")
                        val doc = PdfDocument()
                        try {
                            val pageW = 595; val pageH = 842; val margin = 24f
                            val scale = minOf((pageW - 2 * margin) / bmp.width, (pageH - 2 * margin) / bmp.height)
                            val w = bmp.width * scale; val h = bmp.height * scale
                            val left = (pageW - w) / 2f; val top = (pageH - h) / 2f
                            val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create())
                            page.canvas.drawBitmap(bmp, null, android.graphics.RectF(left, top, left + w, top + h), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                            doc.finishPage(page); doc.writeTo(out)
                        } finally { doc.close(); bmp.recycle() }
                    }
                } ?: error("Can't write there")
            }.onFailure { runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, target) } }.isSuccess
        }
        messages.tryEmit(if (ok) "Saved as PDF" else "Couldn't save the PDF")
    }
}

@Composable
private fun Messages(vm: VaultViewModel, snack: SnackbarHostState) { BlMessages(vm.messages, snack) }

/** Opens 212 for bills / agreements, 215 for drawings, 208 for photos. */
internal fun openAttachment(nav: NavController, a: AttachmentEntity) = when (a.kind) {
    AttachmentKind.PHOTO -> nav.navigate(S208PhotoDetailViewer(a.id))
    AttachmentKind.DRAWING -> nav.navigate(S215OfflineDrawingViewer(a.id))
    else -> nav.navigate(S212BillDocumentDetail(a.id))
}

// ---------------------------------------------------------------------------------------------------------------------
// 206 — Vault hub, 220 — empty

@Composable
fun VaultHubScreen(nav: NavController, vm: VaultViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    if (s.loaded && s.attachments.isEmpty()) { VaultEmptyScreen(nav); return }
    BlScreen("Photos & vault", loading = !s.loaded, subtitle = "Offline on-device storage", onBack = { nav.popBackStack() },
        actions = { BlIconButton("photo_camera", "Add site photo", primary = true) { nav.navigate(S209TagSaveSitePhoto) } }) {
        val recent = s.photos.take(2)
        if (recent.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            recent.forEach { p ->
                BlCard(Modifier.weight(1f), onClick = { nav.navigate(S208PhotoDetailViewer(p.id)) }, padding = PaddingValues(0.dp), verticalSpacing = 0.dp) {
                    LocalImage(p.thumbnailPath ?: p.relativePath, p.caption, Modifier.fillMaxWidth().aspectRatio(1.2f))
                    Column(Modifier.padding(BlSpace.sm)) {
                        BlText(p.caption.ifBlank { p.tags.split(',').first().ifBlank { "Site photo" } }, BlTheme.type.labelLg, maxLines = 1)
                        BlText(IndianFormat.date(p.day()), BlTheme.type.monoSm, color = BlTheme.colors.onSurfaceSecondary)
                    }
                }
            }
            if (recent.size == 1) androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
        }
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = BlSpace.md, vertical = 0.dp), verticalSpacing = 0.dp) {
            BlNavRow("All Site Photos (${s.photos.size})") { nav.navigate(S207SitePhotosGallery) }
            BlNavRow("Bills, Invoices & Challans (${s.bills.size})") { nav.navigate(S211BillsReceiptsVault) }
            BlNavRow("Architectural & Structural Plans (${s.drawings.size})") { nav.navigate(S214ArchitecturalDrawings) }
            BlNavRow("Signed Agreements (${s.agreements.size})") { nav.navigate(S216SignedAgreementsVault) }
            BlNavRow("Before & After Comparisons") { nav.navigate(S210BeforeAfterComparison) }
        }
        val bytes = s.attachments.sumOf { it.sizeBytes }
        BlText("${s.attachments.size} files • ${IndianFormat.quantity(java.math.BigDecimal(bytes).divide(java.math.BigDecimal(1_048_576), 1, java.math.RoundingMode.HALF_UP))} MB stored only on this phone (included in encrypted backups).",
            BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceMuted)
    }
}

@Composable
fun VaultEmptyScreen(nav: NavController) = BlScreen("Photos & vault", subtitle = "0 files", onBack = { nav.popBackStack() }) {
    BlEmptyState("folder_open", "Vault is empty", "Store site photos, bills, and floor plans completely offline.",
        primaryAction = "Add First Photo", onPrimary = { nav.navigate(S209TagSaveSitePhoto) }, secondaryAction = "Attach bill or PDF", onSecondary = { nav.navigate(S213AttachBillOrPdf) })
}

// ---------------------------------------------------------------------------------------------------------------------
// 210 — Before & after

@Composable
fun BeforeAfterScreen(nav: NavController, vm: VaultViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val groups = s.photos.filter { it.comparisonGroup.isNotBlank() }.groupBy { it.comparisonGroup }.filterValues { it.size >= 2 }
    var group by rememberSaveable { mutableStateOf("") }
    val current = groups[group] ?: groups.values.firstOrNull()
    var creating by rememberSaveable { mutableStateOf(false) }
    val c = BlTheme.colors
    BlScreen("Before & after", subtitle = current?.first()?.comparisonGroup ?: "Same spot, two dates", onBack = { nav.popBackStack() },
        actions = { BlIconButton("add", "New comparison") { creating = true } }) {
        if (groups.size > 1) BlDropdown(groups.keys.toList(), current?.first()?.comparisonGroup, { it }, { group = it }, fieldLabel = "Comparison")
        if (current == null) {
            BlEmptyState("compare", "No comparisons yet", if (s.photos.size < 2) "Take at least two photos of the same spot on different days." else "Pick a before and an after photo of the same spot.",
                primaryAction = if (s.photos.size >= 2) "New comparison" else "Add photo", onPrimary = { if (s.photos.size >= 2) creating = true else nav.navigate(S209TagSaveSitePhoto) })
        } else {
            val sorted = current.sortedBy { it.takenAt ?: it.createdAt }
            listOf("Before" to sorted.first(), "After" to sorted.last()).forEach { (label, p) ->
                BlCard(Modifier.fillMaxWidth(), onClick = { nav.navigate(S208PhotoDetailViewer(p.id)) }, padding = PaddingValues(0.dp), verticalSpacing = 0.dp) {
                    LocalImage(p.relativePath, "$label photo", Modifier.fillMaxWidth().height(220.dp))
                    BlText("${label.uppercase()} • ${IndianFormat.date(p.day())}${p.tags.split(',').firstOrNull()?.ifBlank { null }?.let { " ($it)" } ?: ""}",
                        BlTheme.type.monoSm, Modifier.padding(BlSpace.md), color = c.onSurfaceSecondary)
                }
            }
        }
    }
    if (creating) {
        var name by rememberSaveable { mutableStateOf("") }
        var before by rememberOpen(s.photos) { it.id }
        var after by rememberOpen(s.photos) { it.id }
        // What is missing is said at the field itself: a message at the bottom of the screen would lie behind this sheet.
        var tried by rememberSaveable { mutableStateOf(false) }
        fun label(p: AttachmentEntity) = "${IndianFormat.date(p.day())} • ${p.caption.ifBlank { p.tags.ifBlank { "Photo #${p.id}" } }}"
        BlBottomSheet("New comparison", onDismiss = { creating = false }) {
            Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
                BlTextField(name, { name = it }, label = "Spot", required = true, placeholder = "e.g. Living Hall West Wall", error = if (tried && name.isBlank()) "Name the spot" else null)
                BlDropdown(s.photos, before, ::label, { before = it }, fieldLabel = "Before photo", placeholder = "Choose photo", required = true, error = if (tried && before == null) "Choose a photo" else null)
                BlDropdown(s.photos.filter { it.id != before?.id }, after, ::label, { after = it }, fieldLabel = "After photo", placeholder = "Choose photo", required = true, error = if (tried && after == null) "Choose a photo" else null)
                BlButton("Save comparison", Modifier.fillMaxWidth()) {
                    if (name.isBlank() || before == null || after == null) tried = true
                    else vm.setGroup(listOf(before!!.id, after!!.id), name) { group = name.trim(); creating = false }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 211 — Bills, 214 — drawings, 216 — agreements

@Composable
private fun DocumentList(nav: NavController, title: String, subtitle: String, list: List<AttachmentEntity>, s: VaultState, empty: Pair<String, String>,
                         addKind: AttachmentKind, trailing: (AttachmentEntity, DocumentEntity?) -> String?, sub: (AttachmentEntity, DocumentEntity?) -> String) {
    BlListScreen(title, loading = !s.loaded, subtitle = subtitle, onBack = { nav.popBackStack() },
        actions = { BlIconButton("add", "Attach", primary = true) { nav.currentBackStackEntry?.savedStateHandle?.set(ATTACH_KIND, addKind.name); nav.navigate(S213AttachBillOrPdf) } }) {
        if (s.loaded && list.isEmpty()) item {
            BlEmptyState(empty.first, "Nothing saved yet", empty.second, primaryAction = "Attach file", onPrimary = {
                nav.currentBackStackEntry?.savedStateHandle?.set(ATTACH_KIND, addKind.name); nav.navigate(S213AttachBillOrPdf)
            })
        }
        items(list, key = { it.id }) { a ->
            val d = s.doc(a.id)
            BlListCard(listOfNotNull(d?.documentNumber?.ifBlank { null }, d?.title ?: a.caption.ifBlank { a.originalName }).joinToString(" • "), subtitle = sub(a, d),
                leadingIcon = if (a.isPdf()) "picture_as_pdf" else "image", trailing = trailing(a, d), onClick = { openAttachment(nav, a) })
        }
    }
}

@Composable
fun BillsVaultScreen(nav: NavController, vm: VaultViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    DocumentList(nav, "Bills & receipts", "${s.bills.size} saved document${if (s.bills.size == 1) "" else "s"}", s.bills, s,
        "receipt_long" to "Attach supplier bills, challans and receipts as photos or PDFs. They stay on this phone.", AttachmentKind.BILL,
        trailing = { _, d -> d?.amountPaise?.let { Money(it).let(IndianFormat::rupees) } },
        sub = { a, d -> listOfNotNull(IndianFormat.date(d?.epochDay?.let(LocalDate::ofEpochDay) ?: a.day()), d?.partyName?.ifBlank { null }, if (d?.signed == true) "Verified" else null).joinToString(" • ") })
}

@Composable
fun DrawingsScreen(nav: NavController, vm: VaultViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    DocumentList(nav, "Drawings & plans", "${s.drawings.size} file${if (s.drawings.size == 1) "" else "s"} cached offline", s.drawings, s,
        "architecture" to "Keep floor plans and structural drawings (PDF or photo) available on site without network.", AttachmentKind.DRAWING,
        trailing = { _, _ -> null },
        sub = { _, d -> listOfNotNull(d?.revision?.ifBlank { null }?.let { "Rev $it" }, d?.notes?.ifBlank { null }).joinToString(" • ").ifBlank { "Tap to view offline" } })
}

@Composable
fun AgreementsScreen(nav: NavController, vm: VaultViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    DocumentList(nav, "Signed agreements", "${s.agreements.size} contract${if (s.agreements.size == 1) "" else "s"}", s.agreements, s,
        "handshake" to "Store signed contractor agreements and rate letters with their amount and date.", AttachmentKind.AGREEMENT,
        trailing = { _, d -> if (d?.signed == true) "Signed" else "Unsigned" },
        sub = { a, d -> listOfNotNull(s.account(if (a.ownerType == OwnerType.WORK_ACCOUNT) a.ownerId else null)?.let { "Account ${it.code}" },
            d?.amountPaise?.let { IndianFormat.rupees(Money(it)) }, d?.epochDay?.let { "Signed ${IndianFormat.date(LocalDate.ofEpochDay(it))}" }).joinToString(" • ").ifBlank { a.originalName } })
}

// ---------------------------------------------------------------------------------------------------------------------
// 212 — Document detail

@Composable
fun DocumentDetailScreen(nav: NavController, attachmentId: Long, vm: VaultViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    val context = LocalContext.current
    val a = s.attachment(attachmentId)
    val d = s.doc(attachmentId)
    var editing by rememberSaveable { mutableStateOf(false) }
    val c = BlTheme.colors
    BlScreen(d?.documentNumber?.ifBlank { null } ?: d?.title ?: a?.caption?.ifBlank { null } ?: "Document", loading = !s.loaded, subtitle = d?.partyName?.ifBlank { null } ?: a?.kind?.label,
        onBack = { nav.popBackStack() }, snackbar = snack, actions = {
            if (a != null) {
                BlIconButton("share", "Export or share") { nav.currentBackStackEntry?.savedStateHandle?.set(EXPORT_ATTACHMENT, a.id); nav.navigate(S218ExportDocumentSheet) }
                BlIconButton("delete", "Remove document") { nav.navigate(S219DeleteDocumentDialog(a.id)) }
            }
        }) {
        if (a == null) { if (s.loaded) BlEmptyState("search_off", "Document not found", ""); return@BlScreen }
        BlCard(Modifier.fillMaxWidth(), onClick = { editing = true }) {
            BlOverline(if (d?.signed == true) (if (a.kind == AttachmentKind.AGREEMENT) "Signed agreement amount" else "Verified invoice amount") else "Document amount")
            BlText(d?.amountPaise?.let { IndianFormat.rupees(Money(it)) } ?: "—", BlTheme.type.displayLgMobile)
            BlText(listOfNotNull(d?.title, d?.epochDay?.let { IndianFormat.date(LocalDate.ofEpochDay(it)) }, d?.notes?.ifBlank { null }).joinToString(" • "),
                BlTheme.type.monoSm, color = c.onSurfaceSecondary)
            BlText("Tap to edit details", BlTheme.type.bodySm, color = c.onSurfaceMuted)
        }
        if (a.isImage()) BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp), onClick = { nav.navigate(S215OfflineDrawingViewer(a.id)) }) {
            LocalImage(a.relativePath, a.caption, Modifier.fillMaxWidth().height(360.dp).clip(RoundedCornerShape(BlRadius.md)), contentScale = ContentScale.Fit)
        } else BlButton("Open PDF", Modifier.fillMaxWidth(), style = BlButtonStyle.SECONDARY, icon = "picture_as_pdf") { nav.navigate(S215OfflineDrawingViewer(a.id)) }
        BlCard(Modifier.fillMaxWidth(), verticalSpacing = 2.dp) {
            BlKeyValue("Type", a.kind.label, mono = false)
            s.account(if (a.ownerType == OwnerType.WORK_ACCOUNT) a.ownerId else null)?.let { BlKeyValue("Linked to", "Account ${it.code} — ${it.name}", mono = false) }
            a.ownerType?.takeIf { it != OwnerType.WORK_ACCOUNT }?.let { BlKeyValue("Linked to", "${it.name.lowercase().replace('_', ' ')} #${a.ownerId}", mono = false) }
            BlKeyValue("File", "${a.originalName} • ${a.sizeBytes / 1024} KB", mono = false)
            BlKeyValue("Stored", "On this device only", mono = false)
        }
        BlText("Saving a bill here doesn't record a purchase or payment. Record those in Materials or Ledger so totals stay correct.", BlTheme.type.bodySm, color = c.onSurfaceSecondary)
    }
    if (editing && a != null) DocumentSheet(a, d, s, vm) { editing = false }
}

@Composable
private fun DocumentSheet(a: AttachmentEntity, d: DocumentEntity?, s: VaultState, vm: VaultViewModel, onDone: () -> Unit) {
    var title by rememberSaveable { mutableStateOf(d?.title ?: a.caption) }
    var number by rememberSaveable { mutableStateOf(d?.documentNumber ?: "") }
    var party by rememberSaveable { mutableStateOf(d?.partyName ?: "") }
    var amount by rememberSaveable { mutableStateOf(d?.amountPaise?.let { java.math.BigDecimal.valueOf(it, 2).stripTrailingZeros().toPlainString() } ?: "") }
    var date by rememberSaveable { mutableStateOf(d?.epochDay?.let(LocalDate::ofEpochDay) ?: a.day()) }
    var revision by rememberSaveable { mutableStateOf(d?.revision ?: "") }
    var signed by rememberSaveable { mutableStateOf(d?.signed ?: false) }
    var notes by rememberSaveable { mutableStateOf(d?.notes ?: "") }
    // Said in the sheet: a message at the bottom of the screen would lie behind it.
    var problem by rememberSaveable { mutableStateOf<String?>(null) }
    BlBottomSheet("Document details", onDismiss = onDone) {
        Column(Modifier.padding(horizontal = BlSpace.page), verticalArrangement = Arrangement.spacedBy(BlSpace.md)) {
            DocumentFields(a.kind, title, { title = it }, number, { number = it }, party, { party = it }, amount, { amount = it }, date, { date = it }, revision, { revision = it }, signed, { signed = it }, notes, { notes = it })
            problem?.let { BlText(it, BlTheme.type.bodySm, color = BlTheme.colors.error) }
            BlButton("Save details", Modifier.fillMaxWidth()) {
                val m = if (amount.isBlank()) null else Money.parse(amount)
                problem = null; if (amount.isNotBlank() && m == null) problem = "Enter a valid amount"
                else vm.saveDocument((d ?: DocumentEntity(attachmentId = a.id, projectId = a.projectId ?: s.project?.id ?: 0, title = "", createdAt = 0)).copy(title = title.trim(),
                    documentNumber = number.trim(), partyName = party.trim(), amountPaise = m?.paise, epochDay = date.toEpochDay(), revision = revision.trim(), signed = signed, notes = notes.trim()), onDone)
            }
        }
    }
}

@Composable
private fun DocumentFields(
    kind: AttachmentKind, title: String, onTitle: (String) -> Unit, number: String, onNumber: (String) -> Unit, party: String, onParty: (String) -> Unit,
    amount: String, onAmount: (String) -> Unit, date: LocalDate, onDate: (LocalDate) -> Unit, revision: String, onRevision: (String) -> Unit,
    signed: Boolean, onSigned: (Boolean) -> Unit, notes: String, onNotes: (String) -> Unit,
) {
    BlTextField(title, onTitle, label = "Title", required = true, placeholder = when (kind) { AttachmentKind.DRAWING -> "Ground Floor Plan"; AttachmentKind.AGREEMENT -> "Plastering rate agreement"; else -> "UltraTech Cement bill" })
    Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
        BlTextField(number, onNumber, Modifier.weight(1f), label = if (kind == AttachmentKind.DRAWING) "Drawing no." else "Bill / doc no.", placeholder = if (kind == AttachmentKind.DRAWING) "A-101" else "INV-408")
        if (kind == AttachmentKind.DRAWING) BlTextField(revision, onRevision, Modifier.weight(1f), label = "Revision", placeholder = "3")
        else BlTextField(amount, onAmount, Modifier.weight(1f), label = "Amount (₹)", style = FieldStyle.MONO, keyboardType = KeyboardType.Decimal)
    }
    if (kind != AttachmentKind.DRAWING) BlTextField(party, onParty, label = if (kind == AttachmentKind.AGREEMENT) "Contractor / party" else "Supplier / party", placeholder = "Gupta Building Materials")
    BlDateField(date, onDate, label = if (kind == AttachmentKind.AGREEMENT) "Signed on" else "Date")
    if (kind != AttachmentKind.DRAWING) BlSwitchRow(if (kind == AttachmentKind.AGREEMENT) "Signed by both parties" else "Verified against delivery", signed, onSigned)
    BlTextField(notes, onNotes, label = "Notes", placeholder = if (kind == AttachmentKind.DRAWING) "e.g. 1,239 sq ft built-up" else "e.g. 145 bags @ ₹390")
}

// ---------------------------------------------------------------------------------------------------------------------
// 213 — Attach bill or PDF

/** Back-stack key: which kind of document the list that opened 213 holds. */
const val ATTACH_KIND = "vault.attachKind"

@Composable
fun AttachDocumentScreen(nav: NavController, vm: VaultViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    val preset = nav.previousBackStackEntry?.savedStateHandle?.get<String>(ATTACH_KIND)?.let { runCatching { AttachmentKind.valueOf(it) }.getOrNull() }
    var kind by rememberSaveable { mutableStateOf(preset ?: AttachmentKind.BILL) }
    var uri by rememberSaveable { mutableStateOf<String?>(null) }
    var title by rememberSaveable { mutableStateOf("") }; var number by rememberSaveable { mutableStateOf("") }; var party by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("") }; var revision by rememberSaveable { mutableStateOf("") }; var signed by rememberSaveable { mutableStateOf(false) }
    var notes by rememberSaveable { mutableStateOf("") }; var date by rememberSaveable { mutableStateOf(vm.today) }
    var account by rememberSaveable { mutableStateOf<Long?>(null) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) { uri = u.toString(); if (title.isBlank()) title = u.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.').orEmpty() }
    }
    BlScreen("Attach bill", subtitle = "Offline storage", onBack = { nav.popBackStack() }, snackbar = snack, bottomBar = {
        BlButton("Save to Vault", Modifier.weight(1f), enabled = uri != null) {
            val m = if (amount.isBlank()) null else Money.parse(amount)
            if (amount.isNotBlank() && m == null) { vm.messages.tryEmit("Enter a valid amount"); return@BlButton }
            vm.attach(Uri.parse(uri), kind, DocumentEntity(attachmentId = 0, projectId = 0, title = title, documentNumber = number.trim(), partyName = party.trim(), amountPaise = m?.paise,
                epochDay = date.toEpochDay(), revision = revision.trim(), signed = signed, notes = notes.trim(), createdAt = 0), account?.let { OwnerType.WORK_ACCOUNT to it }) { id, savedKind ->
                nav.popBackStack()
                nav.navigate(when (savedKind) { AttachmentKind.DRAWING -> S215OfflineDrawingViewer(id); AttachmentKind.PHOTO -> S208PhotoDetailViewer(id); else -> S212BillDocumentDetail(id) })
            }
        }
    }) {
        BlCard(Modifier.fillMaxWidth(), onClick = { picker.launch(arrayOf("image/*", "application/pdf")) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                com.buildledger.core.designsystem.component.BlIcon("upload_file", size = 28.dp)
                Column(Modifier.weight(1f).padding(start = BlSpace.md)) {
                    BlText(if (uri == null) "Pick Photo or PDF from Device" else "File chosen", BlTheme.type.titleMd)
                    BlText(uri?.let { Uri.parse(it).lastPathSegment ?: it } ?: "Copied into BuildLedger's private storage", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary, maxLines = 1)
                }
            }
        }
        BlCard(Modifier.fillMaxWidth(), onClick = {
            // The OCR scanner (222) reads amounts and dates from a bill photo; until it is installed in this build, say so.
            runCatching { nav.navigate(S222OfflineBillOcrScanner) }.onFailure { vm.messages.tryEmit("Offline OCR scanning isn't available in this build yet") }
        }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BlText("Scan & Auto-Read with Offline OCR", BlTheme.type.titleMd, Modifier.weight(1f))
                com.buildledger.core.designsystem.component.BlIcon("document_scanner", size = 24.dp)
            }
        }
        BlDropdown(listOf(AttachmentKind.BILL, AttachmentKind.RECEIPT, AttachmentKind.DRAWING, AttachmentKind.AGREEMENT, AttachmentKind.DOCUMENT), kind, { it.label }, { kind = it }, fieldLabel = "Document type")
        DocumentFields(kind, title, { title = it }, number, { number = it }, party, { party = it }, amount, { amount = it }, date, { date = it }, revision, { revision = it }, signed, { signed = it }, notes, { notes = it })
        BlDropdown(listOf<Long?>(null) + s.accounts.map { it.id }, account, { id -> s.account(id)?.let { "Account ${it.code} — ${it.name}" } ?: "Not linked" }, { account = it }, fieldLabel = "Link to work account")
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 215 — Offline viewer (images and PDFs, pinch to zoom)

@Composable
fun DocumentViewerScreen(nav: NavController, attachmentId: Long, vm: VaultViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val a = s.attachment(attachmentId)
    val d = s.doc(attachmentId)
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val transform = rememberTransformableState { zoom, pan, _ -> scale = (scale * zoom).coerceIn(1f, 6f); offset = if (scale == 1f) androidx.compose.ui.geometry.Offset.Zero else offset + pan }
    val context = LocalContext.current
    BlScreen(listOfNotNull(d?.documentNumber?.ifBlank { null }, d?.title ?: a?.caption?.ifBlank { null }).joinToString(" ").ifBlank { "Document" }, loading = !s.loaded,
        subtitle = listOfNotNull(d?.revision?.ifBlank { null }?.let { "Rev $it" }, "100% Offline").joinToString(" • "), onBack = { nav.popBackStack() }, scrollable = false,
        actions = {
            if (a != null) {
                BlIconButton("open_in_new", "Open in another app") { if (!viewFile(context, vm.file(a), a.mimeType)) vm.messages.tryEmit("No app on this phone can open ${a.mimeType}") }
                BlIconButton("share", "Export or share") { nav.currentBackStackEntry?.savedStateHandle?.set(EXPORT_ATTACHMENT, a.id); nav.navigate(S218ExportDocumentSheet) }
            }
        }) {
        if (a == null) { if (s.loaded) BlEmptyState("search_off", "File not found", ""); return@BlScreen }
        val file = vm.file(a)
        // Page count only; each page is rendered when it scrolls into view and recycled when it leaves.
        val pageCount by produceState<Int?>(null, a.id) { value = withContext(Dispatchers.IO) { if (a.isPdf()) pdfPageCount(context, file) else 1 } }
        val count = pageCount
        when {
            count == null -> BlText("Rendering…", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
            count <= 0 -> BlEmptyState("error", "Can't display this file", "It may be damaged or password-protected. Try opening it in another app.")
            else -> androidx.compose.foundation.lazy.LazyColumn(
                Modifier.fillMaxSize().clip(RoundedCornerShape(BlRadius.md))
                    .transformable(transform, canPan = { scale > 1f })
                    .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
                verticalArrangement = Arrangement.spacedBy(BlSpace.sm),
            ) {
                items(count, key = { it }) { i -> ViewerPage(file, a, i) }
            }
        }
    }
}

private const val PAGE_WIDTH_PX = 1080

/** One page (or the image) as a bitmap, rendered off the main thread and recycled when it leaves the screen. */
@Composable
private fun ViewerPage(file: File, a: AttachmentEntity, index: Int) {
    var bmp by remember(file, index) { mutableStateOf<Bitmap?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    var failed by remember(file, index) { mutableStateOf(false) }
    LaunchedEffect(file, index) {
        val b = withContext(Dispatchers.IO) { renderPage(context, file, a, index) }
        if (b == null) failed = true else bmp = b
    }
    androidx.compose.runtime.DisposableEffect(file, index) { onDispose { bmp?.recycle(); bmp = null } }
    val b = bmp
    when {
        b != null && !b.isRecycled -> Image(b.asImageBitmap(), contentDescription = "Page ${index + 1}",
            Modifier.fillMaxWidth().aspectRatio(b.width.toFloat() / b.height), contentScale = ContentScale.Fit)
        failed -> BlText("Page ${index + 1} couldn't be displayed", BlTheme.type.bodySm, Modifier.padding(BlSpace.md), color = BlTheme.colors.primary)
        else -> BlText("Rendering page ${index + 1}…", BlTheme.type.bodySm, Modifier.padding(BlSpace.md), color = BlTheme.colors.onSurfaceSecondary)
    }
}

private fun pdfPageCount(context: Context, file: File): Int = runCatching {
    SecureFiles.get(context).descriptor(context, file).use { fd -> PdfRenderer(fd).use { it.pageCount } }
}.getOrDefault(0)

/** Renders one PDF page (or the image) at about screen width, offline. Null if the file can't be read. */
private fun renderPage(context: Context, file: File, a: AttachmentEntity, index: Int): Bitmap? = runCatching {
    if (!a.isPdf()) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        fun open() = SecureFiles.get(context).open(file)
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 2 * PAGE_WIDTH_PX) sample *= 2
        return@runCatching open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
    }
    // A renderer per page: PdfRenderer allows one open page at a time and isn't thread-safe.
    SecureFiles.get(context).descriptor(context, file).use { fd ->
        PdfRenderer(fd).use { r ->
            r.openPage(index).use { p ->
                val w = PAGE_WIDTH_PX; val h = (w.toFloat() * p.height / p.width).toInt().coerceIn(1, 4 * PAGE_WIDTH_PX)
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b -> b.eraseColor(android.graphics.Color.WHITE); p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
            }
        }
    }
}.getOrNull()

// ---------------------------------------------------------------------------------------------------------------------
// 218 — Export sheet, 219 — delete

@Composable
fun ExportDocumentScreen(nav: NavController, vm: VaultViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }; Messages(vm, snack)
    val context = LocalContext.current
    val id = nav.previousBackStackEntry?.savedStateHandle?.get<Long>(EXPORT_ATTACHMENT) ?: 0L
    val a = s.attachment(id)
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri -> if (uri != null && a != null) vm.exportPdf(context, a, uri) }
    BlScreen("Export document", loading = !s.loaded, subtitle = "Offline share", onBack = { nav.popBackStack() }, snackbar = snack) {
        if (a == null) { if (s.loaded) BlEmptyState("search_off", "Choose a document first", "Open a bill, drawing or photo and use its share button."); return@BlScreen }
        BlText(s.doc(a.id)?.title ?: a.caption.ifBlank { a.originalName }, BlTheme.type.titleMd)
        BlCard(Modifier.fillMaxWidth(), onClick = { saver.launch("${(s.doc(a.id)?.title ?: a.caption.ifBlank { "document" }).replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifBlank { "document" }}.pdf") }) {
            Row(verticalAlignment = Alignment.CenterVertically) { BlText("Save as PDF on Device", BlTheme.type.titleMd, Modifier.weight(1f)); com.buildledger.core.designsystem.component.BlIcon("picture_as_pdf", size = 24.dp) }
            BlText("You choose the folder (Downloads, SD card…). Nothing is uploaded.", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
        }
        BlCard(Modifier.fillMaxWidth(), onClick = { shareFile(context, vm.file(a), a.mimeType, "Share document") }) {
            Row(verticalAlignment = Alignment.CenterVertically) { BlText("Share via Android Intent", BlTheme.type.titleMd, Modifier.weight(1f)); com.buildledger.core.designsystem.component.BlIcon("share", size = 24.dp) }
            BlText("Hands the file to an app you pick (WhatsApp, email, Files).", BlTheme.type.bodySm, color = BlTheme.colors.onSurfaceSecondary)
        }
    }
}

@Composable
fun DeleteDocumentScreen(nav: NavController, attachmentId: Long, vm: VaultViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val a = s.attachment(attachmentId)
    BlScreen("Remove document", loading = !s.loaded, subtitle = "Confirmation", onBack = { nav.popBackStack() }) {
        if (a == null) { if (s.loaded) BlEmptyState("search_off", "Already removed", ""); return@BlScreen }
        BlCard(Modifier.fillMaxWidth()) {
            BlText("Delete this ${if (a.kind == AttachmentKind.PHOTO) "site photo" else a.kind.label.lowercase()}?", BlTheme.type.headlineSm)
            BlText("This removes the local copy from BuildLedger. Payments, purchases and other records it was attached to stay unchanged.", BlTheme.type.bodyMd, color = BlTheme.colors.onSurfaceSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                BlButton("Cancel", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { nav.popBackStack() }
                BlButton("Delete", Modifier.weight(1f), style = BlButtonStyle.DANGER) {
                    vm.delete(a) { nav.popBackStack(); nav.popBackStack() } // the dialog and the detail it came from
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 217 — Filter vault (stage tag and date range), applied by 207

data class VaultFilter(val stage: String = "", val from: Long? = null, val to: Long? = null) {
    val active: Boolean get() = stage.isNotBlank() || from != null || to != null
    fun encode() = "$stage|${from ?: ""}|${to ?: ""}"
    fun matches(a: AttachmentEntity): Boolean {
        val day = a.day().toEpochDay()
        return (stage.isBlank() || a.tags.split(',').any { it.trim().equals(stage, true) } || a.caption.contains(stage, true)) &&
            (from == null || day >= from) && (to == null || day <= to)
    }
    companion object {
        fun decode(s: String?): VaultFilter = s?.split("|")?.let { p -> VaultFilter(p.getOrNull(0).orEmpty(), p.getOrNull(1)?.toLongOrNull(), p.getOrNull(2)?.toLongOrNull()) } ?: VaultFilter()
    }
}

@Composable
fun VaultFilterScreen(nav: NavController, vm: VaultViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val prev = nav.previousBackStackEntry?.savedStateHandle
    val cur = VaultFilter.decode(prev?.get<String>(VAULT_FILTER))
    var stage by rememberSaveable { mutableStateOf(cur.stage) }
    var from by rememberSaveable { mutableStateOf(cur.from?.let(LocalDate::ofEpochDay)) }
    var to by rememberSaveable { mutableStateOf(cur.to?.let(LocalDate::ofEpochDay)) }
    val stages = (PHOTO_STAGES + s.photos.flatMap { it.tags.split(',') }.map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("Account ") }).distinct()
    BlScreen("Filter vault", subtitle = "By stage & date", onBack = { nav.popBackStack() }, bottomBar = {
        BlButton("Reset", Modifier.weight(1f), style = BlButtonStyle.SECONDARY) { prev?.set(VAULT_FILTER, ""); nav.popBackStack() }
        BlButton("Apply", Modifier.weight(1.4f)) { prev?.set(VAULT_FILTER, VaultFilter(stage, from?.toEpochDay(), to?.toEpochDay()).let { if (it.active) it.encode() else "" }); nav.popBackStack() }
    }) {
        BlDropdown(listOf("") + stages, stage, { it.ifBlank { "All Stages" } }, { stage = it }, fieldLabel = "Construction Stage")
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlDateField(from, { from = it }, Modifier.weight(1f), label = "From", maxDate = vm.today)
            BlDateField(to, { to = it }, Modifier.weight(1f), label = "To", maxDate = vm.today)
        }
        if (from != null || to != null) BlButton("Clear dates", Modifier.fillMaxWidth(), style = BlButtonStyle.GHOST) { from = null; to = null }
    }
}
