package com.buildledger.core.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import com.buildledger.core.database.entity.BudgetEntity
import com.buildledger.core.database.entity.BuildingEntity
import com.buildledger.core.database.entity.FloorEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.RoomEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkCategoryEntity
import kotlinx.coroutines.flow.Flow

data class FloorWithCounts(val id: Long, val buildingId: Long, val name: String, val level: Int, val roomCount: Int)
data class BuildingWithCounts(val id: Long, val projectId: Long, val name: String, val buildingType: String, val floorCount: Int, val roomCount: Int)

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects WHERE archivedAt IS NULL ORDER BY updatedAt DESC")
    fun observeActive(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE archivedAt IS NOT NULL ORDER BY archivedAt DESC")
    fun observeArchived(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :id")
    fun observe(id: Long): Flow<ProjectEntity?>

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun get(id: Long): ProjectEntity?

    @Query("SELECT * FROM projects ORDER BY id")
    suspend fun all(): List<ProjectEntity>

    @Query("SELECT COUNT(*) FROM projects WHERE lower(name) = lower(:name) AND id != :excludeId")
    suspend fun countWithName(name: String, excludeId: Long = 0): Int

    @Insert suspend fun insert(p: ProjectEntity): Long
    @Update suspend fun update(p: ProjectEntity)
    @Delete suspend fun delete(p: ProjectEntity)

    // Buildings / floors / rooms
    @Query("""SELECT b.id, b.projectId, b.name, b.buildingType,
        (SELECT COUNT(*) FROM floors f WHERE f.buildingId = b.id) AS floorCount,
        (SELECT COUNT(*) FROM rooms r JOIN floors f ON r.floorId = f.id WHERE f.buildingId = b.id) AS roomCount
        FROM buildings b WHERE b.projectId = :projectId ORDER BY b.sortOrder, b.id""")
    fun observeBuildings(projectId: Long): Flow<List<BuildingWithCounts>>

    @Query("SELECT * FROM buildings WHERE projectId = :projectId ORDER BY sortOrder, id")
    suspend fun buildings(projectId: Long): List<BuildingEntity>

    @Query("SELECT * FROM buildings WHERE projectId = :projectId ORDER BY sortOrder, id")
    fun observeProjectBuildingEntities(projectId: Long): Flow<List<BuildingEntity>>

    @Query("SELECT * FROM buildings WHERE id = :id") fun observeBuilding(id: Long): Flow<BuildingEntity?>
    @Query("SELECT * FROM buildings WHERE id = :id") suspend fun building(id: Long): BuildingEntity?
    @Insert suspend fun insertBuilding(b: BuildingEntity): Long
    @Update suspend fun updateBuilding(b: BuildingEntity)
    @Delete suspend fun deleteBuilding(b: BuildingEntity)

    @Query("""SELECT f.id, f.buildingId, f.name, f.level, (SELECT COUNT(*) FROM rooms r WHERE r.floorId = f.id) AS roomCount
        FROM floors f WHERE f.buildingId = :buildingId ORDER BY f.level""")
    fun observeFloors(buildingId: Long): Flow<List<FloorWithCounts>>

    @Query("SELECT f.* FROM floors f JOIN buildings b ON f.buildingId = b.id WHERE b.projectId = :projectId ORDER BY b.sortOrder, f.level")
    fun observeProjectFloors(projectId: Long): Flow<List<FloorEntity>>

    @Query("SELECT * FROM floors WHERE id = :id") fun observeFloor(id: Long): Flow<FloorEntity?>
    @Query("SELECT * FROM floors WHERE id = :id") suspend fun floor(id: Long): FloorEntity?
    @Insert suspend fun insertFloor(f: FloorEntity): Long
    @Update suspend fun updateFloor(f: FloorEntity)
    @Delete suspend fun deleteFloor(f: FloorEntity)

    @Query("SELECT * FROM rooms WHERE floorId = :floorId ORDER BY name")
    fun observeRooms(floorId: Long): Flow<List<RoomEntity>>

    @Query("SELECT r.* FROM rooms r JOIN floors f ON r.floorId = f.id JOIN buildings b ON f.buildingId = b.id WHERE b.projectId = :projectId ORDER BY f.level, r.name")
    fun observeProjectRooms(projectId: Long): Flow<List<RoomEntity>>

    @Query("SELECT * FROM rooms WHERE id = :id") fun observeRoom(id: Long): Flow<RoomEntity?>
    @Query("SELECT * FROM rooms WHERE id = :id") suspend fun room(id: Long): RoomEntity?
    @Insert suspend fun insertRoom(r: RoomEntity): Long
    @Update suspend fun updateRoom(r: RoomEntity)
    @Delete suspend fun deleteRoom(r: RoomEntity)

    // Work categories & accounts
    @Query("SELECT * FROM work_categories ORDER BY isCustom, sortOrder, name")
    fun observeCategories(): Flow<List<WorkCategoryEntity>>
    @Query("SELECT * FROM work_categories WHERE id = :id") suspend fun category(id: Long): WorkCategoryEntity?
    @Query("SELECT COUNT(*) FROM work_categories") suspend fun categoryCount(): Int
    @Insert suspend fun insertCategory(c: WorkCategoryEntity): Long
    @Insert suspend fun insertCategories(c: List<WorkCategoryEntity>)
    @Update suspend fun updateCategory(c: WorkCategoryEntity)
    @Delete suspend fun deleteCategory(c: WorkCategoryEntity)
    /** Works and budgets of all projects in this category, archived ones too. */
    @Query("SELECT (SELECT COUNT(*) FROM work_accounts WHERE categoryId = :id) + (SELECT COUNT(*) FROM budgets WHERE categoryId = :id)") suspend fun categoryUses(id: Long): Int
    @Query("SELECT COUNT(*) FROM work_categories WHERE lower(name) = lower(:name)") suspend fun countCategoryName(name: String): Int

    @Query("SELECT * FROM work_accounts WHERE projectId = :projectId AND archivedAt IS NULL ORDER BY code")
    fun observeAccounts(projectId: Long): Flow<List<WorkAccountEntity>>
    @Query("SELECT * FROM work_accounts WHERE projectId = :projectId ORDER BY code")
    suspend fun accounts(projectId: Long): List<WorkAccountEntity>
    /** Every account including archived ones: financial history must keep archived costs and payments. */
    @Query("SELECT * FROM work_accounts WHERE projectId = :projectId ORDER BY code")
    fun observeAllProjectAccounts(projectId: Long): Flow<List<WorkAccountEntity>>
    @Query("SELECT * FROM work_accounts WHERE archivedAt IS NULL ORDER BY projectId, code")
    fun observeAllAccounts(): Flow<List<WorkAccountEntity>>
    @Query("SELECT * FROM work_accounts WHERE projectId = :projectId AND archivedAt IS NOT NULL ORDER BY code")
    fun observeArchivedAccounts(projectId: Long): Flow<List<WorkAccountEntity>>
    @Query("SELECT * FROM work_accounts WHERE id = :id") fun observeAccount(id: Long): Flow<WorkAccountEntity?>
    @Query("SELECT * FROM work_accounts WHERE id = :id") suspend fun account(id: Long): WorkAccountEntity?
    @Query("SELECT * FROM work_accounts WHERE contractorId = :contractorId ORDER BY projectId, code")
    fun observeContractorAccounts(contractorId: Long): Flow<List<WorkAccountEntity>>
    @Query("SELECT * FROM work_accounts WHERE floorId = :floorId AND archivedAt IS NULL ORDER BY code")
    fun observeFloorAccounts(floorId: Long): Flow<List<WorkAccountEntity>>
    @Query("SELECT code FROM work_accounts WHERE projectId = :projectId") suspend fun usedCodes(projectId: Long): List<String>
    @Insert suspend fun insertAccount(a: WorkAccountEntity): Long
    @Update suspend fun updateAccount(a: WorkAccountEntity)

    @Query("SELECT * FROM budgets WHERE projectId = :projectId") fun observeBudgets(projectId: Long): Flow<List<BudgetEntity>>
    @Upsert suspend fun upsertBudget(b: BudgetEntity)

    @Transaction
    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteProjectCascade(id: Long)
}
