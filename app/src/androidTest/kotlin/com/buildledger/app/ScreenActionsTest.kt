package com.buildledger.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.buildledger.core.common.TimeSource
import com.buildledger.core.data.ocr.OcrService
import com.buildledger.core.data.prefs.UserPreferencesRepository
import com.buildledger.core.data.repo.FinanceRepository
import com.buildledger.core.data.repo.LedgerRepository
import com.buildledger.core.data.repo.ProjectRepository
import com.buildledger.core.data.repo.SiteRepository
import com.buildledger.core.data.repo.VaultRepository
import com.buildledger.core.data.repo.WorkforceRepository
import com.buildledger.core.common.Outcome
import com.buildledger.core.database.BuildLedgerDatabase
import com.buildledger.core.database.entity.ProjectEntity
import com.buildledger.core.model.Money
import com.buildledger.feature.importer.ImportSession
import com.buildledger.feature.importer.ImportViewModel
import com.buildledger.feature.ledger.LedgerData
import com.buildledger.feature.ledger.LedgerViewModel
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate
import javax.inject.Inject

/**
 * Actions whose screen does not display the ViewModel's live state (222 bill scanner, 087 budgets). Like those screens, nothing
 * collects the state here; the action must still find the active project.
 */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class ScreenActionsTest {
    @get:Rule val hilt = HiltAndroidRule(this)
    @Inject lateinit var db: BuildLedgerDatabase
    @Inject lateinit var prefs: UserPreferencesRepository
    @Inject lateinit var session: ImportSession
    @Inject lateinit var projects: ProjectRepository
    @Inject lateinit var workforce: WorkforceRepository
    @Inject lateinit var finance: FinanceRepository
    @Inject lateinit var ledger: LedgerRepository
    @Inject lateinit var site: SiteRepository
    @Inject lateinit var vault: VaultRepository
    @Inject lateinit var ocr: OcrService
    @Inject lateinit var ledgerData: LedgerData
    @Inject lateinit var time: TimeSource
    private var before = 0L
    private var project = 0L

    @Before fun setUp(): Unit = runBlocking {
        hilt.inject(); before = prefs.current().activeProjectId
        project = (projects.saveProject(ProjectEntity(name = "Screen actions ${System.nanoTime()}", startEpochDay = LocalDate.now().toEpochDay(), createdAt = 0, updatedAt = 0)) as Outcome.Success).value
        projects.setActive(project)
    }
    @After fun tearDown(): Unit = runBlocking { projects.deleteProject(project); prefs.setActiveProject(before) }

    private fun <T> onMain(block: () -> T): T { var r: Result<T>? = null; InstrumentationRegistry.getInstrumentation().runOnMainSync { r = runCatching(block) }; return r!!.getOrThrow() }

    @Test fun scanner_storesAndReadsTheBill(): Unit = runBlocking {
        val bill = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "scan_test.png")
        val bmp = Bitmap.createBitmap(1200, 1000, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { drawColor(Color.WHITE); val p = Paint().apply { color = Color.BLACK; textSize = 52f; isAntiAlias = true }
            listOf("SYNTHETIC TRADERS", "Bill No: TST-1042", "Date: 12/12/2026", "Total: Rs. 22,400.00").forEachIndexed { i, t -> drawText(t, 80f, 150f + i * 150, p) } }
        bill.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val vm = onMain { ImportViewModel(session, projects, workforce, finance, ledger, workforce, site, vault, ocr, time) }
        val done = CompletableDeferred<Pair<Long, Boolean>>()
        onMain { vm.scan(bill) { id, readable -> done.complete(id to readable) } }
        val (id, readable) = withTimeout(20_000) { done.await() }
        assertTrue("stored", id > 0); assertTrue("readable", readable)
        assertEquals(Money(22_400_00), session.ocr.value?.total?.value)
    }

    @Test fun categoryBudget_isSaved(): Unit = runBlocking {
        val category = db.openHelper.readableDatabase.query("SELECT MIN(id) FROM work_categories").use { it.moveToFirst(); it.getLong(0) }
        val vm = onMain { LedgerViewModel(ledgerData, ledger, projects, finance, time) }
        val done = CompletableDeferred<Unit>()
        onMain { vm.setBudget(category, Money(50_000_00)) { done.complete(Unit) } }
        withTimeout(10_000) { done.await() }
        assertEquals(50_000_00L, db.openHelper.readableDatabase.query("SELECT amountPaise FROM budgets WHERE projectId=$project AND categoryId=$category").use { it.moveToFirst(); it.getLong(0) })
    }
}
