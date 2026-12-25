package com.buildledger.core.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.buildledger.core.database.entity.EstimateItemEntity
import com.buildledger.core.database.entity.FormulaEntity
import com.buildledger.core.database.entity.HandoverEntity
import com.buildledger.core.database.entity.IncidentEntity
import com.buildledger.core.database.entity.InspectionEntity
import com.buildledger.core.database.entity.InspectionPointEntity
import com.buildledger.core.database.entity.MaintenanceLogEntity
import com.buildledger.core.database.entity.MaintenanceTaskEntity
import com.buildledger.core.database.entity.QuotationEntity
import com.buildledger.core.database.entity.QuotationItemEntity
import com.buildledger.core.database.entity.RoomEntity
import com.buildledger.core.database.entity.RoomItemEntity
import com.buildledger.core.database.entity.RoomOpeningEntity
import com.buildledger.core.database.entity.WarrantyEntity
import kotlinx.coroutines.flow.Flow

/** A room with the names of its floor and building. */
data class RoomPlace(@androidx.room.Embedded val room: RoomEntity, val floorName: String, val buildingName: String)

@Dao
interface QuoteDao {
    @Query("SELECT * FROM quotations WHERE projectId = :p ORDER BY subject, id") fun observeQuotations(p: Long): Flow<List<QuotationEntity>>
    @Query("SELECT i.* FROM quotation_items i JOIN quotations q ON q.id = i.quotationId WHERE q.projectId = :p ORDER BY i.sortOrder, i.id") fun observeQuotationItems(p: Long): Flow<List<QuotationItemEntity>>
    @Query("SELECT * FROM quotations WHERE id = :id") suspend fun quotation(id: Long): QuotationEntity?
    @Query("SELECT * FROM quotation_items WHERE quotationId = :id ORDER BY sortOrder, id") suspend fun items(id: Long): List<QuotationItemEntity>
    @Insert suspend fun insertQuotation(q: QuotationEntity): Long
    @Update suspend fun updateQuotation(q: QuotationEntity)
    @Delete suspend fun deleteQuotation(q: QuotationEntity)
    @Query("DELETE FROM quotation_items WHERE quotationId = :id") suspend fun clearItems(id: Long)
    @Insert suspend fun insertItem(i: QuotationItemEntity): Long

    @Query("SELECT * FROM estimate_items WHERE projectId = :p ORDER BY sortOrder, id") fun observeEstimate(p: Long): Flow<List<EstimateItemEntity>>
    @Query("SELECT * FROM estimate_items WHERE id = :id") suspend fun estimateItem(id: Long): EstimateItemEntity?
    @Insert suspend fun insertEstimate(e: EstimateItemEntity): Long
    @Update suspend fun updateEstimate(e: EstimateItemEntity)
    @Delete suspend fun deleteEstimate(e: EstimateItemEntity)

    @Query("SELECT r.*, f.name AS floorName, b.name AS buildingName FROM rooms r JOIN floors f ON f.id = r.floorId JOIN buildings b ON b.id = f.buildingId WHERE b.projectId = :p ORDER BY b.sortOrder, b.id, f.level, r.id") fun observeRooms(p: Long): Flow<List<RoomPlace>>
    @Query("SELECT o.* FROM room_openings o JOIN rooms r ON r.id = o.roomId JOIN floors f ON f.id = r.floorId JOIN buildings b ON b.id = f.buildingId WHERE b.projectId = :p ORDER BY o.id") fun observeOpenings(p: Long): Flow<List<RoomOpeningEntity>>
    @Insert suspend fun insertOpening(o: RoomOpeningEntity): Long
    @Delete suspend fun deleteOpening(o: RoomOpeningEntity)
    @Query("SELECT i.* FROM room_items i JOIN rooms r ON r.id = i.roomId JOIN floors f ON f.id = r.floorId JOIN buildings b ON b.id = f.buildingId WHERE b.projectId = :p ORDER BY i.id") fun observeRoomItems(p: Long): Flow<List<RoomItemEntity>>
    @Insert suspend fun insertRoomItem(i: RoomItemEntity): Long
    @Update suspend fun updateRoomItem(i: RoomItemEntity)
    @Delete suspend fun deleteRoomItem(i: RoomItemEntity)

    @Query("SELECT * FROM inspections WHERE projectId = :p ORDER BY epochDay DESC, id DESC") fun observeInspections(p: Long): Flow<List<InspectionEntity>>
    @Query("SELECT i.* FROM inspection_points i JOIN inspections x ON x.id = i.inspectionId WHERE x.projectId = :p ORDER BY i.sortOrder, i.id") fun observePoints(p: Long): Flow<List<InspectionPointEntity>>
    @Insert suspend fun insertInspection(i: InspectionEntity): Long
    @Update suspend fun updateInspection(i: InspectionEntity)
    @Delete suspend fun deleteInspection(i: InspectionEntity)
    @Insert suspend fun insertPoint(i: InspectionPointEntity): Long
    @Update suspend fun updatePoint(i: InspectionPointEntity)
    @Query("SELECT * FROM incidents WHERE projectId = :p ORDER BY epochDay DESC, id DESC") fun observeIncidents(p: Long): Flow<List<IncidentEntity>>
    @Insert suspend fun insertIncident(i: IncidentEntity): Long
    @Update suspend fun updateIncident(i: IncidentEntity)
    @Delete suspend fun deleteIncident(i: IncidentEntity)

    @Query("SELECT * FROM warranties WHERE projectId = :p ORDER BY endEpochDay, id") fun observeWarranties(p: Long): Flow<List<WarrantyEntity>>
    @Insert suspend fun insertWarranty(w: WarrantyEntity): Long
    @Update suspend fun updateWarranty(w: WarrantyEntity)
    @Delete suspend fun deleteWarranty(w: WarrantyEntity)
    @Query("SELECT * FROM maintenance_tasks WHERE projectId = :p ORDER BY nextEpochDay IS NULL, nextEpochDay, id") fun observeTasks(p: Long): Flow<List<MaintenanceTaskEntity>>
    @Query("SELECT l.* FROM maintenance_log l JOIN maintenance_tasks t ON t.id = l.taskId WHERE t.projectId = :p ORDER BY l.epochDay DESC, l.id DESC") fun observeMaintenanceLog(p: Long): Flow<List<MaintenanceLogEntity>>
    @Insert suspend fun insertTask(t: MaintenanceTaskEntity): Long
    @Update suspend fun updateTask(t: MaintenanceTaskEntity)
    @Delete suspend fun deleteTask(t: MaintenanceTaskEntity)
    @Insert suspend fun insertMaintenance(l: MaintenanceLogEntity): Long
    @Query("SELECT h.* FROM handovers h JOIN work_accounts a ON a.id = h.workAccountId WHERE a.projectId = :p") fun observeHandovers(p: Long): Flow<List<HandoverEntity>>
    @Insert suspend fun insertHandover(h: HandoverEntity): Long
    @Update suspend fun updateHandover(h: HandoverEntity)
    @Delete suspend fun deleteHandover(h: HandoverEntity)

    @Query("SELECT * FROM formulas ORDER BY name") fun observeFormulas(): Flow<List<FormulaEntity>>
    @Insert suspend fun insertFormula(f: FormulaEntity): Long
    @Update suspend fun updateFormula(f: FormulaEntity)
    @Delete suspend fun deleteFormula(f: FormulaEntity)

    /** Due between two days, over all projects that aren't archived: for the daily notice. */
    @Query("SELECT COUNT(*) FROM maintenance_tasks t JOIN projects p ON p.id = t.projectId WHERE p.archivedAt IS NULL AND t.nextEpochDay <= :until") suspend fun maintenanceDue(until: Long): Int
    @Query("SELECT COUNT(*) FROM warranties w JOIN projects p ON p.id = w.projectId WHERE p.archivedAt IS NULL AND w.endEpochDay BETWEEN :from AND :until") suspend fun warrantiesEnding(from: Long, until: Long): Int
}
