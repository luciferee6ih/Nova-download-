package app.nova.downloader.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class BackupBookmark(val url: String, val title: String, val createdAt: Long)

@Serializable
data class BackupHistory(val url: String, val title: String, val visitedAt: Long)

@Serializable
data class BackupDownload(val url: String, val fileName: String, val referer: String? = null, val done: Boolean = false, val scheduledAt: Long = 0, val toVault: Boolean = false)

/** Everything a user would want back on a new phone; files themselves are not included. */
@Serializable
data class BackupFile(
    val app: String = "nova",
    val version: Int = 1,
    val createdAt: Long = System.currentTimeMillis(),
    val settings: AppSettings,
    val bookmarks: List<BackupBookmark> = emptyList(),
    val history: List<BackupHistory> = emptyList(),
    val downloads: List<BackupDownload> = emptyList(),
)

object BackupCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    fun encode(b: BackupFile): String = json.encodeToString(BackupFile.serializer(), b)

    /** Throws IllegalArgumentException with a readable message for files that are not Nova backups. */
    fun decode(text: String): BackupFile {
        val b = runCatching { json.decodeFromString(BackupFile.serializer(), text) }.getOrElse { throw IllegalArgumentException("not a Nova backup: ${it.message}") }
        require(b.app == "nova") { "not a Nova backup" }
        require(b.version in 1..1) { "backup version ${b.version} is newer than this app" }
        return b
    }
}
