package com.kayx.manager.feature.filebrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineAiMemoryStoreTest {
    @Test fun extractsOnlyExplicitRememberRequests() {
        assertEquals("I prefer Hindi replies", extractExplicitKayXMemoryRequest("Remember that I prefer Hindi replies"))
        assertEquals("phone photos go in DCIM", extractExplicitKayXMemoryRequest("yaad rakhna ki phone photos go in DCIM"))
        assertEquals("मुझे छोटे जवाब पसंद हैं", extractExplicitKayXMemoryRequest("याद रखना कि मुझे छोटे जवाब पसंद हैं"))
    }

    @Test fun extractsCorrectionsOnlyWhenExplicitlyRequested() {
        assertEquals("Use the Downloads folder for exports", extractExplicitKayXCorrection("That was wrong, remember this correction: Use the Downloads folder for exports"))
        assertEquals("Hindi replies should be concise", extractExplicitKayXCorrection("meri correction yaad rakhna: Hindi replies should be concise"))
        assertEquals("फोटो DCIM में सेव होते हैं", extractExplicitKayXCorrection("इस सुधार को याद रखना: फोटो DCIM में सेव होते हैं"))
        assertNull(extractExplicitKayXCorrection("That was wrong, try again"))
        assertNull(extractExplicitKayXCorrection("remember this correction:"))
        assertNull(extractExplicitKayXCorrection("x".repeat(601)))
    }

    @Test fun extractsOnlineSearchOnlyWhenExplicitlyRequested() {
        assertEquals("latest Android updates", extractExplicitOnlineSearchQuery("Google search for latest Android updates"))
        assertEquals("weather in Meerut", extractExplicitOnlineSearchQuery("google par search karo weather in Meerut"))
        assertEquals("Qwen3 1.7B GGUF", extractExplicitOnlineSearchQuery("search online Qwen3 1.7B GGUF"))
        assertNull(extractExplicitOnlineSearchQuery("what is the latest Android version"))
        assertNull(extractExplicitOnlineSearchQuery("search online"))
    }

    @Test fun ignoresOrdinaryChatAndUnsafeOversizedMemoryRequests() {
        assertNull(extractExplicitKayXMemoryRequest("I prefer Hindi replies"))
        assertNull(extractExplicitKayXMemoryRequest("remember"))
        assertNull(extractExplicitKayXMemoryRequest("remember " + "x".repeat(400)))
        assertNull(extractExplicitKayXMemoryRequest("x".repeat(513)))
    }
}
