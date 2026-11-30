package com.kayx.manager.feature.filebrowser

import com.kayx.manager.domain.model.SortBy
import com.kayx.manager.data.storage.Category
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineAssistantParserTest {
    @Test fun recognizesHelloKayWakePhraseAndPrefixedCommands() {
        assertEquals(OfflineAssistantCommand.WakeUp, OfflineAssistantParser.parse("Hello Kay"))
        assertEquals(OfflineAssistantCommand.WakeUp, OfflineAssistantParser.parse("Hey Kaye!"))
        assertEquals(OfflineAssistantCommand.BatteryStatus, OfflineAssistantParser.parse("Hello Kay, battery status"))
        assertEquals(OfflineAssistantCommand.AppUsageReport, OfflineAssistantParser.parse("Hello Kay app usage"))
        assertEquals(OfflineAssistantCommand.AppPermissionAudit, OfflineAssistantParser.parse("Hello Kay, suspicious apps"))
    }

    @Test fun parsesDeviceInsightCommands() {
        assertEquals(OfflineAssistantCommand.BatteryStatus, OfflineAssistantParser.parse("battery kitni hai"))
        assertEquals(OfflineAssistantCommand.AppUsageReport, OfflineAssistantParser.parse("app usage report"))
        assertEquals(OfflineAssistantCommand.AppPermissionAudit, OfflineAssistantParser.parse("app risk scan"))
    }

    @Test fun parsesNaturalLanguageJarvisDeviceAliases() {
        assertEquals(OfflineAssistantCommand.BatteryStatus, OfflineAssistantParser.parse("Hello Kay, battery kitni bachi hai"))
        assertEquals(OfflineAssistantCommand.BatteryStatus, OfflineAssistantParser.parse("show battery"))
        assertEquals(OfflineAssistantCommand.AppUsageReport, OfflineAssistantParser.parse("Hey Kay, kaun si apps zyada use hui"))
        assertEquals(OfflineAssistantCommand.AppUsageReport, OfflineAssistantParser.parse("most used apps"))
        assertEquals(OfflineAssistantCommand.AppPermissionAudit, OfflineAssistantParser.parse("check app permissions"))
        assertEquals(OfflineAssistantCommand.StorageSummary, OfflineAssistantParser.parse("storage kitni khali hai"))
        assertEquals(OfflineAssistantCommand.StorageSummary, OfflineAssistantParser.parse("फोन में कितनी जगह खाली है"))
    }

    @Test fun parsesSearchAndNavigationCommands() {
        assertEquals(OfflineAssistantCommand.Search("family photos"), OfflineAssistantParser.parse("Search family photos"))
        assertEquals(OfflineAssistantCommand.OpenFolder("Download"), OfflineAssistantParser.parse("open folder Download"))
        assertEquals(OfflineAssistantCommand.OpenItem("report.pdf"), OfflineAssistantParser.parse("open report.pdf"))
        assertEquals(OfflineAssistantCommand.SearchContent("invoice"), OfflineAssistantParser.parse("search content invoice"))
        assertEquals(OfflineAssistantCommand.GoBack, OfflineAssistantParser.parse("go back"))
        assertEquals(OfflineAssistantCommand.GoUp, OfflineAssistantParser.parse("upar jao"))
    }

    @Test fun parsesFileManagerCommands() {
        assertEquals(OfflineAssistantCommand.ShowHidden(true), OfflineAssistantParser.parse("show hidden files"))
        assertEquals(OfflineAssistantCommand.Sort(SortBy.SIZE), OfflineAssistantParser.parse("sort by size"))
        assertEquals(OfflineAssistantCommand.SelectAll, OfflineAssistantParser.parse("select all"))
        assertEquals(OfflineAssistantCommand.SelectName("report.pdf"), OfflineAssistantParser.parse("select report.pdf"))
        assertEquals(OfflineAssistantCommand.Copy(true), OfflineAssistantParser.parse("cut"))
        assertEquals(OfflineAssistantCommand.Paste, OfflineAssistantParser.parse("paste here"))
    }

    @Test fun parsesCreateRenameDeleteAndUndo() {
        assertEquals(OfflineAssistantCommand.NewFolder("Work Files"), OfflineAssistantParser.parse("new folder Work Files"))
        assertEquals(OfflineAssistantCommand.NewFile("notes.txt"), OfflineAssistantParser.parse("new file notes.txt"))
        assertEquals(OfflineAssistantCommand.RenameSelected("renamed.pdf"), OfflineAssistantParser.parse("rename selected to renamed.pdf"))
        assertEquals(OfflineAssistantCommand.DeleteSelected, OfflineAssistantParser.parse("delete selected"))
        assertEquals(OfflineAssistantCommand.Undo, OfflineAssistantParser.parse("undo"))
        assertEquals(OfflineAssistantCommand.ZipSelected, OfflineAssistantParser.parse("zip selected"))
        assertEquals(OfflineAssistantCommand.SelectPattern("*.jpg"), OfflineAssistantParser.parse("select pattern *.jpg"))
        assertEquals(OfflineAssistantCommand.Extract("archive.zip"), OfflineAssistantParser.parse("extract archive.zip"))
    }

    @Test fun parsesDirectNamedFileOperations() {
        assertEquals(OfflineAssistantCommand.RenameItem("report.pdf", "invoice.pdf"), OfflineAssistantParser.parse("rename report.pdf to invoice.pdf"))
        assertEquals(OfflineAssistantCommand.DeleteItem("old.txt"), OfflineAssistantParser.parse("delete old.txt"))
        assertEquals(OfflineAssistantCommand.DeleteItem("old.txt"), OfflineAssistantParser.parse("old.txt delete karo"))
        assertEquals(OfflineAssistantCommand.RenameItem("report.pdf", "invoice.pdf"), OfflineAssistantParser.parse("report.pdf ka naam invoice.pdf karo"))
        assertEquals(OfflineAssistantCommand.TransferItem("report.pdf", "Backup", false), OfflineAssistantParser.parse("report.pdf ko Backup mein copy karo"))
        assertEquals(OfflineAssistantCommand.TransferItem("report.pdf", "Backup", false), OfflineAssistantParser.parse("copy report.pdf to Backup"))
        assertEquals(OfflineAssistantCommand.TransferItem("report.pdf", "Documents", true), OfflineAssistantParser.parse("move report.pdf to Documents"))
        assertEquals(OfflineAssistantCommand.TransferSelected("Backup", false), OfflineAssistantParser.parse("copy selected files to Backup"))
        assertEquals(OfflineAssistantCommand.TransferSelected("Documents", true), OfflineAssistantParser.parse("selected files ko Documents mein move karo"))
        assertEquals(OfflineAssistantCommand.PreviewOrganize(Category.IMAGES, "/storage/emulated/0/Pictures/Sorted", true), OfflineAssistantParser.parse("move images to /storage/emulated/0/Pictures/Sorted"))
    }

    @Test fun parsesOfflineRecoveryCommands() {
        assertEquals(OfflineAssistantCommand.ShowLastScan, OfflineAssistantParser.parse("show last scan"))
        assertEquals(OfflineAssistantCommand.TransferRecoveryStatus, OfflineAssistantParser.parse("transfer status"))
        assertEquals(OfflineAssistantCommand.TransferRecoveryStatus, OfflineAssistantParser.parse("transfer ki sthiti"))
        assertEquals(OfflineAssistantCommand.AcknowledgeTransferRecovery, OfflineAssistantParser.parse("acknowledge transfer recovery"))
    }

    @Test fun parsesWholeStorageInventoryCommands() {
        assertEquals(OfflineAssistantCommand.ScanStorage, OfflineAssistantParser.parse("scan storage"))
        assertEquals(OfflineAssistantCommand.ResumeStorageScan, OfflineAssistantParser.parse("resume scan"))
        assertEquals(OfflineAssistantCommand.FindLargeFiles, OfflineAssistantParser.parse("find large files"))
        assertEquals(OfflineAssistantCommand.FindOldFiles, OfflineAssistantParser.parse("purani files dhundo"))
        assertEquals(OfflineAssistantCommand.FindDuplicates, OfflineAssistantParser.parse("find duplicates"))
        assertEquals(OfflineAssistantCommand.CancelStorageScan, OfflineAssistantParser.parse("cancel scan"))
        assertEquals(OfflineAssistantCommand.FindLargeFiles, OfflineAssistantParser.parse("बड़ी फाइलें खोजो"))
    }

    @Test fun parsesCategoryAndFolderSizeCommands() {
        assertEquals(OfflineAssistantCommand.FindCategory(Category.IMAGES), OfflineAssistantParser.parse("find photos"))
        assertEquals(OfflineAssistantCommand.FindCategory(Category.VIDEOS), OfflineAssistantParser.parse("find videos"))
        assertEquals(OfflineAssistantCommand.FindCategory(Category.AUDIO), OfflineAssistantParser.parse("find audio"))
        assertEquals(OfflineAssistantCommand.FindCategory(Category.DOCUMENTS), OfflineAssistantParser.parse("find documents"))
        assertEquals(OfflineAssistantCommand.FindCategory(Category.APKS), OfflineAssistantParser.parse("find apks"))
        assertEquals(OfflineAssistantCommand.FolderSize("Download"), OfflineAssistantParser.parse("folder size Download"))
        assertEquals(OfflineAssistantCommand.FolderSize("DCIM"), OfflineAssistantParser.parse("folder ka size DCIM"))
    }

    @Test fun parsesPreviewFirstOrganizationCommands() {
        assertEquals(
            OfflineAssistantCommand.PreviewOrganize(Category.IMAGES, "/storage/emulated/0/Pictures/Sorted Photos"),
            OfflineAssistantParser.parse("organize photos to /storage/emulated/0/Pictures/Sorted Photos")
        )
        assertEquals(
            OfflineAssistantCommand.PreviewOrganize(Category.DOCUMENTS, "/storage/emulated/0/Documents"),
            OfflineAssistantParser.parse("organize docs to /storage/emulated/0/Documents")
        )
        assertEquals(
            OfflineAssistantCommand.PreviewOrganize(Category.IMAGES, "/storage/emulated/0/Pictures/Sorted", true),
            OfflineAssistantParser.parse("move images to /storage/emulated/0/Pictures/Sorted")
        )
        assertNull(OfflineAssistantParser.parse("organize everything to /storage/emulated/0"))
        assertNull(OfflineAssistantParser.parse("organize images"))
    }

    @Test fun parsesStorageToolNavigationCommands() {
        assertEquals(OfflineAssistantCommand.OpenRecycleBin, OfflineAssistantParser.parse("open recycle bin"))
        assertEquals(OfflineAssistantCommand.OpenTags, OfflineAssistantParser.parse("tags kholo"))
        assertEquals(OfflineAssistantCommand.OpenPrivateSpace, OfflineAssistantParser.parse("open private space"))
        assertEquals(OfflineAssistantCommand.TagSelected, OfflineAssistantParser.parse("tag selected"))
        assertEquals(OfflineAssistantCommand.OpenNetworkStorage, OfflineAssistantParser.parse("open network storage"))
        assertEquals(OfflineAssistantCommand.InspectApk("system.apk"), OfflineAssistantParser.parse("inspect apk system.apk"))
        assertEquals(OfflineAssistantCommand.BrowseArchive("backup.zip"), OfflineAssistantParser.parse("browse archive backup.zip"))
    }

    @Test fun validatesModelSuggestedActionsThroughAllowListedParser() {
        assertEquals(OfflineAssistantCommand.DeleteSelected, parseOfflineAiActionSuggestion("KAYX_COMMAND: delete selected"))
        assertEquals(OfflineAssistantCommand.FindCategory(Category.IMAGES), parseOfflineAiActionSuggestion("KAYX_COMMAND: find photos"))
        assertNull(parseOfflineAiActionSuggestion("KAYX_COMMAND: run shell rm -rf /"))
        assertNull(parseOfflineAiActionSuggestion("Here is a normal answer without an action."))
        assertNull(parseOfflineAiActionSuggestion("KAYX_COMMAND: " + "x".repeat(600)))
    }

    @Test fun rejectsEmptyOversizedAndUnknownCommands() {
        assertNull(OfflineAssistantParser.parse(""))
        assertNull(OfflineAssistantParser.parse("do something magical"))
        assertNull(OfflineAssistantParser.parse("x".repeat(513)))
        assertEquals(OfflineAssistantCommand.GoBack, OfflineAssistantParser.parse("वापस जाओ"))
        assertEquals(OfflineAssistantCommand.ShowHidden(true), OfflineAssistantParser.parse("छिपी फाइलें दिखाओ"))
    }

    @Test fun actionBridgeProducesHumanReadablePreviewsWithoutLeakingCommandSyntax() {
        assertEquals("मैं report.pdf को Backup में ले जाने की तैयारी कर रहा हूँ।",
            offlineAssistantActionSummary(OfflineAssistantCommand.TransferItem("report.pdf", "Backup", true)))
        assertEquals("मैं report.pdf की कॉपी Backup में बनाने की तैयारी कर रहा हूँ।",
            offlineAssistantActionSummary(OfflineAssistantCommand.TransferItem("report.pdf", "Backup", false)))
        assertEquals("मैं report.pdf का नाम invoice.pdf करने की तैयारी कर रहा हूँ।",
            offlineAssistantActionSummary(OfflineAssistantCommand.RenameItem("report.pdf", "invoice.pdf")))
        assertEquals("मैं old.txt को हटाने की तैयारी कर रहा हूँ।",
            offlineAssistantActionSummary(OfflineAssistantCommand.DeleteItem("old.txt")))
        assertEquals("मुझे यह PDF ढूँढने में मदद करें।",
            offlineAssistantUserFacingText("मुझे यह PDF ढूँढने में मदद करें।\\nKAYX_COMMAND: open report.pdf"))
    }

}
