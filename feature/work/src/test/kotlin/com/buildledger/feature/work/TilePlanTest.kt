package com.buildledger.feature.work

import com.buildledger.core.database.entity.RoomEntity
import com.buildledger.core.database.entity.TileRoomEntryEntity
import com.buildledger.core.model.TileSurface
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

/** All the tiles in the house: floors in every room, walls where water or cooking is, and what is laid of them. */
class TilePlanTest {
    private fun room(id: Long, name: String, type: String = "Room") = RoomEntity(id = id, floorId = 1, name = name, roomType = type, createdAt = 0)
    private fun tiles(room: Long?, name: String, on: TileSurface, area: String, status: String = "Planned") = TileRoomEntryEntity(id = area.length + (room ?: 0) * 10, projectId = 1, roomId = room, roomName = name, surface = on, areaSqFt = BigDecimal(area), wastagePercent = BigDecimal.TEN, boxes = 1, status = status, createdAt = 0)
    private val house = listOf(room(1, "Hall"), room(2, "Kitchen"), room(3, "Attached", "Bathroom"), room(4, "Bedroom 1"))
    private fun missing(vararg e: TileRoomEntryEntity) = TilePlan.of(e.toList(), house).missing.map { (r, s) -> "${r.name} ${s.label}" }

    @Test fun whatIsNotInTheListYet() {
        assertEquals("floors everywhere, walls in kitchen and bath", listOf("Hall Floor", "Kitchen Floor", "Kitchen Wall", "Attached Floor", "Attached Wall", "Bedroom 1 Floor"), missing())
        assertEquals("by room, or by the same name typed", listOf("Kitchen Floor", "Attached Floor", "Attached Wall", "Bedroom 1 Floor"), missing(tiles(1, "Hall", TileSurface.FLOOR, "120"), tiles(null, " kitchen ", TileSurface.WALL, "200")))
        assertEquals(emptyList<Any>(), TilePlan.of(emptyList(), emptyList()).missing)
    }

    @Test fun onlyWhatIsPlannedHasToBeBought() {
        val ivory = com.buildledger.core.database.entity.TileCatalogEntity(id = 7, name = "Ivory", lengthMm = 600, widthMm = 600, piecesPerBox = 4, ratePerBoxPaise = 92_000, createdAt = 0); fun e(status: String, boxes: Int, tile: Long? = 7) = tiles(1, "Hall", TileSurface.FLOOR, "120", status).copy(boxes = boxes, tileId = tile)
        assertEquals(com.buildledger.core.model.Money.rupees(4_600), TilePlan.of(listOf(e("Planned", 5), e("Material on site", 9), e("In progress", 9), e("Laid", 9), e("Planned", 9, null)), house, listOf(ivory)).toBuy)
    }

    @Test fun onlyLaidIsDone_and100OnlyWhenAllIs() {
        val hall = tiles(1, "Hall", TileSurface.FLOOR, "120", "Laid"); val wall = tiles(2, "Kitchen", TileSurface.WALL, "200", "In progress"); val p = TilePlan(listOf(hall, wall)); assertEquals(BigDecimal(320), p.area); assertEquals(BigDecimal(120), p.laid); assertEquals(37, p.percent)
        assertEquals(99, TilePlan(listOf(tiles(1, "Hall", TileSurface.FLOOR, "9999", "Laid"), tiles(1, "Hall", TileSurface.SKIRTING, "1"))).percent); assertEquals(100, TilePlan(listOf(hall, wall.copy(status = "Laid"))).percent); assertEquals(0, TilePlan().percent)
    }
}

/** What one sq ft costs with everything. */
class PerUnitPriceTest {
    private fun work(percent: Int, total: Long, toCome: Long = 0, size: String? = null, unit: String? = null, pricing: com.buildledger.core.model.PricingMethod = com.buildledger.core.model.PricingMethod.DAILY_WAGE, early: Int = 0) = CategoryWork(
        com.buildledger.core.database.entity.WorkAccountEntity(id = 1, projectId = 1, categoryId = 1, code = "T", name = "Tiles", pricing = pricing, createdAt = 0, updatedAt = 0),
        com.buildledger.core.finance.WorkShare(materials = com.buildledger.core.model.Money.rupees(total), percent = percent, toCome = com.buildledger.core.finance.StillToCome(materials = com.buildledger.core.model.Money.rupees(toCome)), tooEarly = early), emptyList(), emptyList(), size?.let(::BigDecimal), unit)
    private fun category(vararg w: CategoryWork) = CategoryState(com.buildledger.core.database.entity.WorkCategoryEntity(id = 1, name = "Tiles", icon = "texture", defaultPricing = com.buildledger.core.model.PricingMethod.AREA), w.toList())
    private fun rupees(v: String) = com.buildledger.core.model.Money.ofRupees(BigDecimal(v))

    @Test fun finishedItIsTheRealPrice_beforeThatTheProbableOne() {
        assertEquals(rupees("90"), category(work(100, 10_800, size = "120", unit = "sq ft")).perUnit(BigDecimal(120))); assertEquals("not 90, which would look cheap", rupees("217.5"), category(work(40, 10_800, 15_300, "120", "sq ft")).perUnit(BigDecimal(120)))
        assertEquals("hardly begun: nothing is said", null, category(work(5, 900, early = 1)).perUnit(BigDecimal(120))); assertEquals("at a rate, what is measured is what was done", rupees("81.85"), category(work(50, 229_910, 9_000, "2809", "sq ft", com.buildledger.core.model.PricingMethod.AREA)).perUnit(BigDecimal(2809)))
        assertEquals(null, category(work(100, 0)).perUnit(BigDecimal(120))); assertEquals(null, category(work(100, 10)).perUnit(BigDecimal.ZERO))
    }

    @Test fun theSize_isMeasured_orComesFromTheListOfTiles() {
        val a = work(100, 1, size = "120", unit = "sq ft"); assertEquals(BigDecimal(120) to "sq ft", category(a).size()); assertEquals("different units can't be added", null, category(a, work(100, 1, size = "9", unit = "rft")).size()); assertEquals("one isn't measured", null, category(a, work(100, 1)).size())
        assertEquals(BigDecimal(480) to "sq ft", category(work(40, 1)).size(BigDecimal(480))); assertEquals("measured counts first", BigDecimal(120) to "sq ft", category(a).size(BigDecimal(480))); assertEquals(null, category().size(BigDecimal(480)))
    }
}
