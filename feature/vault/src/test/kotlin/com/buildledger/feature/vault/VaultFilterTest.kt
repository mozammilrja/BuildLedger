package com.buildledger.feature.vault

import com.buildledger.core.database.entity.AttachmentEntity
import com.buildledger.core.model.AttachmentKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class VaultFilterTest {
    private fun photo(tags: String, day: LocalDate, caption: String = "") = AttachmentEntity(projectId = 1, kind = AttachmentKind.PHOTO, relativePath = "p", originalName = "p.jpg",
        mimeType = "image/jpeg", sizeBytes = 1, sha256 = "x", caption = caption, tags = tags, takenAt = day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), createdAt = 0)
    private val d = LocalDate.of(2026, 12, 20)

    @Test fun roundTrip_andInactiveByDefault() {
        val f = VaultFilter("Plastering", d.toEpochDay(), d.plusDays(2).toEpochDay())
        assertEquals(f, VaultFilter.decode(f.encode()))
        assertFalse(VaultFilter.decode("").active); assertFalse(VaultFilter.decode(null).active)
    }

    @Test fun matchesTagExactly_andDateRangeInclusive() {
        val f = VaultFilter("Plastering", d.toEpochDay(), d.toEpochDay())
        assertTrue(f.matches(photo("Plastering,Account D", d)))
        assertFalse(f.matches(photo("Plastering", d.plusDays(1))))
        assertFalse(f.matches(photo("Painting", d)))
        assertTrue(VaultFilter("Defect").matches(photo("", d, caption = "Defect near beam")))
    }
}
