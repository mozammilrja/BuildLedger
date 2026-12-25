package com.buildledger.app

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.common.Outcome
import com.buildledger.core.common.SystemTimeSource
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.Recorder
import com.buildledger.core.data.repo.SearchRepository
import com.buildledger.core.data.repo.SiteRepository
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.database.entity.SiteLogEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Site diary rules (one entry per day, edits included) and on-device search, through the real repositories. */
@RunWith(AndroidJUnit4::class)
class SiteAndSearchTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = UserPreferencesRepository(ctx)
    private var savedActive = 0L
    private lateinit var db: BuildLedgerDatabase
    private lateinit var site: SiteRepository
    private lateinit var search: SearchRepository
    private var project = 0L
    private val today = LocalDate.now().toEpochDay()

    @Before fun setUp(): Unit = runBlocking {
        savedActive = prefs.current().activeProjectId
        db = Room.inMemoryDatabaseBuilder(ctx, BuildLedgerDatabase::class.java).build()
        val time = SystemTimeSource(); val rec = Recorder(db.siteDao(), time)
        val projects = ProjectRepository(db, db.projectDao(), prefs, rec, time)
        val finance = FinanceRepository(db.projectDao(), db.workforceDao(), db.ledgerDao(), db.materialDao(), db.siteDao(), db.retentionDao(), db.allocationDao(), Dispatchers.Default)
        val ledger = LedgerRepository(db, db.ledgerDao(), finance, rec, time)
        site = SiteRepository(db, db.siteDao(), ledger, rec, time)
        search = SearchRepository(db.siteDao())
        project = (projects.saveProject(ProjectEntity(name = "Diary test", startEpochDay = today - 30, createdAt = 0, updatedAt = 0)) as Outcome.Success).value
    }

    @After fun tearDown(): Unit = runBlocking { db.close(); prefs.setActiveProject(savedActive) }

    private fun log(day: Long, text: String) = SiteLogEntity(projectId = project, epochDay = day, workDone = text, createdAt = 0, updatedAt = 0)

    @Test fun oneEntryPerDay_includingEdits_noCrash(): Unit = runBlocking {
        val a = (site.saveLog(log(today - 1, "North corridor plaster")) as Outcome.Success).value
        val b = (site.saveLog(log(today, "Curing started")) as Outcome.Success).value
        assertTrue(site.saveLog(log(today, "Second entry same day")) is Outcome.Invalid)
        // Editing entry a onto b's date must be refused (it used to crash on the unique index).
        assertTrue(site.saveLog(log(today, "moved").copy(id = a)) is Outcome.Invalid)
        assertTrue(site.saveLog(log(today - 1, "edited text").copy(id = a)) is Outcome.Success)
        assertTrue(site.saveLog(log(today + 1, "future")) is Outcome.Invalid)
        assertTrue(b > 0)
    }

    @Test fun search_findsDiaryByWord(): Unit = runBlocking {
        site.saveLog(log(today, "Plastered the north corridor wall"))
        val hits = search.search("plaster")
        assertEquals(1, hits.size)
        assertEquals(project, hits.single().projectId)
        assertTrue(search.search("marble").isEmpty())
    }
}
