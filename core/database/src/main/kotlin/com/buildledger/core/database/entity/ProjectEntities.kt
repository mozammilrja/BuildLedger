package com.buildledger.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.ForeignKey.Companion.NO_ACTION
import androidx.room.ForeignKey.Companion.SET_NULL
import androidx.room.Index
import androidx.room.PrimaryKey
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.ProjectStatus
import com.buildledger.core.model.WorkAccountStatus
import java.math.BigDecimal

/*
 * Conventions: money is Long paise, dates are LocalDate epoch days (Long), timestamps are epoch millis,
 * decimal quantities are BigDecimal (stored as exact text via Converters). Deleting a project cascades;
 * financial records use deferred NO ACTION keys, so an in-use worker, account or supplier cannot be deleted
 * on its own, while a whole-project cascade delete still succeeds at commit.
 */

@Entity(tableName = "projects", indices = [Index("status"), Index(value = ["name"], unique = true)])
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val location: String = "",
    val clientName: String = "",
    val projectType: String = "Residential",
    val startEpochDay: Long,
    val targetEndEpochDay: Long? = null,
    val budgetPaise: Long = 0,
    val builtUpAreaSqFt: BigDecimal? = null,
    val floorsPlanned: Int = 0,
    val status: ProjectStatus = ProjectStatus.IN_PROGRESS,
    val coverAttachmentId: Long? = null,
    val notes: String = "",
    val createdAt: Long,
    val updatedAt: Long,
    val archivedAt: Long? = null,
    /** Reserve on top of the budget, in hundredths of a percent (schema v10). */
    @androidx.room.ColumnInfo(defaultValue = "0") val contingencyBp: Int = 0,
)

@Entity(
    tableName = "buildings",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE)],
    indices = [Index("projectId"), Index(value = ["projectId", "name"], unique = true)],
)
data class BuildingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val name: String,
    val buildingType: String = "Main house",
    val floorsPlanned: Int = 1,
    val notes: String = "",
    val sortOrder: Int = 0,
    val createdAt: Long,
    /** Footprint in feet (screen 018); width × length is the default area of each floor. Added in schema v2. */
    val widthFt: BigDecimal? = null,
    val lengthFt: BigDecimal? = null,
)

@Entity(
    tableName = "floors",
    foreignKeys = [ForeignKey(BuildingEntity::class, ["id"], ["buildingId"], onDelete = CASCADE)],
    indices = [Index("buildingId"), Index(value = ["buildingId", "name"], unique = true)],
)
data class FloorEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val buildingId: Long,
    val name: String,
    val level: Int,
    val areaSqFt: BigDecimal? = null,
    val ceilingHeightFt: BigDecimal? = null,
    val notes: String = "",
    val createdAt: Long,
)

@Entity(
    tableName = "rooms",
    foreignKeys = [ForeignKey(FloorEntity::class, ["id"], ["floorId"], onDelete = CASCADE)],
    indices = [Index("floorId"), Index(value = ["floorId", "name"], unique = true)],
)
data class RoomEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val floorId: Long,
    val name: String,
    val roomType: String = "Bedroom",
    val lengthFt: BigDecimal? = null,
    val widthFt: BigDecimal? = null,
    val heightFt: BigDecimal? = null,
    val notes: String = "",
    val createdAt: Long,
)

@Entity(tableName = "work_categories", indices = [Index(value = ["name"], unique = true)])
data class WorkCategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val icon: String,
    val defaultPricing: PricingMethod,
    val defaultUnit: String = "",
    val isCustom: Boolean = false,
    val sortOrder: Int = 0,
    /** Section on the category grid (screen 027) and parent group of custom categories (screen 028). Added in schema v2. */
    @ColumnInfo(defaultValue = "Other work") val groupName: String = "Other work",
)

@Entity(
    tableName = "work_accounts",
    foreignKeys = [
        ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE),
        ForeignKey(WorkCategoryEntity::class, ["id"], ["categoryId"], onDelete = NO_ACTION, deferred = true),
        ForeignKey(BuildingEntity::class, ["id"], ["buildingId"], onDelete = SET_NULL),
        ForeignKey(FloorEntity::class, ["id"], ["floorId"], onDelete = SET_NULL),
        ForeignKey(ContractorEntity::class, ["id"], ["contractorId"], onDelete = SET_NULL),
    ],
    indices = [Index("projectId"), Index("categoryId"), Index("buildingId"), Index("floorId"), Index("contractorId"), Index("status"),
        Index(value = ["projectId", "code"], unique = true)],
)
data class WorkAccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val categoryId: Long,
    /** Short ledger code shown in the design ("A", "B", "C", "D"). Unique per project. */
    val code: String,
    val name: String,
    val pricing: PricingMethod,
    /** Rate per unit for area/volume/quantity pricing, in paise. */
    val unitRatePaise: Long = 0,
    val unit: String = "",
    /** Agreed amount for fixed contracts, in paise. */
    val contractAmountPaise: Long = 0,
    /** Expected quantity at creation; the authoritative measured quantity comes from measurements. */
    val estimatedQuantity: BigDecimal? = null,
    val buildingId: Long? = null,
    val floorId: Long? = null,
    val scopeLabel: String = "",
    val contractorId: Long? = null,
    val status: WorkAccountStatus = WorkAccountStatus.ACTIVE,
    val progressPercent: Int = 0,
    val startEpochDay: Long? = null,
    val endEpochDay: Long? = null,
    val notes: String = "",
    val createdAt: Long,
    val updatedAt: Long,
    val archivedAt: Long? = null,
)

@Entity(
    tableName = "budgets",
    foreignKeys = [
        ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE),
        ForeignKey(WorkCategoryEntity::class, ["id"], ["categoryId"], onDelete = CASCADE),
    ],
    indices = [Index(value = ["projectId", "categoryId"], unique = true), Index("categoryId")],
)
data class BudgetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val categoryId: Long,
    val amountPaise: Long,
)
