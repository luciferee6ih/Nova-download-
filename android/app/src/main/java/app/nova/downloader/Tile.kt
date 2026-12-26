package app.nova.downloader

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.nova.downloader.download.DStatus
import app.nova.downloader.download.Fmt

/** Quick Settings tile: shows what is downloading; tap pauses all, resumes paused ones, or opens Nova. */
class NovaTileService : TileService() {
    override fun onStartListening() { refresh() }

    override fun onClick() {
        val e = graph.engine
        val tasks = e.tasks.value.values
        when {
            tasks.any { it.status.isActive } -> e.pauseAll()
            tasks.any { it.status == DStatus.PAUSED } -> { e.resumeAll(); DownloadService.start(this) }
            else -> openApp()
        }
        refresh()
    }

    private fun openApp() {
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(Notifs.EXTRA_OPEN, "downloads")
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 7, i, PendingIntent.FLAG_IMMUTABLE))
        else @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(i)
    }

    private fun refresh() {
        val t = qsTile ?: return
        val tasks = graph.engine.tasks.value.values
        val active = tasks.count { it.status.isActive }
        t.state = if (active > 0) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = getString(R.string.app_name)
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = when {
            active > 0 -> getString(R.string.notif_running, active) + " · " + Fmt.speed(graph.engine.speeds.value.values.sum())
            tasks.any { it.status == DStatus.PAUSED } -> getString(R.string.tile_paused)
            else -> getString(R.string.tile_idle)
        }
        t.updateTile()
    }
}
