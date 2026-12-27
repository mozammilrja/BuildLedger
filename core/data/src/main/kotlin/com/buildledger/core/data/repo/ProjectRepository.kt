package com.buildledger.core.data.repo

import androidx.room.withTransaction
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.files.FileStore
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.dao.ProjectDao
import com.buildledger.core.database.entity.BudgetEntity
import com.buildledger.core.database.entity.BuildingEntity
import com.buildledger.core.database.entity.FloorEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.RoomEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkCategoryEntity
import com.buildledger.core.model.AuditAction
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.ProjectStatus
import com.buildledger.core.model.WorkAccountStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Built-in work categories (screen 027). Custom ones are added by the user (screen 028). */
val DEFAULT_CATEGORIES = listOf(
    WorkCategoryEntity(name = "Labour & Mistri", icon = "engineering", defaultPricing = PricingMethod.DAILY_WAGE, defaultUnit = "day", sortOrder = 0),
    WorkCategoryEntity(name = "Excavation", icon = "landscape", defaultPricing = PricingMethod.VOLUME, defaultUnit = "cu ft", sortOrder = 1),
    WorkCategoryEntity(name = "Foundation & RCC", icon = "foundation", defaultPricing = PricingMethod.VOLUME, defaultUnit = "cu ft", sortOrder = 2),
    WorkCategoryEntity(name = "Brickwork", icon = "grid_view", defaultPricing = PricingMethod.AREA, defaultUnit = "sq ft", sortOrder = 3),
    WorkCategoryEntity(name = "Plastering", icon = "format_paint", defaultPricing = PricingMethod.AREA, defaultUnit = "sq ft", sortOrder = 4),
    WorkCategoryEntity(name = "Steel & shuttering", icon = "construction", defaultPricing = PricingMethod.QUANTITY, defaultUnit = "kg", sortOrder = 5),
    WorkCategoryEntity(name = "Tiles & flooring", icon = "texture", defaultPricing = PricingMethod.AREA, defaultUnit = "sq ft", sortOrder = 6),
    WorkCategoryEntity(name = "Electrical", icon = "bolt", defaultPricing = PricingMethod.FIXED, defaultUnit = "point", sortOrder = 7),
    WorkCategoryEntity(name = "Plumbing", icon = "plumbing", defaultPricing = PricingMethod.FIXED, defaultUnit = "point", sortOrder = 8),
    WorkCategoryEntity(name = "Painting & putty", icon = "format_paint", defaultPricing = PricingMethod.AREA, defaultUnit = "sq ft", sortOrder = 9),
    WorkCategoryEntity(name = "Carpentry", icon = "carpenter", defaultPricing = PricingMethod.QUANTITY, defaultUnit = "cu ft", sortOrder = 10),
    WorkCategoryEntity(name = "Waterproofing", icon = "water_drop", defaultPricing = PricingMethod.AREA, defaultUnit = "sq ft", sortOrder = 11),
    WorkCategoryEntity(name = "Fabrication", icon = "handyman", defaultPricing = PricingMethod.QUANTITY, defaultUnit = "kg", sortOrder = 12),
    WorkCategoryEntity(name = "Transport", icon = "local_shipping", defaultPricing = PricingMethod.QUANTITY, defaultUnit = "trip", sortOrder = 13),
    WorkCategoryEntity(name = "Equipment rental", icon = "construction", defaultPricing = PricingMethod.HOURLY, defaultUnit = "hour", sortOrder = 14),
).map { it.copy(groupName = BuildLedgerDatabase.DEFAULT_CATEGORY_GROUPS.getValue(it.name)) }

@Singleton
class ProjectRepository @Inject constructor(
    private val db: BuildLedgerDatabase,
    private val dao: ProjectDao,
    private val prefs: UserPreferencesRepository,
    private val rec: Recorder,
    private val time: TimeSource,
    /** Optional only so tests can build the repository without file storage; Hilt always provides it. */
    private val files: FileStore? = null,
) {
    fun observeProjects() = dao.observeActive()
    fun observeArchived() = dao.observeArchived()
    fun observeProject(id: Long) = dao.observe(id)
    suspend fun project(id: Long) = dao.get(id)

    /** The project the user is working in; falls back to the most recent active project. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeActiveProject(): Flow<ProjectEntity?> =
        combine(prefs.preferences.map { it.activeProjectId }, dao.observeActive()) { id, list ->
            list.firstOrNull { it.id == id } ?: list.firstOrNull()
        }

    suspend fun setActive(id: Long) = prefs.setActiveProject(id)

    fun validateProject(name: String, budget: Long, start: Long?, end: Long?): Map<String, String> = buildMap {
        if (name.isBlank()) put("name", "Enter a project name")
        if (name.length > 80) put("name", "Keep the name under 80 characters")
        if (budget < 0) put("budget", "Budget can't be negative")
        if (start == null) put("start", "Choose a start date")
        if (start != null && end != null && end < start) put("end", "Target date must be after the start date")
    }

    suspend fun saveProject(p: ProjectEntity): Outcome<Long> {
        val errors = validateProject(p.name, p.budgetPaise, p.startEpochDay, p.targetEndEpochDay).toMutableMap()
        if (dao.countWithName(p.name.trim(), p.id) > 0) errors["name"] = "A project with this name already exists"
        if (errors.isNotEmpty()) return Outcome.Invalid(errors)
        val now = time.nowMillis()
        val id = db.withTransaction {
            val id = if (p.id == 0L) dao.insert(p.copy(name = p.name.trim(), createdAt = now, updatedAt = now))
            else { dao.update(p.copy(name = p.name.trim(), updatedAt = now)); p.id }
            rec.audit(id, Recorder.PROJECT, id, if (p.id == 0L) AuditAction.CREATE else AuditAction.UPDATE, "Project ${p.name.trim()} ${if (p.id == 0L) "created" else "updated"}")
            rec.index(Recorder.PROJECT, id, id, p.name, p.location, p.notes)
            id
        }
        if (p.id == 0L) prefs.setActiveProject(id)
        return Outcome.Success(id)
    }

    suspend fun archive(id: Long, archived: Boolean) {
        val p = dao.get(id) ?: return
        db.withTransaction {
            dao.update(p.copy(archivedAt = if (archived) time.nowMillis() else null,
                status = if (archived) ProjectStatus.ARCHIVED else ProjectStatus.IN_PROGRESS, updatedAt = time.nowMillis()))
            rec.audit(id, Recorder.PROJECT, id, if (archived) AuditAction.ARCHIVE else AuditAction.RESTORE, "Project ${p.name} ${if (archived) "archived" else "restored"}")
        }
    }

    /**
     * Permanently deletes a project and every record in it (screen 259). Cascades inside one transaction; the project's
     * stored files and thumbnails are deleted once the records are gone.
     */
    suspend fun deleteProject(id: Long) {
        val attachments = db.siteDao().allAttachments().filter { it.projectId == id }
        db.withTransaction {
            dao.deleteProjectCascade(id)
            rec.audit(null, Recorder.PROJECT, id, AuditAction.DELETE, "Project and all its records deleted")
        }
        attachments.forEach { files?.delete(it.relativePath, it.thumbnailPath) }
    }

    // Buildings / floors / rooms
    fun observeBuildings(projectId: Long) = dao.observeBuildings(projectId)
    fun observeBuilding(id: Long) = dao.observeBuilding(id)
    fun observeFloors(buildingId: Long) = dao.observeFloors(buildingId)
    fun observeProjectFloors(projectId: Long) = dao.observeProjectFloors(projectId)
    fun observeFloor(id: Long) = dao.observeFloor(id)
    fun observeRooms(floorId: Long) = dao.observeRooms(floorId)
    fun observeProjectRooms(projectId: Long) = dao.observeProjectRooms(projectId)
    fun observeRoom(id: Long) = dao.observeRoom(id)

    suspend fun saveBuilding(b: BuildingEntity): Outcome<Long> {
        if (b.name.isBlank()) return Outcome.Invalid("name", "Enter a building name")
        if (b.floorsPlanned !in 1..60) return Outcome.Invalid("floors", "Floors must be between 1 and 60")
        if ((b.widthFt?.signum() ?: 1) <= 0) return Outcome.Invalid("width", "Width must be greater than 0")
        if ((b.lengthFt?.signum() ?: 1) <= 0) return Outcome.Invalid("length", "Length must be greater than 0")
        return runCatching {
            db.withTransaction {
                val id = if (b.id == 0L) dao.insertBuilding(b.copy(name = b.name.trim(), createdAt = time.nowMillis())) else { dao.updateBuilding(b); b.id }
                rec.audit(b.projectId, Recorder.BUILDING, id, if (b.id == 0L) AuditAction.CREATE else AuditAction.UPDATE, "Building ${b.name}")
                rec.index(Recorder.BUILDING, id, b.projectId, b.name, b.buildingType)
                id
            }
        }.fold({ Outcome.Success(it) }, { Outcome.Invalid("name", "A building with this name already exists") })
    }

    suspend fun saveFloor(f: FloorEntity, projectId: Long): Outcome<Long> {
        if (f.name.isBlank()) return Outcome.Invalid("name", "Enter a floor name")
        if ((f.areaSqFt?.signum() ?: 0) < 0) return Outcome.Invalid("area", "Area can't be negative")
        return runCatching {
            db.withTransaction {
                val id = if (f.id == 0L) dao.insertFloor(f.copy(name = f.name.trim(), createdAt = time.nowMillis())) else { dao.updateFloor(f); f.id }
                rec.audit(projectId, Recorder.FLOOR, id, if (f.id == 0L) AuditAction.CREATE else AuditAction.UPDATE, "Floor ${f.name}")
                rec.index(Recorder.FLOOR, id, projectId, f.name)
                id
            }
        }.fold({ Outcome.Success(it) }, { Outcome.Invalid("name", "This building already has a floor with that name") })
    }

    suspend fun saveRoom(r: RoomEntity, projectId: Long): Outcome<Long> {
        if (r.name.isBlank()) return Outcome.Invalid("name", "Enter a room name")
        listOf("length" to r.lengthFt, "width" to r.widthFt, "height" to r.heightFt).forEach { (k, v) ->
            if (v != null && v.signum() <= 0) return Outcome.Invalid(k, "Must be greater than 0")
        }
        return runCatching {
            db.withTransaction {
                val id = if (r.id == 0L) dao.insertRoom(r.copy(name = r.name.trim(), createdAt = time.nowMillis())) else { dao.updateRoom(r); r.id }
                rec.audit(projectId, Recorder.ROOM, id, if (r.id == 0L) AuditAction.CREATE else AuditAction.UPDATE, "Room ${r.name}")
                rec.index(Recorder.ROOM, id, projectId, r.name, r.roomType)
                id
            }
        }.fold({ Outcome.Success(it) }, { Outcome.Invalid("name", "This floor already has a room with that name") })
    }

    suspend fun deleteRoom(r: RoomEntity) { dao.deleteRoom(r); rec.unindex(Recorder.ROOM, r.id) }

    suspend fun building(id: Long) = dao.building(id)
    suspend fun floor(id: Long) = dao.floor(id)
    suspend fun room(id: Long) = dao.room(id)
    fun observeProjectBuildings(projectId: Long) = dao.observeProjectBuildingEntities(projectId)

    // Categories & work accounts
    fun observeCategories() = dao.observeCategories()
    suspend fun ensureDefaultCategories() { if (dao.categoryCount() == 0) dao.insertCategories(DEFAULT_CATEGORIES) }

    suspend fun addCategory(name: String, icon: String, pricing: PricingMethod, unit: String, group: String = "Other work"): Outcome<Long> {
        if (name.isBlank()) return Outcome.Invalid("name", "Enter a category name")
        if (name.trim().length > 60) return Outcome.Invalid("name", "Keep the name under 60 characters")
        if (dao.countCategoryName(name.trim()) > 0) return Outcome.Invalid("name", "This category already exists")
        return Outcome.Success(dao.insertCategory(WorkCategoryEntity(name = name.trim(), icon = icon, defaultPricing = pricing, defaultUnit = unit, isCustom = true,
            sortOrder = 100, groupName = group)))
    }

    fun observeAccounts(projectId: Long) = dao.observeAccounts(projectId)
    fun observeAllAccounts() = dao.observeAllAccounts()
    fun observeAccount(id: Long) = dao.observeAccount(id)
    fun observeFloorAccounts(floorId: Long) = dao.observeFloorAccounts(floorId)
    fun observeArchivedAccounts(projectId: Long) = dao.observeArchivedAccounts(projectId)
    suspend fun account(id: Long) = dao.account(id)
    suspend fun category(id: Long) = dao.category(id)

    /** Only a category the user added: the built-in ones are the same on every phone. */
    suspend fun renameCategory(id: Long, name: String): Outcome<Long> {
        val c = dao.category(id)?.takeIf { it.isCustom } ?: return Outcome.Invalid("name", "This category can't be changed")
        if (name.isBlank()) return Outcome.Invalid("name", "Enter a category name")
        if (name.trim().length > 60) return Outcome.Invalid("name", "Keep the name under 60 characters")
        if (!name.trim().equals(c.name, ignoreCase = true) && dao.countCategoryName(name.trim()) > 0) return Outcome.Invalid("name", "This category already exists")
        dao.updateCategory(c.copy(name = name.trim())); return Outcome.Success(id)
    }

    /** Takes away a category the user added, as long as no work and no budget of any project is in it. */
    suspend fun removeCategory(id: Long): Outcome<Long> = db.withTransaction {
        val c = dao.category(id)
        when { c == null || !c.isCustom -> Outcome.Invalid("name", "This category can't be removed"); dao.categoryUses(id) > 0 -> Outcome.Invalid("name", "There is a work or a budget in this category, so it stays"); else -> { dao.deleteCategory(c); Outcome.Success(id) } }
    }

    /** Next free ledger code: A, B, ... Z, AA, AB ... */
    suspend fun nextAccountCode(projectId: Long): String {
        val used = dao.usedCodes(projectId).toSet()
        var n = 0
        while (true) {
            val code = codeFor(n++)
            if (code !in used) return code
        }
    }

    suspend fun saveAccount(a: WorkAccountEntity): Outcome<Long> {
        val e = buildMap {
            if (a.name.isBlank()) put("name", "Enter an account name")
            when (a.pricing) {
                PricingMethod.AREA, PricingMethod.VOLUME, PricingMethod.QUANTITY -> if (a.unitRatePaise <= 0) put("rate", "Enter the rate per ${a.pricing.unitHint}")
                PricingMethod.FIXED -> if (a.contractAmountPaise <= 0) put("amount", "Enter the contract amount")
                else -> Unit
            }
            if (a.progressPercent !in 0..100) put("progress", "Progress must be 0–100%")
        }
        if (e.isNotEmpty()) return Outcome.Invalid(e)
        val now = time.nowMillis()
        return runCatching {
            db.withTransaction {
                val id = if (a.id == 0L) dao.insertAccount(a.copy(name = a.name.trim(), createdAt = now, updatedAt = now))
                else { dao.updateAccount(a.copy(updatedAt = now)); a.id }
                rec.audit(a.projectId, Recorder.ACCOUNT, id, if (a.id == 0L) AuditAction.CREATE else AuditAction.UPDATE,
                    "Work account ${a.code} — ${a.name} ${if (a.id == 0L) "created" else "updated"}")
                rec.index(Recorder.ACCOUNT, id, a.projectId, "Account ${a.code} — ${a.name}", a.pricing.label, a.notes)
                id
            }
        }.fold({ Outcome.Success(it) }, { Outcome.Invalid("code", "Account code ${a.code} is already used in this project") })
    }

    suspend fun setAccountStatus(id: Long, status: WorkAccountStatus) {
        val a = dao.account(id) ?: return
        db.withTransaction {
            dao.updateAccount(a.copy(status = status, archivedAt = if (status == WorkAccountStatus.ARCHIVED) time.nowMillis() else null, updatedAt = time.nowMillis()))
            rec.audit(a.projectId, Recorder.ACCOUNT, id, if (status == WorkAccountStatus.ARCHIVED) AuditAction.ARCHIVE else AuditAction.UPDATE, "Account ${a.code} marked ${status.label.lowercase()}")
        }
    }

    fun observeBudgets(projectId: Long) = dao.observeBudgets(projectId)
    suspend fun setBudget(projectId: Long, categoryId: Long, amountPaise: Long) = dao.upsertBudget(BudgetEntity(projectId = projectId, categoryId = categoryId, amountPaise = amountPaise))

    fun observeProjectWithCounts(): Flow<List<ProjectEntity>> = dao.observeActive()
    fun none(): Flow<List<ProjectEntity>> = flowOf(emptyList())

    companion object {
        fun codeFor(n: Int): String = if (n < 26) ('A' + n).toString() else codeFor(n / 26 - 1) + ('A' + n % 26)
    }
}
