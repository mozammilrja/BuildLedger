package com.buildledger.feature.settings

import com.buildledger.core.data.repo.Recorder
import com.buildledger.core.data.repo.SearchResult
import com.buildledger.core.navigation.S031WorkOverview
import com.buildledger.core.navigation.S075PaymentDetail
import com.buildledger.core.navigation.S208PhotoDetailViewer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchRouteTest {
    private fun r(type: String, id: Long) = SearchResult(type, id, 1, "t", "s")
    @Test fun recordTypesOpenTheirScreens() {
        assertEquals(S031WorkOverview(4), searchRoute(r(Recorder.ACCOUNT, 4)))
        assertEquals(S075PaymentDetail(9), searchRoute(r(Recorder.PAYMENT, 9)))
        assertEquals(S208PhotoDetailViewer(2), searchRoute(r(Recorder.ATTACHMENT, 2)))
        assertNull(searchRoute(r(Recorder.ATTENDANCE, 1)))
    }
}
