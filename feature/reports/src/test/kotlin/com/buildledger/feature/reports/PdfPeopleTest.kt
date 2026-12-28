package com.buildledger.feature.reports

import com.buildledger.core.database.entity.WorkCategoryEntity
import com.buildledger.core.database.entity.WorkerEntity
import com.buildledger.core.model.PricingMethod
import com.buildledger.core.model.WorkerRole
import org.junit.Assert.assertEquals
import org.junit.Test

/** Whom the payment PDF is about, and what the page says about it. */
class PdfPeopleTest {
    private fun worker(id: Long, name: String) = WorkerEntity(id = id, name = name, role = WorkerRole.MISTRI, createdAt = 0, updatedAt = 0)
    private val ganesh = worker(1, "Ganesh"); private val suresh = worker(2, "Suresh")
    private val tiles = WorkCategoryEntity(id = 7, name = "Tiles", icon = "grid_on", defaultPricing = PricingMethod.AREA); private val people = PdfPeople(null, listOf(ganesh, suresh), true, listOf(tiles), mapOf(1L to setOf(7L), 2L to emptySet()))

    @Test fun oneKindOfWork_hasItsOwnPeople() { assertEquals(7L, people.counts(7)); assertEquals(listOf(ganesh), people.on(7)); assertEquals(listOf(ganesh, suresh), people.on(0)) }

    /** Seen on the owner's phone on 27/12/2026: "All workers (0)" above a summary of three. */
    @Test fun aKindOfWorkNobodyHasWorkedForYet_countsEverybody() { assertEquals(0L, people.counts(9)); assertEquals(listOf(ganesh, suresh), people.on(9)) }
}
