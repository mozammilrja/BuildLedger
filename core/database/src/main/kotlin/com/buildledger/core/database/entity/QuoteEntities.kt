package com.buildledger.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.ForeignKey.Companion.SET_NULL
import androidx.room.Index
import androidx.room.PrimaryKey
import com.buildledger.core.model.EstimateType
import com.buildledger.core.model.InspectionResult
import com.buildledger.core.model.OwnerType
import com.buildledger.core.model.QuotationStatus
import com.buildledger.core.model.RoomItemKind
import java.math.BigDecimal

// Schema v11: quotations, estimate (BOQ), room planning, quality, warranty, maintenance, handover, own formulas.

/** An offer. It is no cost: only accepting it creates a work account or an order, once ([resultType], [resultId]). Offers with the same [subject] are compared. */
@Entity(
    tableName = "quotations",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE), ForeignKey(ContractorEntity::class, ["id"], ["contractorId"], onDelete = SET_NULL), ForeignKey(SupplierEntity::class, ["id"], ["supplierId"], onDelete = SET_NULL)],
    indices = [Index("projectId", "subject"), Index("contractorId"), Index("supplierId")],
)
data class QuotationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val projectId: Long, val subject: String, val partyName: String, val contractorId: Long? = null, val supplierId: Long? = null, val reference: String = "",
    val epochDay: Long, val validUntilEpochDay: Long? = null, val status: QuotationStatus = QuotationStatus.OPEN, val discountPaise: Long = 0, val transportPaise: Long = 0, val taxBp: Int = 0, val notes: String = "",
    val resultType: OwnerType? = null, val resultId: Long? = null, val createdAt: Long, val updatedAt: Long,
)

@Entity(tableName = "quotation_items", foreignKeys = [ForeignKey(QuotationEntity::class, ["id"], ["quotationId"], onDelete = CASCADE)], indices = [Index("quotationId")])
data class QuotationItemEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val quotationId: Long, val description: String, val quantity: BigDecimal, val unit: String, val ratePaise: Long, val sortOrder: Int = 0)

/** One line of the estimate (bill of quantities). A plan: it changes no cost. [materialId] / [workAccountId] say where the real quantity is recorded. */
@Entity(
    tableName = "estimate_items",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE), ForeignKey(WorkProgressEntity::class, ["id"], ["stageId"], onDelete = SET_NULL), ForeignKey(RoomEntity::class, ["id"], ["roomId"], onDelete = SET_NULL),
        ForeignKey(MaterialEntity::class, ["id"], ["materialId"], onDelete = SET_NULL), ForeignKey(WorkAccountEntity::class, ["id"], ["workAccountId"], onDelete = SET_NULL)],
    indices = [Index("projectId"), Index("stageId"), Index("roomId"), Index("materialId"), Index("workAccountId")],
)
data class EstimateItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val projectId: Long, val stageId: Long? = null, val roomId: Long? = null, val materialId: Long? = null, val workAccountId: Long? = null,
    val kind: EstimateType, val description: String, val quantity: BigDecimal, val unit: String, val ratePaise: Long = 0, val notes: String = "", val sortOrder: Int = 0, val createdAt: Long, val updatedAt: Long,
)

@Entity(tableName = "room_openings", foreignKeys = [ForeignKey(RoomEntity::class, ["id"], ["roomId"], onDelete = CASCADE)], indices = [Index("roomId")])
data class RoomOpeningEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val roomId: Long, val isDoor: Boolean, val name: String, val widthFt: BigDecimal, val heightFt: BigDecimal, val count: Int = 1, val createdAt: Long)

/** What a room should get: finishes, switches, water points, furniture, fittings. */
@Entity(tableName = "room_items", foreignKeys = [ForeignKey(RoomEntity::class, ["id"], ["roomId"], onDelete = CASCADE)], indices = [Index("roomId")])
data class RoomItemEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val roomId: Long, val kind: RoomItemKind, val name: String, val place: String = "", val count: Int = 1, val estimatePaise: Long = 0, val isDone: Boolean = false, val createdAt: Long)

@Entity(tableName = "inspections", foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE), ForeignKey(WorkProgressEntity::class, ["id"], ["stageId"], onDelete = SET_NULL)], indices = [Index("projectId"), Index("stageId")])
data class InspectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val projectId: Long, val stageId: Long? = null, val title: String, val inspector: String = "", val epochDay: Long, val result: InspectionResult = InspectionResult.OPEN,
    /** Name of an engineer or authority who approved it. */ val approvedBy: String = "", val notes: String = "", val createdAt: Long, val updatedAt: Long,
)

@Entity(tableName = "inspection_points", foreignKeys = [ForeignKey(InspectionEntity::class, ["id"], ["inspectionId"], onDelete = CASCADE)], indices = [Index("inspectionId")])
data class InspectionPointEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val inspectionId: Long, val text: String, val result: InspectionResult = InspectionResult.OPEN, val remark: String = "", val sortOrder: Int = 0)

@Entity(tableName = "incidents", foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE)], indices = [Index("projectId")])
data class IncidentEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val projectId: Long, val epochDay: Long, val title: String, val description: String = "", val injured: Boolean = false, val actionTaken: String = "", val createdAt: Long, val updatedAt: Long)

@Entity(
    tableName = "warranties",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE), ForeignKey(ContractorEntity::class, ["id"], ["contractorId"], onDelete = SET_NULL)],
    indices = [Index("projectId", "endEpochDay"), Index("contractorId")],
)
data class WarrantyEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val projectId: Long, val contractorId: Long? = null, val item: String, val provider: String, val phone: String = "", val serialNumber: String = "", val startEpochDay: Long, val endEpochDay: Long, val covers: String = "", val notes: String = "", val createdAt: Long, val updatedAt: Long,
)

/** Work that comes back every [everyMonths] months; 0 = once. */
@Entity(tableName = "maintenance_tasks", foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE)], indices = [Index("projectId", "nextEpochDay")])
data class MaintenanceTaskEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val projectId: Long, val title: String, val everyMonths: Int, val nextEpochDay: Long?, val notes: String = "", val createdAt: Long, val updatedAt: Long)

@Entity(tableName = "maintenance_log", foreignKeys = [ForeignKey(MaintenanceTaskEntity::class, ["id"], ["taskId"], onDelete = CASCADE)], indices = [Index("taskId")])
data class MaintenanceLogEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val taskId: Long, val epochDay: Long, val note: String = "", val createdAt: Long)

/** A work account handed over: accepted by the owner on that day. */
@Entity(tableName = "handovers", foreignKeys = [ForeignKey(WorkAccountEntity::class, ["id"], ["workAccountId"], onDelete = CASCADE)], indices = [Index("workAccountId", unique = true)])
data class HandoverEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val workAccountId: Long, val epochDay: Long, val documentsReceived: Boolean = false, val notes: String = "", val createdAt: Long)

/** A calculation of the owner's own ([com.buildledger.core.calculations.Formula]). */
@Entity(tableName = "formulas", indices = [Index("name", unique = true)])
data class FormulaEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val expression: String, val unit: String = "", @ColumnInfo(defaultValue = "") val notes: String = "", val createdAt: Long, val updatedAt: Long)
