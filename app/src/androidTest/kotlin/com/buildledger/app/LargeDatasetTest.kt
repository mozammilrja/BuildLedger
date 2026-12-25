package com.buildledger.app

import android.util.Log
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.database.BuildLedgerDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.system.measureTimeMillis

/** Two years of site records through Room and the engine, in memory. Times go to logcat, tag BLPerf. */
@RunWith(AndroidJUnit4::class)
class LargeDatasetTest {
    @Test fun twoYearsOfAttendanceAndPayments(): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, BuildLedgerDatabase::class.java).build()
        val sql = db.openHelper.writableDatabase
        sql.execSQL("INSERT INTO projects (id,name,location,clientName,projectType,startEpochDay,budgetPaise,floorsPlanned,status,notes,createdAt,updatedAt) VALUES (1,'P','','','New house',20000,0,1,'IN_PROGRESS','',0,0)")
        sql.execSQL("INSERT INTO work_categories (id,name,icon,defaultPricing,defaultUnit,isCustom,sortOrder,groupName) VALUES (1,'Labour','engineering','DAILY_WAGE','',0,1,'Other work')")
        sql.execSQL("INSERT INTO work_accounts (id,projectId,categoryId,code,name,pricing,unitRatePaise,unit,contractAmountPaise,scopeLabel,status,progressPercent,notes,createdAt,updatedAt) VALUES (1,1,1,'A','Labour','DAILY_WAGE',0,'',0,'','ACTIVE',0,'',0,0)")
        for (w in 1..20) sql.execSQL("INSERT INTO workers (id,name,phone,role,wageBasis,isActive,deactivatedReason,notes,createdAt,updatedAt) VALUES ($w,'W$w','','LABOUR','DAILY',1,'','',0,0)")
        val insert = measureTimeMillis {
            sql.beginTransaction()
            for (d in 0 until 730) for (w in 1..20) sql.execSQL("INSERT INTO attendance (projectId,workerId,workAccountId,epochDay,status,fraction,wageBasis,hours,overtimeHours,dailyRatePaise,hourlyRatePaise,overtimeRatePerHourPaise,includedInContract,note,createdAt,updatedAt) VALUES (1,$w,1,${20000 + d},'PRESENT','1','DAILY','0','0',50000,0,0,0,'',0,0)")
            for (p in 1..5000) sql.execSQL("INSERT INTO payments (projectId,workAccountId,type,amountPaise,epochDay,mode,reference,payeeName,verification,notes,createdAt,updatedAt,deleteReason) VALUES (1,1,'PAYMENT',100000,${20000 + p % 730},'CASH','','','VERIFIED','',0,0,'')")
            sql.setTransactionSuccessful(); sql.endTransaction()
        }
        val finance = FinanceRepository(db.projectDao(), db.workforceDao(), db.ledgerDao(), db.materialDao(), db.siteDao(), db.retentionDao(), db.allocationDao(), Dispatchers.Default)
        repeat(3) { i ->
            val ms = measureTimeMillis {
                val s = finance.observeFinance(1).first().summary
                assertEquals(730L * 20 * 50_000, s.totalCost.paise); assertEquals(5_000L * 100_000, s.totalPaid.paise)
            }
            Log.i("BLPerf", "observeFinance 14,600 attendance + 5,000 payments run ${i + 1}: $ms ms (insert $insert ms)")
        }
        db.close()
    }
}
