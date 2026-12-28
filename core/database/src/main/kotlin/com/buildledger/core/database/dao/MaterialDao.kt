package com.buildledger.core.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.buildledger.core.database.entity.InventoryLevelView
import com.buildledger.core.database.entity.MaterialEntity
import com.buildledger.core.database.entity.PurchaseEntity
import com.buildledger.core.database.entity.PurchaseItemEntity
import com.buildledger.core.database.entity.StockMovementEntity
import com.buildledger.core.database.entity.SupplierEntity
import com.buildledger.core.database.entity.TileBatchEntity
import com.buildledger.core.database.entity.TileCatalogEntity
import com.buildledger.core.database.entity.TileRoomEntryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MaterialDao {
    @Query("SELECT * FROM suppliers ORDER BY isActive DESC, name") fun observeSuppliers(): Flow<List<SupplierEntity>>
    @Query("SELECT * FROM suppliers WHERE id = :id") fun observeSupplier(id: Long): Flow<SupplierEntity?>
    @Query("SELECT * FROM suppliers WHERE id = :id") suspend fun supplier(id: Long): SupplierEntity?
    @Query("SELECT * FROM suppliers") suspend fun allSuppliers(): List<SupplierEntity>
    @Query("SELECT COUNT(*) FROM suppliers WHERE lower(name) = lower(:name) AND id != :excludeId") suspend fun countSupplierName(name: String, excludeId: Long = 0): Int
    @Insert suspend fun insertSupplier(s: SupplierEntity): Long
    @Update suspend fun updateSupplier(s: SupplierEntity)

    @Query("SELECT * FROM materials WHERE projectId = :projectId ORDER BY category, name") fun observeMaterials(projectId: Long): Flow<List<MaterialEntity>>
    @Query("SELECT * FROM materials WHERE id = :id") fun observeMaterial(id: Long): Flow<MaterialEntity?>
    @Query("SELECT * FROM materials WHERE id = :id") suspend fun material(id: Long): MaterialEntity?
    @Query("SELECT * FROM materials WHERE projectId = :projectId AND lower(name) = lower(:name)") suspend fun materialByName(projectId: Long, name: String): MaterialEntity?
    @Query("SELECT * FROM materials WHERE lower(name) = lower(:name)") suspend fun materialsNamed(name: String): List<MaterialEntity>
    @Insert suspend fun insertMaterial(m: MaterialEntity): Long
    @Update suspend fun updateMaterial(m: MaterialEntity)
    @Delete suspend fun deleteMaterial(m: MaterialEntity)
    @Query("SELECT COUNT(*) FROM purchase_items WHERE materialId = :materialId") suspend fun purchaseItemCount(materialId: Long): Int

    @Query("SELECT * FROM inventory_levels WHERE projectId = :projectId ORDER BY name") fun observeInventory(projectId: Long): Flow<List<InventoryLevelView>>

    @Query("SELECT * FROM purchases WHERE projectId = :projectId ORDER BY epochDay DESC, id DESC") fun observePurchases(projectId: Long): Flow<List<PurchaseEntity>>
    @Query("SELECT * FROM purchases WHERE supplierId = :supplierId ORDER BY epochDay DESC") fun observeSupplierPurchases(supplierId: Long): Flow<List<PurchaseEntity>>
    @Query("SELECT * FROM purchases WHERE id = :id") fun observePurchase(id: Long): Flow<PurchaseEntity?>
    @Query("SELECT * FROM purchases WHERE id = :id") suspend fun purchase(id: Long): PurchaseEntity?
    @Query("SELECT * FROM purchases") fun observeAllPurchases(): Flow<List<PurchaseEntity>>
    @Insert suspend fun insertPurchase(p: PurchaseEntity): Long
    @Update suspend fun updatePurchase(p: PurchaseEntity)

    @Query("SELECT * FROM purchase_items WHERE purchaseId = :purchaseId ORDER BY id") suspend fun items(purchaseId: Long): List<PurchaseItemEntity>
    @Query("SELECT * FROM purchase_items WHERE purchaseId = :purchaseId") fun observeItems(purchaseId: Long): Flow<List<PurchaseItemEntity>>
    @Query("SELECT i.* FROM purchase_items i JOIN purchases p ON i.purchaseId = p.id WHERE p.projectId = :projectId")
    fun observeProjectItems(projectId: Long): Flow<List<PurchaseItemEntity>>
    @Query("SELECT * FROM purchase_items") fun observeAllItems(): Flow<List<PurchaseItemEntity>>
    @Query("SELECT * FROM purchase_items WHERE materialId = :materialId") fun observeMaterialItems(materialId: Long): Flow<List<PurchaseItemEntity>>
    @Insert suspend fun insertItems(items: List<PurchaseItemEntity>): List<Long>
    @Query("DELETE FROM purchase_items WHERE id = :id") suspend fun deleteItem(id: Long)
    @Update suspend fun updateItem(i: PurchaseItemEntity)

    @Query("SELECT * FROM stock_movements WHERE materialId = :materialId ORDER BY epochDay DESC, id DESC") fun observeMovements(materialId: Long): Flow<List<StockMovementEntity>>
    @Query("SELECT s.* FROM stock_movements s JOIN materials m ON s.materialId = m.id WHERE m.projectId = :projectId ORDER BY s.epochDay DESC, s.id DESC")
    fun observeProjectMovements(projectId: Long): Flow<List<StockMovementEntity>>
    @Query("SELECT * FROM stock_movements WHERE materialId = :materialId") suspend fun movements(materialId: Long): List<StockMovementEntity>
    @Query("SELECT s.* FROM stock_movements s WHERE s.workAccountId = :accountId ORDER BY s.epochDay DESC") fun observeAccountMovements(accountId: Long): Flow<List<StockMovementEntity>>
    @Insert suspend fun insertMovement(m: StockMovementEntity): Long
    @Update suspend fun updateMovement(m: StockMovementEntity)
    @Query("DELETE FROM stock_movements WHERE id = :id") suspend fun deleteMovement(id: Long)
    @Insert suspend fun insertMovements(m: List<StockMovementEntity>)
    @Query("DELETE FROM stock_movements WHERE purchaseItemId = :itemId") suspend fun deleteItemMovements(itemId: Long)
    /** Every stock entry a bill made: received, damaged, and used at once by the work it was bought for. */
    @Query("SELECT s.* FROM stock_movements s JOIN purchase_items i ON s.purchaseItemId = i.id WHERE i.purchaseId = :purchaseId") suspend fun movementsOfPurchase(purchaseId: Long): List<StockMovementEntity>
    @Query("SELECT title FROM expenses WHERE linkedPurchaseId = :purchaseId ORDER BY id LIMIT 1") suspend fun expenseOfPurchase(purchaseId: Long): String?

    // Tiles
    @Query("SELECT * FROM tile_catalog ORDER BY name") fun observeTiles(): Flow<List<TileCatalogEntity>>
    @Query("SELECT * FROM tile_catalog WHERE id = :id") suspend fun tile(id: Long): TileCatalogEntity?
    @Insert suspend fun insertTile(t: TileCatalogEntity): Long
    @Update suspend fun updateTile(t: TileCatalogEntity)
    @Query("SELECT * FROM tile_batches WHERE projectId = :projectId ORDER BY epochDay DESC") fun observeBatches(projectId: Long): Flow<List<TileBatchEntity>>
    @Insert suspend fun insertBatch(b: TileBatchEntity): Long
    @Update suspend fun updateBatch(b: TileBatchEntity)
    @Query("SELECT * FROM tile_room_entries WHERE projectId = :projectId ORDER BY roomName, surface") fun observeTileEntries(projectId: Long): Flow<List<TileRoomEntryEntity>>
    @Query("SELECT * FROM tile_room_entries WHERE id = :id") suspend fun tileEntry(id: Long): TileRoomEntryEntity?
    @Insert suspend fun insertTileEntry(e: TileRoomEntryEntity): Long
    @Update suspend fun updateTileEntry(e: TileRoomEntryEntity)
    @Delete suspend fun deleteTileEntry(e: TileRoomEntryEntity)
}
