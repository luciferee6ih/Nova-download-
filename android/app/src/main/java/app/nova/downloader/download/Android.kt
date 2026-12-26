package app.nova.downloader.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import app.nova.downloader.vault.VaultRepo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Auto-sort: Download/Nova/Video, /Music, /Images, /Files. */
fun folderFor(kind: MediaKind): String = when (kind) {
    MediaKind.VIDEO -> "Video"; MediaKind.AUDIO -> "Music"; MediaKind.IMAGE -> "Images"; MediaKind.OTHER -> "Files"
}

/** Saves finished files into public Downloads (MediaStore on Android 10+, the Downloads folder before), or the vault. */
class AndroidPublisher(private val ctx: Context, private val vault: VaultRepo, private val autoSort: () -> Boolean) : Publisher {
    override suspend fun publish(task: DTask, file: File): String = withContext(Dispatchers.IO) {
        if (task.toVault) return@withContext vault.importFile(file, task.fileName, task.kind).absolutePath
        val mime = task.mime?.substringBefore(';')?.trim()?.takeIf { it.isNotEmpty() && it != "application/octet-stream" } ?: Names.mimeOf(task.fileName)
        val sub = if (autoSort()) "Nova/" + folderFor(task.kind) else "Nova"
        publishPublic(ctx, file, task.fileName, mime, sub)
    }

    companion object {
        fun publishPublic(ctx: Context, file: File, name: String, mime: String, sub: String): String {
            if (Build.VERSION.SDK_INT >= 29) {
                val r = ctx.contentResolver
                val v = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + sub)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: error("MediaStore refused the file")
                try {
                    r.openOutputStream(uri)!!.use { os -> file.inputStream().use { it.copyTo(os, 256 * 1024) } }
                    r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                } catch (e: Exception) {
                    r.delete(uri, null, null); throw e
                }
                return uri.toString()
            }
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), sub).apply { mkdirs() }
            val out = File(dir, Names.unique(name) { File(dir, it).exists() })
            if (!file.renameTo(out)) file.inputStream().use { i -> out.outputStream().use { i.copyTo(it, 256 * 1024) } }
            MediaScannerConnection.scanFile(ctx, arrayOf(out.absolutePath), arrayOf(mime), null)
            return Uri.fromFile(out).toString()
        }
    }
}

/** Connectivity for Wi-Fi-only: "unmetered" covers Wi-Fi and Ethernet. */
class AndroidNet(ctx: Context) : NetEnv {
    private val cm = ctx.getSystemService(ConnectivityManager::class.java)

    private fun caps() = cm?.getNetworkCapabilities(cm.activeNetwork)

    override fun isOnline(): Boolean = caps()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    override fun isUnmetered(): Boolean = caps()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true

    fun register(onChange: () -> Unit) {
        runCatching {
            cm?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = onChange()
                override fun onLost(network: Network) = onChange()
                override fun onCapabilitiesChanged(network: Network, nc: NetworkCapabilities) = onChange()
            })
        }
    }
}
