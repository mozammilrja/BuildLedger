package com.buildledger.core.database.entity

import androidx.room.DatabaseView
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.ForeignKey.Companion.CASCADE
import androidx.room.ForeignKey.Companion.NO_ACTION
import androidx.room.ForeignKey.Companion.SET_NULL
import androidx.room.Index
import androidx.room.PrimaryKey
import com.buildledger.core.model.PurchaseStatus
import com.buildledger.core.model.StockMovementType
import com.buildledger.core.model.TileSurface
import java.math.BigDecimal

@Entity(tableName = "suppliers", indices = [Index("isActive"), Index(value = ["name"], unique = true)])
data class SupplierEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val contactPerson: String = "",
    val phone: String = "",
    val materials: String = "",
    val address: String = "",
    val gstin: String = "",
    val creditDays: Int = 0,
    val isActive: Boolean = true,
    val notes: String = "",
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "materials",
    foreignKeys = [ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE)],
    indices = [Index("projectId"), Index(value = ["projectId", "name"], unique = true), Index("category")],
)
data class MaterialEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val name: String,
    val category: String,
    val unit: String,
    val minimumStock: BigDecimal = BigDecimal.ZERO,
    val defaultRatePaise: Long = 0,
    val wastageAllowancePercent: BigDecimal = BigDecimal.ZERO,
    val notes: String = "",
    val createdAt: Long,
    val updatedAt: Long,
    /** v6: archived (screen 194) — hidden from day-to-day lists; purchases, stock and costs stay in every total. */
    val archivedAt: Long? = null,
)

/** A supplier bill or purchase order. Its cost is the sum of its items plus transport and is derived, never stored. */
@Entity(
    tableName = "purchases",
    foreignKeys = [
        ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE),
        ForeignKey(SupplierEntity::class, ["id"], ["supplierId"], onDelete = NO_ACTION, deferred = true),
    ],
    indices = [Index("projectId", "epochDay"), Index("supplierId"), Index("status"),
        Index(value = ["supplierId", "billNumber"], unique = true)],
)
data class PurchaseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val supplierId: Long,
    /** Supplier bill / PO number. Unique per supplier when present (null allowed for unnumbered cash bills). */
    val billNumber: String? = null,
    val isPurchaseOrder: Boolean = false,
    val status: PurchaseStatus = PurchaseStatus.DELIVERED,
    val epochDay: Long,
    val expectedEpochDay: Long? = null,
    val transportPaise: Long = 0,
    val challanNumber: String = "",
    val challanVerified: Boolean = false,
    val attachmentId: Long? = null,
    val notes: String = "",
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "purchase_items",
    foreignKeys = [
        ForeignKey(PurchaseEntity::class, ["id"], ["purchaseId"], onDelete = CASCADE),
        ForeignKey(MaterialEntity::class, ["id"], ["materialId"], onDelete = NO_ACTION, deferred = true),
    ],
    indices = [Index("purchaseId"), Index("materialId")],
)
data class PurchaseItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val purchaseId: Long,
    val materialId: Long,
    val quantity: BigDecimal,
    val ratePaise: Long,
    val receivedQuantity: BigDecimal = quantity,
    val damagedQuantity: BigDecimal = BigDecimal.ZERO,
)

/** Stock ledger. Current inventory is the signed sum of movements (see [InventoryLevelView]). Consumption creates no cost. */
@Entity(
    tableName = "stock_movements",
    foreignKeys = [
        ForeignKey(MaterialEntity::class, ["id"], ["materialId"], onDelete = CASCADE),
        ForeignKey(PurchaseItemEntity::class, ["id"], ["purchaseItemId"], onDelete = CASCADE),
        ForeignKey(WorkAccountEntity::class, ["id"], ["workAccountId"], onDelete = SET_NULL),
    ],
    indices = [Index("materialId", "epochDay"), Index("purchaseItemId"), Index("workAccountId")],
)
data class StockMovementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val materialId: Long,
    val type: StockMovementType,
    /** Always positive; the sign comes from [type]. */
    val quantity: BigDecimal,
    val epochDay: Long,
    val purchaseItemId: Long? = null,
    val workAccountId: Long? = null,
    val location: String = "",
    val notes: String = "",
    val createdAt: Long,
)

/** Inventory per material, derived from stock movements (never edited directly). */
@DatabaseView(
    viewName = "inventory_levels",
    value = """
        SELECT m.id AS materialId, m.projectId AS projectId, m.name AS name, m.unit AS unit, m.category AS category,
               m.minimumStock AS minimumStock,
               COALESCE(SUM(CASE WHEN s.type IN ('IN_PURCHASE','IN_RETURN_FROM_SITE','ADJUSTMENT_IN') THEN CAST(s.quantity AS REAL)
                                 WHEN s.type IS NULL THEN 0 ELSE -CAST(s.quantity AS REAL) END), 0) AS approxStock,
               COUNT(s.id) AS movementCount
        FROM materials m LEFT JOIN stock_movements s ON s.materialId = m.id
        GROUP BY m.id
    """,
)
data class InventoryLevelView(
    val materialId: Long,
    val projectId: Long,
    val name: String,
    val unit: String,
    val category: String,
    val minimumStock: String,
    /** For sorting/filtering only. Exact stock is recomputed in BigDecimal by the repository. */
    val approxStock: Double,
    val movementCount: Int,
)

@Entity(tableName = "tile_catalog", indices = [Index(value = ["name", "lengthMm", "widthMm"], unique = true)])
data class TileCatalogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val brand: String = "",
    val lengthMm: Int,
    val widthMm: Int,
    val piecesPerBox: Int,
    val ratePerBoxPaise: Long = 0,
    val finish: String = "",
    val surface: TileSurface = TileSurface.FLOOR,
    val createdAt: Long,
)

@Entity(
    tableName = "tile_batches",
    foreignKeys = [
        ForeignKey(TileCatalogEntity::class, ["id"], ["tileId"], onDelete = CASCADE),
        ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE),
    ],
    indices = [Index("tileId"), Index("projectId"), Index(value = ["tileId", "batchNumber", "shade"], unique = true)],
)
data class TileBatchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tileId: Long,
    val projectId: Long,
    val batchNumber: String,
    val shade: String = "",
    val boxesReceived: Int,
    val boxesBroken: Int = 0,
    val piecesBroken: Int = 0,
    val epochDay: Long,
    val notes: String = "",
)

/** Room-by-room tile schedule row (screens 167, 172). */
@Entity(
    tableName = "tile_room_entries",
    foreignKeys = [
        ForeignKey(ProjectEntity::class, ["id"], ["projectId"], onDelete = CASCADE),
        ForeignKey(RoomEntity::class, ["id"], ["roomId"], onDelete = SET_NULL),
        ForeignKey(TileCatalogEntity::class, ["id"], ["tileId"], onDelete = SET_NULL),
    ],
    indices = [Index("projectId"), Index("roomId"), Index("tileId")],
)
data class TileRoomEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectId: Long,
    val roomId: Long? = null,
    val roomName: String,
    val surface: TileSurface,
    val tileId: Long? = null,
    val areaSqFt: BigDecimal,
    val wastagePercent: BigDecimal,
    val boxes: Int,
    val laborRatePerSqFtPaise: Long = 0,
    val status: String = "Planned",
    val notes: String = "",
    val createdAt: Long,
)
