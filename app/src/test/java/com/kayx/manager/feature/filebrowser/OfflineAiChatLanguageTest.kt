package com.kayx.manager.feature.filebrowser

import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineAiChatLanguageTest {
    @Test fun devanagariPromptRequiresHindiAnswer() {
        assertTrue(responseLanguageInstruction("मुझे मेरी फाइल दिखाओ").contains("Hindi using Devanagari"))
    }

    @Test fun romanHindiPromptRequiresHinglishAnswer() {
        assertTrue(responseLanguageInstruction("bhai mujhe file dikhao").contains("natural Hinglish"))
    }

    @Test fun englishPromptUsesEnglish() {
        assertTrue(responseLanguageInstruction("Show my recent files").contains("clear English"))
    }

    @Test fun ordinaryEnglishPronounDoesNotTriggerHinglish() {
        assertTrue(responseLanguageInstruction("Show me my recent files").contains("clear English"))
    }

    @Test fun romanHindiWithEnglishTechnicalWordsUsesHinglish() {
        assertTrue(responseLanguageInstruction("please mujhe phone ki files dikhao").contains("natural Hinglish"))
    }
}
