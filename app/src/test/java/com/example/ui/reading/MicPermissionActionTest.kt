package com.example.ui.reading

import org.junit.Assert.assertEquals
import org.junit.Test

class MicPermissionActionTest {

    @Test
    fun `requests permission before denial or while rationale is available`() {
        assertEquals(MicPermissionAction.REQUEST, micPermissionAction(wasDenied = false, shouldShowRationale = false))
        assertEquals(MicPermissionAction.REQUEST, micPermissionAction(wasDenied = true, shouldShowRationale = true))
    }

    @Test
    fun `opens app settings after a denial without rationale`() {
        assertEquals(MicPermissionAction.OPEN_SETTINGS, micPermissionAction(wasDenied = true, shouldShowRationale = false))
    }
}
