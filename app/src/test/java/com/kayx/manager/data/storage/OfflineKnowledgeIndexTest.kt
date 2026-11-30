package com.kayx.manager.data.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineKnowledgeIndexTest {
    @Test fun contentMatchesQueryTerms() {
        assertTrue(OfflineKnowledgeIndex.score("invoice amount", "Invoice total amount is 450", "bill.pdf") > 0)
    }

    @Test fun filenameMatchRanksAboveContentOnlyMatch() {
        val filenameMatch = OfflineKnowledgeIndex.score("invoice", "payment details", "invoice-2026.pdf")
        val contentMatch = OfflineKnowledgeIndex.score("invoice", "invoice payment details", "notes.txt")
        assertTrue(filenameMatch > 0)
        assertEquals(3, filenameMatch)
        assertEquals(2, contentMatch)
    }

    @Test fun unrelatedQueryDoesNotMatch() {
        assertEquals(0, OfflineKnowledgeIndex.score("passport", "invoice payment details", "bill.pdf"))
    }
}
