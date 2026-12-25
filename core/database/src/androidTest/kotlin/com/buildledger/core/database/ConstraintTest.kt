package com.buildledger.core.database

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.database.entity.AttendanceEntity
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.RateHistoryEntity
import com.buildledger.core.database.entity.WorkAccountEntity
import com.buildledger.core.database.entity.WorkCategoryEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.model.AttendanceStatus
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.WorkerRole
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigDecimal

@RunWith(AndroidJUnit4::class)
class ConstraintTest {
    private lateinit var db: BuildLedgerDatabase
    private var project = 0L; private var account = 0L; private var worker = 0L

    @Before fun setUp(): Unit = runBlocking {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, BuildLedgerDatabase::class.java).build()
        project = db.projectDao().insert(ProjectEntity(name = "P", startEpochDay = 0, createdAt = 0, updatedAt = 0))
        val cat = db.projectDao().insertCategory(WorkCategoryEntity(name = "Labour", icon = "engineering", defaultPricing = PricingMethod.DAILY_WAGE))
        account = db.projectDao().insertAccount(WorkAccountEntity(projectId = project, categoryId = cat, code = "A", name = "Labour", pricing = PricingMethod.DAILY_WAGE, createdAt = 0, updatedAt = 0))
        worker = db.workforceDao().insertWorker(WorkerEntity(name = "Ramesh", role = WorkerRole.MISTRI, createdAt = 0, updatedAt = 0))
        db.workforceDao().insertRate(RateHistoryEntity(workerId = worker, dailyRatePaise = 80_000, effectiveFromEpochDay = 0, createdAt = 0))
    }
    @After fun tearDown() = db.close()

    private fun attendance(day: Long) = AttendanceEntity(projectId = project, workerId = worker, workAccountId = account, epochDay = day,
        status = AttendanceStatus.HALF_DAY, fraction = BigDecimal("0.5"), dailyRatePaise = 80_000, createdAt = 0, updatedAt = 0)

    @Test fun decimalsAreStoredExactly(): Unit = runBlocking {
        db.workforceDao().insertAttendance(listOf(attendance(1)))
        assertEquals(BigDecimal("0.5"), db.workforceDao().forAccount(account).single().fraction)
    }

    @Test fun duplicateAttendanceForSameDay_isRejected(): Unit = runBlocking {
        db.workforceDao().insertAttendance(listOf(attendance(1)))
        try { db.workforceDao().insertAttendance(listOf(attendance(1))); fail("duplicate allowed") } catch (e: SQLiteConstraintException) { }
    }

    @Test fun workerWithAttendance_cannotBeDeletedAlone(): Unit = runBlocking {
        db.workforceDao().insertAttendance(listOf(attendance(1)))
        try {
            db.withTransaction { db.openHelper.writableDatabase.execSQL("DELETE FROM workers WHERE id = $worker") }
            fail("orphaned attendance allowed")
        } catch (e: SQLiteConstraintException) { }
        assertEquals(1, db.workforceDao().forAccount(account).size)
    }

    @Test fun deletingProject_cascadesEverything(): Unit = runBlocking {
        db.workforceDao().insertAttendance(listOf(attendance(1), attendance(2)))
        db.projectDao().deleteProjectCascade(project)
        assertTrue(db.workforceDao().forAccount(account).isEmpty())
        assertTrue(db.projectDao().observeActive().first().isEmpty())
    }

    @Test fun rateOn_returnsHistoricalRate(): Unit = runBlocking {
        db.workforceDao().insertRate(RateHistoryEntity(workerId = worker, dailyRatePaise = 90_000, effectiveFromEpochDay = 100, createdAt = 0))
        assertEquals(80_000L, db.workforceDao().rateOn(worker, 99)!!.dailyRatePaise)
        assertEquals(90_000L, db.workforceDao().rateOn(worker, 100)!!.dailyRatePaise)
    }
}
