package com.kayx.manager.feature.filebrowser

import com.kayx.manager.domain.model.SortBy
import com.kayx.manager.data.storage.Category
import java.util.Locale

/** Deterministic local command grammar; it never calls a hosted model or executes arbitrary shell text. */
sealed interface OfflineAssistantCommand {
    data object WakeUp : OfflineAssistantCommand
    data object Help : OfflineAssistantCommand
    data object BatteryStatus : OfflineAssistantCommand
    data object AppUsageReport : OfflineAssistantCommand
    data object AppPermissionAudit : OfflineAssistantCommand
    data class Search(val query: String) : OfflineAssistantCommand
    data class SearchContent(val query: String) : OfflineAssistantCommand
    data class OpenFolder(val name: String) : OfflineAssistantCommand
    data class OpenItem(val name: String) : OfflineAssistantCommand
    data object GoBack : OfflineAssistantCommand
    data object GoUp : OfflineAssistantCommand
    data object Refresh : OfflineAssistantCommand
    data class ShowHidden(val visible: Boolean) : OfflineAssistantCommand
    data class Sort(val by: SortBy) : OfflineAssistantCommand
    data object SelectAll : OfflineAssistantCommand
    data object ClearSelection : OfflineAssistantCommand
    data class SelectName(val name: String) : OfflineAssistantCommand
    data class Copy(val cut: Boolean) : OfflineAssistantCommand
    data object Paste : OfflineAssistantCommand
    data class NewFolder(val name: String) : OfflineAssistantCommand
    data class NewFile(val name: String) : OfflineAssistantCommand
    data class RenameSelected(val newName: String) : OfflineAssistantCommand
    data class RenameItem(val currentName: String, val newName: String) : OfflineAssistantCommand
    data class DeleteItem(val name: String) : OfflineAssistantCommand
    data class TransferItem(val name: String, val destinationName: String, val move: Boolean) : OfflineAssistantCommand
    data class TransferSelected(val destinationName: String, val move: Boolean) : OfflineAssistantCommand
    data object DeleteSelected : OfflineAssistantCommand
    data object Undo : OfflineAssistantCommand
    data object ZipSelected : OfflineAssistantCommand
    data object ShareSelected : OfflineAssistantCommand
    data object InvertSelection : OfflineAssistantCommand
    data class SelectPattern(val pattern: String) : OfflineAssistantCommand
    data class Extract(val name: String) : OfflineAssistantCommand
    data object BookmarkCurrent : OfflineAssistantCommand
    data object ToggleDualPane : OfflineAssistantCommand
    data object StorageSummary : OfflineAssistantCommand
    data object OpenRecycleBin : OfflineAssistantCommand
    data object OpenTags : OfflineAssistantCommand
    data object OpenPrivateSpace : OfflineAssistantCommand
    data object TagSelected : OfflineAssistantCommand
    data object OpenNetworkStorage : OfflineAssistantCommand
    data class InspectApk(val name: String) : OfflineAssistantCommand
    data class BrowseArchive(val name: String) : OfflineAssistantCommand
    data object ScanStorage : OfflineAssistantCommand
    data object ShowLastScan : OfflineAssistantCommand
    data object TransferRecoveryStatus : OfflineAssistantCommand
    data object AcknowledgeTransferRecovery : OfflineAssistantCommand
    data object ResumeStorageScan : OfflineAssistantCommand
    data object FindLargeFiles : OfflineAssistantCommand
    data object FindOldFiles : OfflineAssistantCommand
    data object FindDuplicates : OfflineAssistantCommand
    data object CancelStorageScan : OfflineAssistantCommand
    data class FindCategory(val category: Category) : OfflineAssistantCommand
    data class FolderSize(val folderName: String) : OfflineAssistantCommand
    data class PreviewOrganize(val category: Category, val destinationPath: String, val move: Boolean = false) : OfflineAssistantCommand
}

object OfflineAssistantParser {
    const val HELP_TEXT = "KayX Jarvis (offline): open report.pdf; open folder Download; copy report.pdf to Backup; move report.pdf to Documents; rename report.pdf to invoice.pdf; delete old.txt; select all; copy; cut; paste; new folder Work; new file notes.txt; search photos; search content invoice; scan storage; undo. File changes always ask for confirmation. Hindi: report.pdf ko Backup mein copy karo; report.pdf ko Documents mein move karo; report.pdf ka naam invoice.pdf karo; old.txt delete karo."

    fun parse(raw: String): OfflineAssistantCommand? {
        val rawInput = raw.trim().replace(Regex("\\s+"), " ")
        if (rawInput.isEmpty() || rawInput.length > 512) return null
        val input = rawInput.replace(Regex("(?i)^(?:hello|hey|hi)\\s+(?:kaye|kay|kai)[,!.?\\s]*"), "").trim()
        if (input.isEmpty()) return if (rawInput.matches(Regex("(?i)^(?:hello|hey|hi)\\s+(?:kaye|kay|kai)[!.?]*$"))) OfflineAssistantCommand.WakeUp else null
        val value = input.lowercase(Locale.ROOT)
        fun tail(vararg prefixes: String): String? {
            val prefix = prefixes.firstOrNull { value.startsWith("$it ") } ?: return null
            return input.substring(prefix.length + 1).trim().takeIf { it.isNotBlank() }
        }

        return when {
            value in setOf("help", "commands", "madad", "sahayata") -> OfflineAssistantCommand.Help
            value in setOf("battery", "battery status", "battery info", "battery level", "battery percentage", "show battery", "battery kitni hai", "battery kitna hai", "battery kitni bachi hai", "battery kitna bacha hai", "battery kitna bacha hai abhi", "बैटरी", "बैटरी जानकारी", "बैटरी कितनी है", "बैटरी कितनी बची है") -> OfflineAssistantCommand.BatteryStatus
            value in setOf("app usage", "app usage report", "which apps are running", "which apps use most", "most used apps", "apps most used", "show app usage", "running apps", "apps running", "kaun si app zyada use ho rahi", "kaun si apps zyada use hui", "sabse zyada kaunsi app use hui", "कौन सी ऐप ज्यादा चल रही है", "सबसे ज्यादा कौन सा ऐप इस्तेमाल हुआ", "कौन सी ऐप सबसे ज्यादा इस्तेमाल हुई") -> OfflineAssistantCommand.AppUsageReport
            value in setOf("app permissions", "suspicious apps", "scan suspicious apps", "app risk scan", "suspicious app check", "check app permissions", "apps with sensitive permissions", "कौन सी ऐप को ज्यादा permission है", "संदिग्ध ऐप जांच", "ऐप परमिशन जांच") -> OfflineAssistantCommand.AppPermissionAudit
            value in setOf("back", "go back", "piche jao", "peeche jao", "वापस जाओ") -> OfflineAssistantCommand.GoBack
            value in setOf("up", "go up", "parent folder", "upar jao", "ek folder upar", "ऊपर जाओ") -> OfflineAssistantCommand.GoUp
            value in setOf("refresh", "reload", "refresh folder", "folder refresh karo") -> OfflineAssistantCommand.Refresh
            value in setOf("show hidden", "show hidden files", "hidden files dikhao", "छिपी फाइलें दिखाओ") -> OfflineAssistantCommand.ShowHidden(true)
            value in setOf("hide hidden", "hide hidden files", "hidden files chhupao", "छिपी फाइलें छुपाओ") -> OfflineAssistantCommand.ShowHidden(false)
            value in setOf("select all", "sab select karo", "sabhi select karo", "सब चुनो") -> OfflineAssistantCommand.SelectAll
            value in setOf("clear selection", "deselect all", "selection hatao", "चयन हटाओ") -> OfflineAssistantCommand.ClearSelection
            value in setOf("copy", "copy selected", "selected copy karo", "कॉपी") -> OfflineAssistantCommand.Copy(false)
            value in setOf("cut", "cut selected", "selected cut karo", "कट") -> OfflineAssistantCommand.Copy(true)
            value in setOf("paste", "paste here", "yahan paste karo", "पेस्ट") -> OfflineAssistantCommand.Paste
            value in setOf("delete", "delete selected", "selected delete karo", "चुनी हुई फाइलें हटाओ") -> OfflineAssistantCommand.DeleteSelected
            Regex("^(?:delete|remove)\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(input) != null ->
                Regex("^(?:delete|remove)\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(input)!!.let {
                    OfflineAssistantCommand.DeleteItem(it.groupValues[1].trim())
                }
            Regex("^(.+?)\\s+delete\\s+karo$", RegexOption.IGNORE_CASE).matchEntire(input) != null ->
                Regex("^(.+?)\\s+delete\\s+karo$", RegexOption.IGNORE_CASE).matchEntire(input)!!.let {
                    OfflineAssistantCommand.DeleteItem(it.groupValues[1].trim())
                }
            value in setOf("undo", "undo last", "last action undo karo") -> OfflineAssistantCommand.Undo
            value in setOf("open recycle bin", "recycle bin kholo", "recently deleted") -> OfflineAssistantCommand.OpenRecycleBin
            value in setOf("open tags", "tags kholo", "tag manager kholo") -> OfflineAssistantCommand.OpenTags
            value in setOf("open private space", "private space kholo") -> OfflineAssistantCommand.OpenPrivateSpace
            value in setOf("tag selected", "selected ko tag karo", "tag lagao") -> OfflineAssistantCommand.TagSelected
            value in setOf("open network storage", "network storage kholo", "ftp sftp smb webdav") -> OfflineAssistantCommand.OpenNetworkStorage
            value.startsWith("inspect apk ") || value.startsWith("apk info ") -> tail("inspect apk", "apk info")?.let(OfflineAssistantCommand::InspectApk)
            value.startsWith("browse archive ") || value.startsWith("open archive ") -> tail("browse archive", "open archive")?.let(OfflineAssistantCommand::BrowseArchive)
            value in setOf("storage info", "storage", "storage dikhao", "storage status", "show storage", "free space", "how much storage is free", "kitni storage khali hai", "storage kitni khali hai", "kitni jagah bachi hai", "फोन में कितनी जगह खाली है", "स्टोरेज कितनी खाली है") -> OfflineAssistantCommand.StorageSummary
            value in setOf("scan storage", "scan all storage", "storage scan karo", "पूरी स्टोरेज स्कैन करो") -> OfflineAssistantCommand.ScanStorage
            value in setOf("show last scan", "last scan dikhao", "pichla scan dikhao") -> OfflineAssistantCommand.ShowLastScan
            value in setOf("transfer status", "transfer recovery", "transfer ki sthiti") -> OfflineAssistantCommand.TransferRecoveryStatus
            value in setOf("acknowledge transfer recovery", "clear transfer recovery record") -> OfflineAssistantCommand.AcknowledgeTransferRecovery
            value in setOf("resume scan", "continue scan", "scan resume karo", "स्कैन जारी रखो") -> OfflineAssistantCommand.ResumeStorageScan
            value in setOf("find large files", "large files", "badi files dhundo", "बड़ी फाइलें खोजो") -> OfflineAssistantCommand.FindLargeFiles
            value in setOf("find old files", "old files", "purani files dhundo", "पुरानी फाइलें खोजो") -> OfflineAssistantCommand.FindOldFiles
            value in setOf("find duplicates", "duplicate files", "same files dhundo", "डुप्लीकेट फाइलें खोजो") -> OfflineAssistantCommand.FindDuplicates
            value in setOf("cancel scan", "stop scan", "scan band karo") -> OfflineAssistantCommand.CancelStorageScan
            value in setOf("find images", "find photos", "photos dhundo", "तस्वीरें खोजो") -> OfflineAssistantCommand.FindCategory(Category.IMAGES)
            value in setOf("find videos", "videos dhundo", "वीडियो खोजो") -> OfflineAssistantCommand.FindCategory(Category.VIDEOS)
            value in setOf("find audio", "find music", "audio dhundo", "ऑडियो खोजो") -> OfflineAssistantCommand.FindCategory(Category.AUDIO)
            value in setOf("find documents", "find docs", "documents dhundo", "दस्तावेज खोजो") -> OfflineAssistantCommand.FindCategory(Category.DOCUMENTS)
            value in setOf("find apks", "find apk files", "apk dhundo", "एपीके खोजो") -> OfflineAssistantCommand.FindCategory(Category.APKS)
            value.startsWith("folder size ") || value.startsWith("size of folder ") || value.startsWith("folder ka size ") ->
                tail("folder size", "size of folder", "folder ka size")?.let(OfflineAssistantCommand::FolderSize)
            Regex("^(copy|move)\\s+selected(?:\\s+files)?\\s+to\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(input) != null -> {
                val match = Regex("^(copy|move)\\s+selected(?:\\s+files)?\\s+to\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(input)!!
                OfflineAssistantCommand.TransferSelected(match.groupValues[2].trim(), match.groupValues[1].equals("move", true))
            }
            Regex("^selected(?:\\s+files|\\s+items)\\s+ko\\s+(.+?)\\s+mein\\s+(copy|move)\\s+karo$", RegexOption.IGNORE_CASE).matchEntire(input) != null -> {
                val match = Regex("^selected(?:\\s+files|\\s+items)\\s+ko\\s+(.+?)\\s+mein\\s+(copy|move)\\s+karo$", RegexOption.IGNORE_CASE).matchEntire(input)!!
                OfflineAssistantCommand.TransferSelected(match.groupValues[1].trim(), match.groupValues[2].equals("move", true))
            }
            Regex("^(.+?)\\s+ko\\s+(.+?)\\s+mein\\s+(copy|move)\\s+karo$", RegexOption.IGNORE_CASE).matchEntire(input) != null -> {
                val match = Regex("^(.+?)\\s+ko\\s+(.+?)\\s+mein\\s+(copy|move)\\s+karo$", RegexOption.IGNORE_CASE).matchEntire(input)!!
                OfflineAssistantCommand.TransferItem(match.groupValues[1].trim(), match.groupValues[2].trim(), match.groupValues[3].equals("move", true))
            }
            Regex("^(copy|move)\\s+(.+?)\\s+to\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(input)?.let { match ->
                !match.groupValues[1].equals("move", true) ||
                    match.groupValues[2].lowercase(Locale.ROOT) !in setOf("images", "photos", "videos", "audio", "music", "documents", "docs", "apks")
            } == true -> {
                val match = Regex("^(copy|move)\\s+(.+?)\\s+to\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(input)!!
                OfflineAssistantCommand.TransferItem(match.groupValues[2].trim(), match.groupValues[3].trim(), match.groupValues[1].equals("move", true))
            }
            value.startsWith("organize ") || value.startsWith("move ") -> {
                val match = Regex("^(organize|move)\\s+(images|photos|videos|audio|music|documents|docs|apks)\\s+to\\s+(.+)$", RegexOption.IGNORE_CASE)
                    .matchEntire(input)
                match?.let {
                    val category = when (it.groupValues[2].lowercase(Locale.ROOT)) {
                        "images", "photos" -> Category.IMAGES
                        "videos" -> Category.VIDEOS
                        "audio", "music" -> Category.AUDIO
                        "documents", "docs" -> Category.DOCUMENTS
                        "apks" -> Category.APKS
                        else -> null
                    }
                    category?.let { value -> OfflineAssistantCommand.PreviewOrganize(value, it.groupValues[3].trim(), it.groupValues[1].equals("move", true)) }
                }
            }
            value in setOf("zip selected", "compress selected", "selected zip karo") -> OfflineAssistantCommand.ZipSelected
            value in setOf("share selected", "selected share karo", "share") -> OfflineAssistantCommand.ShareSelected
            value in setOf("invert selection", "selection ulta karo") -> OfflineAssistantCommand.InvertSelection
            value in setOf("bookmark current", "bookmark this folder") -> OfflineAssistantCommand.BookmarkCurrent
            value in setOf("toggle dual pane", "dual pane on off") -> OfflineAssistantCommand.ToggleDualPane
            value.startsWith("search content ") || value.startsWith("find text ") ->
                tail("search content", "find text")?.let(OfflineAssistantCommand::SearchContent)
            value.startsWith("search ") || value.startsWith("find ") || value.startsWith("dhundo ") || value.startsWith("खोज ") ->
                tail("search", "find", "dhundo", "खोज")?.let(OfflineAssistantCommand::Search)
            value.startsWith("open folder ") || value.startsWith("folder kholo ") ->
                tail("open folder", "folder kholo")?.let(OfflineAssistantCommand::OpenFolder)
            value.startsWith("open ") -> tail("open")?.let(OfflineAssistantCommand::OpenItem)
            value.startsWith("select pattern ") -> tail("select pattern")?.let(OfflineAssistantCommand::SelectPattern)
            value.startsWith("select file ") || value.startsWith("select folder ") || value.startsWith("select ") ->
                tail("select file", "select folder", "select")?.let(OfflineAssistantCommand::SelectName)
            value.startsWith("new folder ") || value.startsWith("create folder ") || value.startsWith("naya folder ") ->
                tail("new folder", "create folder", "naya folder")?.let(OfflineAssistantCommand::NewFolder)
            value.startsWith("new file ") || value.startsWith("create file ") || value.startsWith("nayi file ") ->
                tail("new file", "create file", "nayi file")?.let(OfflineAssistantCommand::NewFile)
            value.startsWith("rename selected to ") || value.startsWith("rename to ") ->
                tail("rename selected to", "rename to")?.let(OfflineAssistantCommand::RenameSelected)
            Regex("^(.+?)\\s+ka\\s+naam\\s+(.+?)\\s+karo$", RegexOption.IGNORE_CASE).matchEntire(input) != null -> {
                val match = Regex("^(.+?)\\s+ka\\s+naam\\s+(.+?)\\s+karo$", RegexOption.IGNORE_CASE).matchEntire(input)!!
                OfflineAssistantCommand.RenameItem(match.groupValues[1].trim(), match.groupValues[2].trim())
            }
            Regex("^rename\\s+(.+?)\\s+to\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(input) != null -> {
                val match = Regex("^rename\\s+(.+?)\\s+to\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(input)!!
                OfflineAssistantCommand.RenameItem(match.groupValues[1].trim(), match.groupValues[2].trim())
            }
            value.startsWith("rename ") -> tail("rename")?.let(OfflineAssistantCommand::RenameSelected)
            value.startsWith("extract ") -> tail("extract")?.let(OfflineAssistantCommand::Extract)
            value in setOf("sort by name", "name se sort", "naam se sort") -> OfflineAssistantCommand.Sort(SortBy.NAME)
            value in setOf("sort by size", "size se sort", "badi file pehle") -> OfflineAssistantCommand.Sort(SortBy.SIZE)
            value in setOf("sort by date", "date se sort", "recent first", "latest first") -> OfflineAssistantCommand.Sort(SortBy.DATE)
            value in setOf("sort by type", "type se sort", "extension se sort") -> OfflineAssistantCommand.Sort(SortBy.TYPE)
            else -> null
        }
    }
}
