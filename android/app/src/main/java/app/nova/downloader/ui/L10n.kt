package app.nova.downloader.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import app.nova.downloader.ui.theme.LocalLatinDigits

object L10n {
    private const val FA = "۰۱۲۳۴۵۶۷۸۹"

    /** Persian digits when the UI language is Persian (counts in prose); numbers in Space Grotesk stay Latin. */
    @Composable
    @ReadOnlyComposable
    fun num(n: Number): String = digits(n.toString())

    @Composable
    @ReadOnlyComposable
    fun digits(s: String): String {
        val fa = LocalConfiguration.current.locales[0].language == "fa" && !LocalLatinDigits.current
        return if (fa) faDigits(s) else s
    }

    fun faDigits(s: String): String = buildString(s.length) { s.forEach { append(if (it in '0'..'9') FA[it - '0'] else it) } }

    /** Isolates a left-to-right run (file name, URL) inside RTL text so punctuation stays put. */
    fun ltr(s: String): String = "\u2066$s\u2069"
}
