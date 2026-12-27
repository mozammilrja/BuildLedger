package com.buildledger.feature.vault

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import androidx.navigation.toRoute
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.VaultRepository
import com.buildledger.core.database.entity.AttachmentEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.designsystem.BlRadius
import com.buildledger.core.designsystem.BlSpace
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlButton
import com.buildledger.core.designsystem.component.BlButtonStyle
import com.buildledger.core.designsystem.component.BlCard
import com.buildledger.core.designsystem.component.BlConfirmDialog
import com.buildledger.core.designsystem.component.BlDropdown
import com.buildledger.core.designsystem.component.BlEmptyState
import com.buildledger.core.designsystem.component.BlIconButton
import com.buildledger.core.designsystem.component.BlKeyValue
import com.buildledger.core.designsystem.component.BlScreen
import com.buildledger.core.designsystem.component.BlText
import com.buildledger.core.designsystem.component.BlTextField
import com.buildledger.core.designsystem.component.BlTopBar
import com.buildledger.core.model.AttachmentKind
import com.buildledger.core.model.IndianFormat
import com.buildledger.core.model.OwnerType
import com.buildledger.core.navigation.S207SitePhotosGallery
import com.buildledger.core.navigation.S208PhotoDetailViewer
import com.buildledger.core.navigation.S209TagSaveSitePhoto
import com.buildledger.core.navigation.S217FilterPhotosDocs
import com.buildledger.core.ui.CameraCapture
import com.buildledger.core.ui.LocalImage
import com.buildledger.core.ui.Storing
import com.buildledger.core.ui.shareFile
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import javax.inject.Inject

@HiltViewModel
class PhotosViewModel @Inject constructor(
    handle: SavedStateHandle,
    private val projects: ProjectRepository,
    private val vault: VaultRepository,
    private val time: TimeSource,
) : ViewModel() {
    private val storing = Storing()
    val today: LocalDate = time.today()
    /** Shared tag filter (set from 217). Empty = all. */
    val tagFilter = MutableStateFlow("")

    @OptIn(ExperimentalCoroutinesApi::class)
    val photos = combine(projects.observeActiveProject().flatMapLatest { p -> if (p == null) flowOf(emptyList()) else vault.observeKind(p.id, AttachmentKind.PHOTO) }, tagFilter) { list, tag ->
        if (tag.isBlank()) list else list.filter { it.tags.contains(tag, ignoreCase = true) || it.caption.contains(tag, ignoreCase = true) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null as List<AttachmentEntity>?)

    @OptIn(ExperimentalCoroutinesApi::class)
    val accounts = projects.observeActiveProject().flatMapLatest { p -> if (p == null) flowOf(emptyList()) else projects.observeAccounts(p.id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList<WorkAccountEntity>())

    private val detailId = runCatching { handle.toRoute<S208PhotoDetailViewer>().attachmentId }.getOrDefault(0L)
    /** True once the 208 photo lookup has answered (so "not found" can be told apart from "still loading"). */
    val detailLoaded = kotlinx.coroutines.flow.MutableStateFlow(false)
    val detail = (if (detailId > 0) vault.observeAttachment(detailId) else flowOf(null))
        .onEach { detailLoaded.value = true }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun file(a: AttachmentEntity): File = vault.file(a)

    fun save(file: File?, uri: Uri?, caption: String, account: WorkAccountEntity?, stage: String, onDone: (Outcome<Long>) -> Unit) = viewModelScope.launch { storing.once("$file $uri") {
        val p = projects.observeActiveProject().first() ?: return@launch onDone(Outcome.Failure("Create a project first"))
        val tags = listOfNotNull(stage.takeIf { it.isNotBlank() }, account?.let { "Account ${it.code}" }).joinToString(",")
        val owner = account?.let { OwnerType.WORK_ACCOUNT to it.id }
        val r = when {
            file != null -> vault.importFile(file, file.name, "image/jpeg", p.id, AttachmentKind.PHOTO, caption.trim(), owner, tags).also { file.delete() }
            uri != null -> vault.importUri(uri, p.id, AttachmentKind.PHOTO, caption.trim(), owner, tags)
            else -> Outcome.Invalid("photo", "Take or choose a photo first")
        }
        onDone(r)
    } }

    fun delete(a: AttachmentEntity, then: () -> Unit) = viewModelScope.launch { vault.delete(a); then() }
}

/** 207 — Site photos gallery (2-column grid, newest first). */
@Composable
fun SitePhotosGallery(nav: NavController, vm: PhotosViewModel = hiltViewModel()) {
    val read by vm.photos.collectAsStateWithLifecycle(); val all = read.orEmpty()
    // 217 writes the filter to this entry's saved state.
    val entryHandle = (androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner.current as? androidx.navigation.NavBackStackEntry)?.savedStateHandle
    val filterText by (entryHandle?.getStateFlow(VAULT_FILTER, "") ?: kotlinx.coroutines.flow.MutableStateFlow("")).collectAsStateWithLifecycle()
    val filter = VaultFilter.decode(filterText)
    val photos = all.filter(filter::matches)
    val c = BlTheme.colors
    Column(Modifier.fillMaxSize().padding(0.dp)) {
        BlScreen("Site photos", subtitle = "${photos.size} photo${if (photos.size == 1) "" else "s"}${if (filter.active) " • filtered" else ""}", onBack = { nav.popBackStack() }, scrollable = false, loading = read == null, outline = com.buildledger.core.designsystem.component.BlOutline.PICTURE,
            contentPadding = PaddingValues(0.dp),
            actions = {
                BlIconButton("tune", "Filter photos") { nav.navigate(S217FilterPhotosDocs) }
                BlIconButton("add_a_photo", "Add photo", primary = true) { nav.navigate(S209TagSaveSitePhoto) }
            }) {
            if (photos.isEmpty()) Box(Modifier.padding(BlSpace.page)) {
                BlEmptyState("photo_library", "No site photos yet", "Capture progress, defects and deliveries. Photos are stored only on this phone.",
                    primaryAction = "Add photo", onPrimary = { nav.navigate(S209TagSaveSitePhoto) })
            } else LazyVerticalGrid(GridCells.Fixed(if (com.buildledger.core.designsystem.component.BlWindow.twoPanes) 4 else 2), Modifier.fillMaxSize(), contentPadding = PaddingValues(BlSpace.page),
                horizontalArrangement = Arrangement.spacedBy(BlSpace.sm), verticalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
                items(photos, key = { it.id }) { p ->
                    BlCard(onClick = { nav.navigate(S208PhotoDetailViewer(p.id)) }, padding = PaddingValues(0.dp), verticalSpacing = 0.dp) {
                        LocalImage(p.thumbnailPath ?: p.relativePath, p.caption, Modifier.fillMaxWidth().aspectRatio(1f))
                        BlText("${p.tags.split(',').firstOrNull()?.takeIf { it.isNotBlank() } ?: p.caption.ifBlank { "Photo" }} • ${IndianFormat.date(java.time.Instant.ofEpochMilli(p.takenAt ?: p.createdAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate()).take(5)}",
                            BlTheme.type.labelMd, Modifier.padding(BlSpace.sm), color = c.onSurfaceSecondary, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** 208 — Full-screen photo detail with linked work, share and delete (219). */
@Composable
fun PhotoDetailViewer(nav: NavController, vm: PhotosViewModel = hiltViewModel()) {
    val a by vm.detail.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val loaded by vm.detailLoaded.collectAsStateWithLifecycle()
    val p = a ?: run {
        BlScreen("Site photo", subtitle = if (loaded) "Not found" else null, onBack = { nav.popBackStack() }, loading = !loaded, outline = com.buildledger.core.designsystem.component.BlOutline.PICTURE) {
            BlEmptyState("search_off", "Photo not found", "It may have been deleted from this device.")
        }
        return
    }
    val linked = accounts.firstOrNull { p.ownerType == OwnerType.WORK_ACCOUNT && it.id == p.ownerId }
    BlScreen(p.caption.ifBlank { "Site photo" }, subtitle = listOfNotNull(IndianFormat.dateTime(p.takenAt ?: p.createdAt).substringBefore(" ·"), linked?.let { "Account ${it.code}" }).joinToString(" • "),
        onBack = { nav.popBackStack() },
        actions = {
            BlIconButton("share", "Share photo") { shareFile(context, vm.file(p), p.mimeType) }
            BlIconButton("delete", "Delete photo") { confirm = true }
        }) {
        LocalImage(p.relativePath, p.caption, Modifier.fillMaxWidth().clip(RoundedCornerShape(BlRadius.md)).height(420.dp), contentScale = ContentScale.Fit)
        BlCard(Modifier.fillMaxWidth()) {
            BlText("Linked work", BlTheme.type.titleSm, color = BlTheme.colors.onSurfaceSecondary)
            BlText(linked?.let { "Account ${it.code} — ${it.name}" } ?: "Not linked", BlTheme.type.titleMd)
            BlKeyValue("Tags", p.tags.ifBlank { "—" }, mono = false)
            BlKeyValue("Size", "${p.width ?: "?"} × ${p.height ?: "?"} · ${p.sizeBytes / 1024} KB")
            BlKeyValue("Stored", "On this device only", mono = false)
        }
    }
    if (confirm) BlConfirmDialog("Delete this photo?", "The photo file and its record will be removed from this device. This can't be undone.", "Delete",
        onConfirm = { confirm = false; vm.delete(p) { nav.popBackStack() } }, onDismiss = { confirm = false })
}

internal val PHOTO_STAGES = listOf("Excavation", "Foundation", "Brickwork", "Plastering", "Slab", "Electrical", "Plumbing", "Flooring & Tiles", "Painting", "Delivery", "Defect", "Elevation", "Other")

/** 209 — Capture (CameraX) or pick (Photo Picker), tag with stage/work, and save offline. */
@Composable
fun TagSaveSitePhoto(nav: NavController, vm: PhotosViewModel = hiltViewModel()) {
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    var file by rememberSaveable { mutableStateOf<File?>(null) }
    var uri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var camera by remember { mutableStateOf(false) }
    var caption by rememberSaveable { mutableStateOf("") }
    var stage by rememberSaveable { mutableStateOf("") }
    var accountId by rememberSaveable { mutableStateOf<Long?>(null) }; val account = accounts.firstOrNull { it.id == accountId }
    var error by remember { mutableStateOf<String?>(null) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let { u -> uri = u; file = null; camera = false } }
    if (camera) {
        Column(Modifier.fillMaxSize()) {
            BlTopBar("Take photo", onBack = { camera = false })
            CameraCapture(Modifier.fillMaxSize(), onCaptured = { f -> file = f; uri = null; camera = false }, onError = { error = it; camera = false })
        }
        return
    }
    BlScreen("Save site photo", subtitle = "Auto-stamped ${IndianFormat.date(vm.today)}", onBack = { nav.popBackStack() }, snackbar = snack,
        bottomBar = {
            BlButton("Save Photo Offline", Modifier.fillMaxWidth(), enabled = file != null || uri != null) {
                vm.save(file, uri, caption, account, stage) { r ->
                    when (r) {
                        is Outcome.Success -> nav.navigate(S208PhotoDetailViewer(r.value)) { popUpTo<S209TagSaveSitePhoto> { inclusive = true } }
                        is Outcome.Invalid -> error = r.errors.values.first()
                        is Outcome.Failure -> error = r.message
                    }
                }
            }
        }) {
        val preview = file?.path ?: uri?.toString()
        BlCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
            if (preview != null) coil3.compose.AsyncImage(model = file ?: uri, contentDescription = "Selected photo", contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(260.dp))
            else BlEmptyState("photo_camera", "Offline Camera Ready", "Take a photo with the in-app camera or choose one from your gallery.")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(BlSpace.sm)) {
            BlButton("Camera", Modifier.weight(1f), icon = "photo_camera", style = BlButtonStyle.SECONDARY) { camera = true }
            BlButton("Gallery", Modifier.weight(1f), icon = "photo_library", style = BlButtonStyle.SECONDARY) {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        }
        BlDropdown(PHOTO_STAGES, stage.ifBlank { null }, { it }, { stage = it }, fieldLabel = "Stage Tag", placeholder = "Choose stage")
        BlDropdown(listOf<WorkAccountEntity?>(null) + accounts, account, { it?.let { a -> "Account ${a.code} — ${a.name}" } ?: "Not linked" }, { accountId = it?.id },
            fieldLabel = "Link to work account", placeholder = "Not linked")
        BlTextField(caption, { caption = it }, label = "Caption", placeholder = "e.g. Ground floor plaster, north wall")
        error?.let { BlText(it, BlTheme.type.bodySm, color = BlTheme.colors.error) }
    }
}
