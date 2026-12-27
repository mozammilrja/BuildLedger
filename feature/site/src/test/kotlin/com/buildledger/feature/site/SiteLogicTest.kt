package com.buildledger.feature.site

import com.buildledger.core.database.entity.AttendanceEntity
import com.buildledger.core.database.entity.CuringScheduleEntity
import com.buildledger.core.database.entity.WorkProgressEntity
import com.buildledger.core.model.WorkerKind
import com.buildledger.core.model.WorkerRole
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class SiteLogicTest {
    private val cast = 20_000L
    private fun curing(days: Int = 7, cured: String = "") = CuringScheduleEntity(projectId = 1, element = "Slab", castEpochDay = cast, requiredDays = days, curedDays = cured)

    @Test fun curing_dueWateredDone() {
        assertEquals(CuringMath.State.DUE_TODAY, CuringMath.state(curing(), cast + 1))
        assertEquals(2, CuringMath.dayNumber(curing(), cast + 1))
        assertEquals(CuringMath.State.WATERED_TODAY, CuringMath.state(curing(cured = "${cast + 1}"), cast + 1))
        assertEquals(CuringMath.State.DONE, CuringMath.state(curing(), cast + 7)) // past the required days
        assertEquals(CuringMath.State.DONE, CuringMath.state(curing(days = 2, cured = "$cast,${cast + 1}"), cast + 1))
        assertEquals(setOf(cast, cast + 2), CuringMath.cured(curing(cured = "$cast, ${cast + 2},")))
    }

    @Test fun overallIsAverageOfStages_andCurrentStage() {
        fun st(p: Int, o: Int) = WorkProgressEntity(id = o.toLong() + 1, projectId = 1, stage = "S$o", percent = p, sortOrder = o, updatedAt = 0)
        val s = SiteState(stages = listOf(st(100, 0), st(100, 1), st(85, 2), st(60, 3), st(15, 4), st(0, 5)))
        assertEquals(60, s.overall) // (100+100+85+60+15+0)/6 = 60
        assertEquals(3, s.currentStage)
        assertEquals(0, SiteState().overall)
    }

    @Test fun crewCountsDistinctWorkersPresentByRole() {
        fun a(worker: Long, frac: String, day: Long = cast) = AttendanceEntity(projectId = 1, workAccountId = 1, workerId = worker, epochDay = day, status = com.buildledger.core.model.AttendanceStatus.PRESENT, fraction = BigDecimal(frac),
            dailyRatePaise = 50_000, createdAt = 0, updatedAt = 0)
        val s = SiteState(attendance = listOf(a(1, "1"), a(2, "0.5"), a(3, "0"), a(2, "0.5"), a(4, "1", cast + 1)),
            kinds = mapOf(1L to WorkerKind(WorkerRole.MISTRI), 2L to WorkerKind(WorkerRole.LABOUR), 3L to WorkerKind(WorkerRole.LABOUR)))
        assertEquals(mapOf(WorkerKind(WorkerRole.MISTRI) to 1, WorkerKind(WorkerRole.LABOUR) to 1), s.crewOn(cast))
    }
}
