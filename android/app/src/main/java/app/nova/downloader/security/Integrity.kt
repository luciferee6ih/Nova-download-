package app.nova.downloader.security

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import app.nova.downloader.BuildConfig
import java.security.MessageDigest

/**
 * Binary hardening helpers.
 *
 * Nova's *source* is AGPL-3.0 and public: nothing here hides the code. What it does is make the
 * shipped APK/AAB unpleasant to repackage: constants do not sit in the string table in clear text,
 * and the app can tell at runtime that it was re-signed by someone else.
 *
 * Deliberately non-fatal: a failed check degrades (third-party extraction endpoints are not used)
 * instead of crashing, so a legitimate build with another key still works for the person who built it.
 */
object Integrity {

    /** SHA-256 of the official release signing certificate (public information, not a secret). */
    private val RELEASE_SHA256 = byteArrayOf(
        0xAD.toByte(), 0x0C, 0xED.toByte(), 0x27, 0x56, 0x87.toByte(), 0xF6.toByte(), 0x75,
        0x44, 0xBC.toByte(), 0x27, 0x30, 0x53, 0x1D, 0xF1.toByte(), 0x0B,
        0xA0.toByte(), 0x62, 0x0A, 0x95.toByte(), 0xC3.toByte(), 0xD6.toByte(), 0x38, 0x0A,
        0xDA.toByte(), 0x58, 0x76, 0xD8.toByte(), 0xF0.toByte(), 0x55, 0x03, 0xFB.toByte(),
    )

    @Volatile private var cached: Boolean? = null

    /** SHA-256 of the certificate that actually signed this install. */
    fun signingDigest(ctx: Context): ByteArray? = runCatching {
        val pm = ctx.packageManager
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            val info = pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            info.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES).signatures
        }
        val first = sigs?.firstOrNull() ?: return@runCatching null
        MessageDigest.getInstance("SHA-256").digest(first.toByteArray())
    }.getOrNull()

    /**
     * True when this build is the official one (or a developer build, which is never checked).
     * The result is cached; it cannot change while the process lives.
     */
    fun isOfficial(ctx: Context): Boolean {
        cached?.let { return it }
        if (!BuildConfig.HARDENED) return true.also { cached = it }
        val digest = signingDigest(ctx)
        val ok = digest != null && MessageDigest.isEqual(digest, RELEASE_SHA256)
        cached = ok
        return ok
    }

    /** Debuggable flag flipped by a repackager, or a debugger attached to a release build. */
    fun tampered(ctx: Context): Boolean {
        if (!BuildConfig.HARDENED) return false
        val debuggable = (ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        return debuggable || !isOfficial(ctx)
    }
}

/**
 * Compile-time XOR obfuscation for constants that should not be greppable in the APK's string pool
 * (extraction endpoints, the JS bridge name, header values). This is obfuscation, not encryption:
 * anyone who runs the app can recover the values. It raises the cost of a copy-paste clone, nothing more.
 */
object Obf {
    private val KEY = byteArrayOf(0x4E, 0x6F, 0x76, 0x61, 0x31, 0x2E, 0x33, 0x00)

    fun pack(s: String): IntArray {
        val b = s.toByteArray(Charsets.UTF_8)
        return IntArray(b.size) { i -> (b[i].toInt() xor KEY[i % KEY.size].toInt()) and 0xFF }
    }

    fun unpack(data: IntArray): String {
        val b = ByteArray(data.size) { i -> ((data[i] xor KEY[i % KEY.size].toInt()) and 0xFF).toByte() }
        return String(b, Charsets.UTF_8)
    }

    /** Lazily decoded constant: the clear text exists only after first use. */
    class Secret(private val data: IntArray) {
        private var value: String? = null
        fun get(): String = value ?: unpack(data).also { value = it }
        override fun toString() = get()
    }

    fun secret(vararg data: Int) = Secret(data)
}
