package com.buildledger.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.buildledger.core.database.dao.LedgerDao
import com.buildledger.core.database.dao.MaterialDao
import com.buildledger.core.database.dao.ProjectDao
import com.buildledger.core.database.dao.SiteDao
import com.buildledger.core.database.dao.WorkforceDao
import com.buildledger.core.database.entity.AdditionalWorkEntity
import com.buildledger.core.database.entity.AdjustmentEntity
import com.buildledger.core.database.entity.AdvanceRecoveryEntity
import com.buildledger.core.database.entity.AttachmentEntity
import com.buildledger.core.database.entity.AttendanceEntity
import com.buildledger.core.database.entity.AuditLogEntity
import com.buildledger.core.database.entity.BudgetEntity
import com.buildledger.core.database.entity.BuildingEntity
import com.buildledger.core.database.entity.ChargeEntity
import com.buildledger.core.database.entity.ChecklistItemEntity
import com.buildledger.core.database.entity.ContractEntity
import com.buildledger.core.database.entity.ContractMilestoneEntity
import com.buildledger.core.database.entity.ContractorEntity
import com.buildledger.core.database.entity.CuringScheduleEntity
import com.buildledger.core.database.entity.DocumentEntity
import com.buildledger.core.database.entity.ExpenseEntity
import com.buildledger.core.database.entity.FloorEntity
import com.buildledger.core.database.entity.ImportHistoryEntity
import com.buildledger.core.database.entity.InventoryLevelView
import com.buildledger.core.database.entity.MaterialEntity
import com.buildledger.core.database.entity.MeasurementEntity
import com.buildledger.core.database.entity.MeasurementSectionEntity
import com.buildledger.core.database.entity.PaymentAllocationEntity
import com.buildledger.core.database.entity.PaymentEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.PurchaseEntity
import com.buildledger.core.database.entity.PurchaseItemEntity
import com.buildledger.core.database.entity.RateHistoryEntity
import com.buildledger.core.database.entity.ReconciliationIssueEntity
import com.buildledger.core.database.entity.ReminderEntity
import com.buildledger.core.database.entity.RetentionReleaseEntity
import com.buildledger.core.database.entity.RoomEntity
import com.buildledger.core.database.entity.SavedCalculationEntity
import com.buildledger.core.database.entity.SearchIndexEntity
import com.buildledger.core.database.entity.SiteIssueEntity
import com.buildledger.core.database.entity.SiteLogEntity
import com.buildledger.core.database.entity.StockMovementEntity
import com.buildledger.core.database.entity.SupplierEntity
import com.buildledger.core.database.entity.TileBatchEntity
import com.buildledger.core.database.entity.TileCatalogEntity
import com.buildledger.core.database.entity.TileRoomEntryEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkCategoryEntity
import com.buildledger.core.database.entity.WorkProgressEntity
import com.buildledger.core.database.entity.WorkerAssignmentEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.database.entity.WorkerGroupEntity

@Database(
    version = BuildLedgerDatabase.VERSION,
    exportSchema = true,
    entities = [
        ProjectEntity::class, BuildingEntity::class, FloorEntity::class, RoomEntity::class,
        WorkCategoryEntity::class, WorkAccountEntity::class, BudgetEntity::class,
        ContractorEntity::class, WorkerGroupEntity::class, WorkerEntity::class, RateHistoryEntity::class,
        WorkerAssignmentEntity::class, AttendanceEntity::class,
        ContractEntity::class, ContractMilestoneEntity::class, AdditionalWorkEntity::class, ChargeEntity::class,
        AdjustmentEntity::class, RetentionReleaseEntity::class, PaymentEntity::class, PaymentAllocationEntity::class, com.buildledger.core.database.entity.PaymentRecipientAllocationEntity::class, AdvanceRecoveryEntity::class,
        ExpenseEntity::class, ReconciliationIssueEntity::class,
        SupplierEntity::class, MaterialEntity::class, PurchaseEntity::class, PurchaseItemEntity::class, StockMovementEntity::class,
        TileCatalogEntity::class, TileBatchEntity::class, TileRoomEntryEntity::class,
        MeasurementEntity::class, MeasurementSectionEntity::class, SavedCalculationEntity::class,
        WorkProgressEntity::class, SiteLogEntity::class, SiteIssueEntity::class, ChecklistItemEntity::class, CuringScheduleEntity::class,
        AttachmentEntity::class, DocumentEntity::class, ImportHistoryEntity::class, ReminderEntity::class,
        AuditLogEntity::class, SearchIndexEntity::class,
        com.buildledger.core.database.entity.SyncRecordEntity::class, com.buildledger.core.database.entity.SyncChangeEntity::class, com.buildledger.core.database.entity.SyncStateEntity::class, com.buildledger.core.database.entity.SyncConflictEntity::class, com.buildledger.core.database.entity.QuotationEntity::class, com.buildledger.core.database.entity.QuotationItemEntity::class, com.buildledger.core.database.entity.EstimateItemEntity::class, com.buildledger.core.database.entity.RoomOpeningEntity::class, com.buildledger.core.database.entity.RoomItemEntity::class, com.buildledger.core.database.entity.InspectionEntity::class, com.buildledger.core.database.entity.InspectionPointEntity::class, com.buildledger.core.database.entity.IncidentEntity::class, com.buildledger.core.database.entity.WarrantyEntity::class, com.buildledger.core.database.entity.MaintenanceTaskEntity::class, com.buildledger.core.database.entity.MaintenanceLogEntity::class, com.buildledger.core.database.entity.HandoverEntity::class, com.buildledger.core.database.entity.FormulaEntity::class, com.buildledger.core.database.entity.StageLinkEntity::class, com.buildledger.core.database.entity.StageDependencyEntity::class, com.buildledger.core.database.entity.StageMilestoneEntity::class, com.buildledger.core.database.entity.StageMaterialEntity::class, com.buildledger.core.database.entity.FundingSourceEntity::class, com.buildledger.core.database.entity.FundingReceiptEntity::class, com.buildledger.core.database.entity.LoanEntity::class, com.buildledger.core.database.entity.LoanPaymentEntity::class, com.buildledger.core.database.entity.SyncVersionEntity::class, com.buildledger.core.database.entity.SyncPeerEntity::class, com.buildledger.core.database.entity.SyncOutboxEntity::class, com.buildledger.core.database.entity.SyncAliasEntity::class, com.buildledger.core.database.entity.SyncLooseEntity::class, com.buildledger.core.database.entity.OperationEntity::class, com.buildledger.core.database.entity.BackupHistoryEntity::class,
    ],
    views = [InventoryLevelView::class],
)
@TypeConverters(Converters::class)
abstract class BuildLedgerDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun workforceDao(): WorkforceDao
    abstract fun ledgerDao(): LedgerDao
    abstract fun materialDao(): MaterialDao
    abstract fun siteDao(): SiteDao
    abstract fun retentionDao(): com.buildledger.core.database.dao.RetentionDao
    abstract fun quoteDao(): com.buildledger.core.database.dao.QuoteDao
    abstract fun planDao(): com.buildledger.core.database.dao.PlanDao
    abstract fun syncDao(): com.buildledger.core.database.dao.SyncDao
    abstract fun allocationDao(): com.buildledger.core.database.dao.AllocationDao

    companion object {
        const val VERSION = 13
        const val NAME = "buildledger.db"

        /** Category groups on the work category grid (screen 027), in display order. */
        val CATEGORY_GROUPS = listOf("Civil & structural", "Finishing work", "Electrical, plumbing & interior", "Other work")

        /** Group of each built-in category, used by the v1 → v2 migration and the defaults. */
        val DEFAULT_CATEGORY_GROUPS = mapOf(
            "Excavation" to "Civil & structural", "Foundation & RCC" to "Civil & structural", "Brickwork" to "Civil & structural",
            "Steel & shuttering" to "Civil & structural",
            "Plastering" to "Finishing work", "Tiles & flooring" to "Finishing work", "Painting & putty" to "Finishing work", "Waterproofing" to "Finishing work",
            "Electrical" to "Electrical, plumbing & interior", "Plumbing" to "Electrical, plumbing & interior",
            "Carpentry" to "Electrical, plumbing & interior", "Fabrication" to "Electrical, plumbing & interior",
            "Labour & Mistri" to "Other work", "Transport" to "Other work", "Equipment rental" to "Other work",
        )

        /** v2: building footprint (width/length, screen 018) and work category groups (screens 027/028). Additive only. */
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `buildings` ADD COLUMN `widthFt` TEXT")
                db.execSQL("ALTER TABLE `buildings` ADD COLUMN `lengthFt` TEXT")
                db.execSQL("ALTER TABLE `work_categories` ADD COLUMN `groupName` TEXT NOT NULL DEFAULT 'Other work'")
                DEFAULT_CATEGORY_GROUPS.forEach { (name, group) ->
                    db.execSQL("UPDATE `work_categories` SET `groupName` = ? WHERE `name` = ? AND `isCustom` = 0", arrayOf<Any>(group, name))
                }
            }
        }

        /** v3: contractor contact person and default pricing basis (screens 048/049). Additive only. */
        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `contractors` ADD COLUMN `contactPerson` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `contractors` ADD COLUMN `defaultPricing` TEXT")
            }
        }

        /** Explicit migrations only; destructive fallback is never enabled (docs/DATABASE_SCHEMA.md). */

        /**
         * v4: append-only retention releases. `adjustments` is rebuilt to add contractId / milestoneId with foreign keys
         * (SQLite can't add FK columns in place); every row keeps its id. Pre-v4 holdbacks marked fully released
         * (`releasedEpochDay`) become one release row each with operationId `legacy-<holdbackId>`, so they are counted
         * exactly once by the engine, which reads only release rows. Holdback rows are not modified.
         */
        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `adjustments_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `workAccountId` INTEGER NOT NULL, `kind` TEXT NOT NULL, `amountPaise` INTEGER NOT NULL, `reason` TEXT NOT NULL, `epochDay` INTEGER NOT NULL, `releasedEpochDay` INTEGER, `createdAt` INTEGER NOT NULL, `contractId` INTEGER, `milestoneId` INTEGER, FOREIGN KEY(`workAccountId`) REFERENCES `work_accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`contractId`) REFERENCES `contracts`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`milestoneId`) REFERENCES `contract_milestones`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)")
                db.execSQL("INSERT INTO `adjustments_new` (`id`, `workAccountId`, `kind`, `amountPaise`, `reason`, `epochDay`, `releasedEpochDay`, `createdAt`) SELECT `id`, `workAccountId`, `kind`, `amountPaise`, `reason`, `epochDay`, `releasedEpochDay`, `createdAt` FROM `adjustments`")
                db.execSQL("DROP TABLE `adjustments`")
                db.execSQL("ALTER TABLE `adjustments_new` RENAME TO `adjustments`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_adjustments_workAccountId` ON `adjustments` (`workAccountId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_adjustments_contractId` ON `adjustments` (`contractId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_adjustments_milestoneId` ON `adjustments` (`milestoneId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `retention_releases` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `holdbackId` INTEGER NOT NULL, `workAccountId` INTEGER NOT NULL, `contractId` INTEGER, `milestoneId` INTEGER, `amountPaise` INTEGER NOT NULL, `epochDay` INTEGER NOT NULL, `note` TEXT NOT NULL, `operationId` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`holdbackId`) REFERENCES `adjustments`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`workAccountId`) REFERENCES `work_accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`contractId`) REFERENCES `contracts`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`milestoneId`) REFERENCES `contract_milestones`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_retention_releases_operationId` ON `retention_releases` (`operationId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_retention_releases_holdbackId` ON `retention_releases` (`holdbackId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_retention_releases_workAccountId` ON `retention_releases` (`workAccountId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_retention_releases_contractId` ON `retention_releases` (`contractId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_retention_releases_milestoneId` ON `retention_releases` (`milestoneId`)")
                db.execSQL("INSERT INTO `retention_releases` (`holdbackId`, `workAccountId`, `amountPaise`, `epochDay`, `note`, `operationId`, `createdAt`) " +
                    "SELECT `id`, `workAccountId`, `amountPaise`, `releasedEpochDay`, 'Full release recorded before v4', 'legacy-' || `id`, `createdAt` " +
                    "FROM `adjustments` WHERE `kind` = 'RETENTION' AND `releasedEpochDay` IS NOT NULL")
            }
        }

        /** Operation-id prefix of the rows created by the v4 → v5 migration (one per direct worker / contractor payment). */
        const val MIGRATED_ALLOCATION_PREFIX = "migrated-"

        /**
         * v5: explicit payment recipient allocations (append-only). Every pre-v5 payment that named a worker (or, failing
         * that, a contractor) becomes exactly one allocation row of its full amount, operationId `migrated-<paymentId>`;
         * INSERT OR IGNORE on the unique (operationId, recipientKey) index makes re-running it a no-op. Reversal entries get
         * no allocation (they cancel the original, whose allocation then stops counting). Payments are not modified.
         */
        val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `payment_recipient_allocations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `paymentId` INTEGER NOT NULL, `workAccountId` INTEGER, `workerId` INTEGER, `contractorId` INTEGER, `recipientKey` TEXT NOT NULL, `deltaPaise` INTEGER NOT NULL, `targetPaise` INTEGER NOT NULL, `operationId` TEXT NOT NULL, `reason` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`paymentId`) REFERENCES `payments`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`workerId`) REFERENCES `workers`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED, FOREIGN KEY(`contractorId`) REFERENCES `contractors`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_payment_recipient_allocations_operationId_recipientKey` ON `payment_recipient_allocations` (`operationId`, `recipientKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_payment_recipient_allocations_paymentId` ON `payment_recipient_allocations` (`paymentId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_payment_recipient_allocations_workAccountId` ON `payment_recipient_allocations` (`workAccountId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_payment_recipient_allocations_workerId` ON `payment_recipient_allocations` (`workerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_payment_recipient_allocations_contractorId` ON `payment_recipient_allocations` (`contractorId`)")
                migrateDirectPayments(db)
            }
        }

        /** The v5 data step, separate so tests can prove that running it again changes nothing. */
        fun migrateDirectPayments(db: androidx.sqlite.db.SupportSQLiteDatabase) {
            db.execSQL("INSERT OR IGNORE INTO `payment_recipient_allocations` (`paymentId`, `workAccountId`, `workerId`, `contractorId`, `recipientKey`, `deltaPaise`, `targetPaise`, `operationId`, `reason`, `createdAt`) " +
                "SELECT `id`, `workAccountId`, `workerId`, NULL, 'W:' || `workerId`, `amountPaise`, `amountPaise`, '$MIGRATED_ALLOCATION_PREFIX' || `id`, 'Worker named on the payment before v5', `createdAt` " +
                "FROM `payments` WHERE `workerId` IS NOT NULL AND `type` IN ('PAYMENT', 'ADVANCE', 'REFUND') AND `amountPaise` > 0")
            db.execSQL("INSERT OR IGNORE INTO `payment_recipient_allocations` (`paymentId`, `workAccountId`, `workerId`, `contractorId`, `recipientKey`, `deltaPaise`, `targetPaise`, `operationId`, `reason`, `createdAt`) " +
                "SELECT `id`, `workAccountId`, NULL, `contractorId`, 'C:' || `contractorId`, `amountPaise`, `amountPaise`, '$MIGRATED_ALLOCATION_PREFIX' || `id`, 'Contractor named on the payment before v5', `createdAt` " +
                "FROM `payments` WHERE `workerId` IS NULL AND `contractorId` IS NOT NULL AND `type` IN ('PAYMENT', 'ADVANCE', 'REFUND') AND `amountPaise` > 0")
        }

        /** v6: materials can be archived (screen 194). Additive nullable column; no data changes. */
        val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `materials` ADD COLUMN `archivedAt` INTEGER")
            }
        }

        /** v7: site diary entries name their work stage (screen 199). Additive column with a default; no data changes. */
        val MIGRATION_6_7 = object : androidx.room.migration.Migration(6, 7) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `site_logs` ADD COLUMN `stage` TEXT NOT NULL DEFAULT ''")
            }
        }

        /**
         * v8: permanent identities, revisions, tombstones, the change log, operation ids and backup history. Six new tables; no existing table or row
         * is changed. [SyncSchema.onOpen] then fills in the identities, before anything can use the database.
         */
        val MIGRATION_7_8 = object : androidx.room.migration.Migration(7, 8) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `sync_records` (`tableName` TEXT NOT NULL, `rowId` INTEGER NOT NULL, `uuid` TEXT NOT NULL, `revision` INTEGER NOT NULL, `deviceId` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, `syncedRevision` INTEGER, `syncedDeviceId` TEXT, PRIMARY KEY(`tableName`, `rowId`))")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_sync_records_uuid` ON `sync_records` (`uuid`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `sync_changes` (`seq` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `tableName` TEXT NOT NULL, `rowId` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_sync_changes_tableName_rowId` ON `sync_changes` (`tableName`, `rowId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `sync_state` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`key`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `sync_conflicts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `tableName` TEXT NOT NULL, `uuid` TEXT NOT NULL, `localJson` TEXT NOT NULL, `remoteJson` TEXT NOT NULL, `remoteDeviceId` TEXT NOT NULL, `remoteRevision` INTEGER NOT NULL, `detectedAt` INTEGER NOT NULL, `resolvedAt` INTEGER, `resolution` TEXT NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_conflicts_uuid` ON `sync_conflicts` (`uuid`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_conflicts_resolvedAt` ON `sync_conflicts` (`resolvedAt`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `operations` (`operationId` TEXT NOT NULL, `kind` TEXT NOT NULL, `resultId` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`operationId`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `backup_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `startedAt` INTEGER NOT NULL, `automatic` INTEGER NOT NULL, `fileName` TEXT NOT NULL, `uri` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL, `projectCount` INTEGER NOT NULL, `fileCount` INTEGER NOT NULL, `verified` INTEGER NOT NULL, `error` TEXT NOT NULL, `removedAt` INTEGER)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_backup_history_startedAt` ON `backup_history` (`startedAt`)")
            }
        }

        /** Sync between phones: only new tables and columns; no existing row changes. */
        val MIGRATION_8_9 = object : androidx.room.migration.Migration(8, 9) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `sync_conflicts` ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'EDIT'")
                listOf("parentUuid", "remoteVector", "searchJson").forEach { db.execSQL("ALTER TABLE `sync_conflicts` ADD COLUMN `$it` TEXT NOT NULL DEFAULT ''") }
                db.execSQL("CREATE TABLE IF NOT EXISTS `sync_versions` (`uuid` TEXT NOT NULL, `vector` TEXT NOT NULL, `base` TEXT, PRIMARY KEY(`uuid`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `sync_peers` (`deviceId` TEXT NOT NULL, `lastNumber` INTEGER NOT NULL, `lastHash` TEXT NOT NULL, PRIMARY KEY(`deviceId`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `sync_outbox` (`deviceId` TEXT NOT NULL, `number` INTEGER NOT NULL, `part` INTEGER NOT NULL, `body` BLOB NOT NULL, PRIMARY KEY(`deviceId`, `number`, `part`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `sync_aliases` (`uuid` TEXT NOT NULL, `canonical` TEXT NOT NULL, PRIMARY KEY(`uuid`))")
            }
        }

        /** Construction journey, funding and loans: new tables, and columns with defaults. No existing row changes. */
        val MIGRATION_9_10 = object : androidx.room.migration.Migration(9, 10) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                listOf("`skipped` INTEGER NOT NULL DEFAULT 0", "`startedEpochDay` INTEGER", "`budgetPaise` INTEGER NOT NULL DEFAULT 0", "`days` INTEGER NOT NULL DEFAULT 0").forEach { db.execSQL("ALTER TABLE `work_progress` ADD COLUMN $it") }
                db.execSQL("ALTER TABLE `projects` ADD COLUMN `contingencyBp` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE TABLE IF NOT EXISTS `stage_links` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `projectId` INTEGER NOT NULL, `stageId` INTEGER NOT NULL, `targetType` TEXT NOT NULL, `targetId` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`stageId`) REFERENCES `work_progress`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_stage_links_stageId` ON `stage_links` (`stageId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_stage_links_projectId_targetType_targetId` ON `stage_links` (`projectId`, `targetType`, `targetId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `stage_dependencies` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `stageId` INTEGER NOT NULL, `dependsOnId` INTEGER NOT NULL, FOREIGN KEY(`stageId`) REFERENCES `work_progress`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`dependsOnId`) REFERENCES `work_progress`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_stage_dependencies_dependsOnId` ON `stage_dependencies` (`dependsOnId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_stage_dependencies_stageId_dependsOnId` ON `stage_dependencies` (`stageId`, `dependsOnId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `stage_milestones` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `stageId` INTEGER NOT NULL, `title` TEXT NOT NULL, `dueEpochDay` INTEGER, `doneEpochDay` INTEGER, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`stageId`) REFERENCES `work_progress`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_stage_milestones_stageId` ON `stage_milestones` (`stageId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `stage_materials` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `stageId` INTEGER NOT NULL, `materialId` INTEGER, `name` TEXT NOT NULL, `quantity` TEXT NOT NULL, `unit` TEXT NOT NULL, `neededByEpochDay` INTEGER, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`stageId`) REFERENCES `work_progress`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`materialId`) REFERENCES `materials`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_stage_materials_stageId` ON `stage_materials` (`stageId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_stage_materials_materialId` ON `stage_materials` (`materialId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `funding_sources` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `projectId` INTEGER NOT NULL, `kind` TEXT NOT NULL, `name` TEXT NOT NULL, `plannedPaise` INTEGER NOT NULL, `expectedEpochDay` INTEGER, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_funding_sources_projectId` ON `funding_sources` (`projectId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `funding_receipts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sourceId` INTEGER NOT NULL, `amountPaise` INTEGER NOT NULL, `epochDay` INTEGER NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`sourceId`) REFERENCES `funding_sources`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_funding_receipts_sourceId` ON `funding_receipts` (`sourceId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `loans` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sourceId` INTEGER NOT NULL, `sanctionedPaise` INTEGER NOT NULL, `annualRateBp` INTEGER NOT NULL, `months` INTEGER NOT NULL, `firstEmiEpochDay` INTEGER NOT NULL, `emiPaise` INTEGER NOT NULL DEFAULT 0, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`sourceId`) REFERENCES `funding_sources`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_loans_sourceId` ON `loans` (`sourceId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `loan_payments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `loanId` INTEGER NOT NULL, `kind` TEXT NOT NULL, `epochDay` INTEGER NOT NULL, `amountPaise` INTEGER NOT NULL, `interestPaise` INTEGER NOT NULL, `principalPaise` INTEGER NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`loanId`) REFERENCES `loans`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_loan_payments_loanId` ON `loan_payments` (`loanId`)")
            }
        }

        /** Quotations, estimate, rooms, quality, warranty, maintenance, handover, formulas: new tables and two columns with defaults. */
        val MIGRATION_10_11 = object : androidx.room.migration.Migration(10, 11) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                listOf("correctiveAction", "checkedBy").forEach { db.execSQL("ALTER TABLE `site_issues` ADD COLUMN `$it` TEXT NOT NULL DEFAULT ''") }
                db.execSQL("CREATE TABLE IF NOT EXISTS `quotations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `projectId` INTEGER NOT NULL, `subject` TEXT NOT NULL, `partyName` TEXT NOT NULL, `contractorId` INTEGER, `supplierId` INTEGER, `reference` TEXT NOT NULL, `epochDay` INTEGER NOT NULL, `validUntilEpochDay` INTEGER, `status` TEXT NOT NULL, `discountPaise` INTEGER NOT NULL, `transportPaise` INTEGER NOT NULL, `taxBp` INTEGER NOT NULL, `notes` TEXT NOT NULL, `resultType` TEXT, `resultId` INTEGER, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`contractorId`) REFERENCES `contractors`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , FOREIGN KEY(`supplierId`) REFERENCES `suppliers`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_quotations_projectId_subject` ON `quotations` (`projectId`, `subject`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_quotations_contractorId` ON `quotations` (`contractorId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_quotations_supplierId` ON `quotations` (`supplierId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `quotation_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `quotationId` INTEGER NOT NULL, `description` TEXT NOT NULL, `quantity` TEXT NOT NULL, `unit` TEXT NOT NULL, `ratePaise` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, FOREIGN KEY(`quotationId`) REFERENCES `quotations`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_quotation_items_quotationId` ON `quotation_items` (`quotationId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `estimate_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `projectId` INTEGER NOT NULL, `stageId` INTEGER, `roomId` INTEGER, `materialId` INTEGER, `workAccountId` INTEGER, `kind` TEXT NOT NULL, `description` TEXT NOT NULL, `quantity` TEXT NOT NULL, `unit` TEXT NOT NULL, `ratePaise` INTEGER NOT NULL, `notes` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`stageId`) REFERENCES `work_progress`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , FOREIGN KEY(`roomId`) REFERENCES `rooms`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , FOREIGN KEY(`materialId`) REFERENCES `materials`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , FOREIGN KEY(`workAccountId`) REFERENCES `work_accounts`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimate_items_projectId` ON `estimate_items` (`projectId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimate_items_stageId` ON `estimate_items` (`stageId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimate_items_roomId` ON `estimate_items` (`roomId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimate_items_materialId` ON `estimate_items` (`materialId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimate_items_workAccountId` ON `estimate_items` (`workAccountId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `room_openings` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `roomId` INTEGER NOT NULL, `isDoor` INTEGER NOT NULL, `name` TEXT NOT NULL, `widthFt` TEXT NOT NULL, `heightFt` TEXT NOT NULL, `count` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`roomId`) REFERENCES `rooms`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_room_openings_roomId` ON `room_openings` (`roomId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `room_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `roomId` INTEGER NOT NULL, `kind` TEXT NOT NULL, `name` TEXT NOT NULL, `place` TEXT NOT NULL, `count` INTEGER NOT NULL, `estimatePaise` INTEGER NOT NULL, `isDone` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`roomId`) REFERENCES `rooms`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_room_items_roomId` ON `room_items` (`roomId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `inspections` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `projectId` INTEGER NOT NULL, `stageId` INTEGER, `title` TEXT NOT NULL, `inspector` TEXT NOT NULL, `epochDay` INTEGER NOT NULL, `result` TEXT NOT NULL, `approvedBy` TEXT NOT NULL, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`stageId`) REFERENCES `work_progress`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_inspections_projectId` ON `inspections` (`projectId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_inspections_stageId` ON `inspections` (`stageId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `inspection_points` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `inspectionId` INTEGER NOT NULL, `text` TEXT NOT NULL, `result` TEXT NOT NULL, `remark` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, FOREIGN KEY(`inspectionId`) REFERENCES `inspections`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_inspection_points_inspectionId` ON `inspection_points` (`inspectionId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `incidents` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `projectId` INTEGER NOT NULL, `epochDay` INTEGER NOT NULL, `title` TEXT NOT NULL, `description` TEXT NOT NULL, `injured` INTEGER NOT NULL, `actionTaken` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_incidents_projectId` ON `incidents` (`projectId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `warranties` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `projectId` INTEGER NOT NULL, `contractorId` INTEGER, `item` TEXT NOT NULL, `provider` TEXT NOT NULL, `phone` TEXT NOT NULL, `serialNumber` TEXT NOT NULL, `startEpochDay` INTEGER NOT NULL, `endEpochDay` INTEGER NOT NULL, `covers` TEXT NOT NULL, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`contractorId`) REFERENCES `contractors`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_warranties_projectId_endEpochDay` ON `warranties` (`projectId`, `endEpochDay`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_warranties_contractorId` ON `warranties` (`contractorId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `maintenance_tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `projectId` INTEGER NOT NULL, `title` TEXT NOT NULL, `everyMonths` INTEGER NOT NULL, `nextEpochDay` INTEGER, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_maintenance_tasks_projectId_nextEpochDay` ON `maintenance_tasks` (`projectId`, `nextEpochDay`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `maintenance_log` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `taskId` INTEGER NOT NULL, `epochDay` INTEGER NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`taskId`) REFERENCES `maintenance_tasks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_maintenance_log_taskId` ON `maintenance_log` (`taskId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `handovers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `workAccountId` INTEGER NOT NULL, `epochDay` INTEGER NOT NULL, `documentsReceived` INTEGER NOT NULL, `notes` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`workAccountId`) REFERENCES `work_accounts`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_handovers_workAccountId` ON `handovers` (`workAccountId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `formulas` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `expression` TEXT NOT NULL, `unit` TEXT NOT NULL, `notes` TEXT NOT NULL DEFAULT '', `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_formulas_name` ON `formulas` (`name`)")
            }
        }

        /** Sync: which records are one, told to all phones; references that wait for their target. */
        val MIGRATION_11_12 = object : androidx.room.migration.Migration(11, 12) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `sync_aliases` ADD COLUMN `told` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE TABLE IF NOT EXISTS `sync_loose` (`tableName` TEXT NOT NULL, `rowId` INTEGER NOT NULL, `columnName` TEXT NOT NULL, `uuid` TEXT NOT NULL, PRIMARY KEY(`tableName`, `rowId`, `columnName`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_sync_loose_uuid` ON `sync_loose` (`uuid`)")
            }
        }

        /** v13: kinds of worker the user names (screens 042/043). Additive column with a default; no data changes. */
        val MIGRATION_12_13 = object : androidx.room.migration.Migration(12, 13) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `workers` ADD COLUMN `trade` TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATIONS = arrayOf<androidx.room.migration.Migration>(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13)
    }
}
