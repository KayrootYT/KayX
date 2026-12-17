package com.kayx.manager.feature.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class CloudDrivePaginationTest {
    @Test
    fun initialFolderListingIsCappedAtFiveThousandItems() {
        assertEquals(500, cloudPageTakeCount(0, 500, INITIAL_DRIVE_LIST_ITEMS))
        assertEquals(500, cloudPageTakeCount(4_500, 500, INITIAL_DRIVE_LIST_ITEMS))
        assertEquals(0, cloudPageTakeCount(5_000, 500, INITIAL_DRIVE_LIST_ITEMS))
    }

    @Test
    fun pageIsTrimmedToRemainingBoundWithoutExceedingIt() {
        assertEquals(50, cloudPageTakeCount(4_950, 500, INITIAL_DRIVE_LIST_ITEMS))
        assertEquals(0, cloudPageTakeCount(50_000, 500))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativePaginationInputs() {
        cloudPageTakeCount(-1, 100)
    }
}
