package app.nova.downloader.vault

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import app.nova.downloader.download.AndroidPublisher
import app.nova.downloader.download.MediaKind
import app.nova.downloader.download.Names
import app.nova.downloader.download.folderFor
import app.nova.downloader.download.kindFromMime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

@Immutable
data class VaultFile(val path: String, val name: String, val size: Long, val kind: MediaKind, val modified: Long)

/**
 * Private vault: files live in app-private internal storage (no other app or the gallery can read it;
 * a .nomedia marker is kept as well). Access is gated by the biometric/device-credential prompt in the UI.
 */
class VaultRepo(private val ctx: Context) {
    val dir: File = File(ctx.filesDir, "vault").apply { mkdirs(); File(this, ".nomedia").let { if (!it.exists()) it.createNewFile() } }
    private val _items = MutableStateFlow<List<VaultFile>>(emptyList())
    val items: StateFlow<List<VaultFile>> = _items.asStateFlow()

    fun refresh() {
        _items.value = (dir.listFiles() ?: emptyArray()).filter { it.isFile && !it.name.startsWith(".") }
            .sortedByDescending { it.lastModified() }
            .map { VaultFile(it.absolutePath, it.name, it.length(), kindFromMime(Names.mimeOf(it.name), it.name), it.lastModified()) }
    }

    fun importFile(src: File, name: String, kind: MediaKind): File {
        val out = File(dir, Names.unique(Names.sanitize(name)) { File(dir, it).exists() })
        if (!src.renameTo(out)) { src.inputStream().use { i -> out.outputStream().use { i.copyTo(it, 256 * 1024) } }; src.delete() }
        refresh()
        return out
    }

    /** Moves a file the app published (content:// or file://) into the vault. */
    suspend fun importUri(uri: Uri, name: String, deleteOriginal: Boolean): File = withContext(Dispatchers.IO) {
        val out = File(dir, Names.unique(Names.sanitize(name)) { File(dir, it).exists() })
        val input = if (uri.scheme == "file") File(uri.path!!).inputStream() else ctx.contentResolver.openInputStream(uri) ?: error("cannot read $uri")
        input.use { i -> out.outputStream().use { i.copyTo(it, 256 * 1024) } }
        if (deleteOriginal) runCatching { if (uri.scheme == "file") File(uri.path!!).delete() else ctx.contentResolver.delete(uri, null, null) }
        refresh()
        out
    }

    /** Moves a vault file back to public Downloads. */
    suspend fun export(f: VaultFile, autoSort: Boolean): String = withContext(Dispatchers.IO) {
        val file = File(f.path)
        val uri = AndroidPublisher.publishPublic(ctx, file, f.name, Names.mimeOf(f.name), if (autoSort) "Nova/" + folderFor(f.kind) else "Nova")
        file.delete()
        refresh()
        uri
    }

    fun delete(f: VaultFile) { File(f.path).delete(); refresh() }

    fun count() = items.value.size
}
