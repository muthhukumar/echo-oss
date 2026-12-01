package com.muthukumar.echo

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.muthukumar.echo.data.settings.KeyboardSettings
import com.muthukumar.echo.data.settings.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject

/** Quick Settings tile: tap to pause capture until resumed, tap again to resume. */
@AndroidEntryPoint
class CaptureTileService : TileService() {
    @Inject lateinit var settingsRepo: SettingsRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var listening: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        listening?.cancel()
        listening = scope.launch { settingsRepo.settings.collect { render(it) } }
    }

    override fun onStopListening() {
        listening?.cancel()
        listening = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        scope.launch {
            settingsRepo.update {
                if (it.captureActive(System.currentTimeMillis())) it.copy(captureEnabled = false)
                else it.copy(captureEnabled = true, capturePausedUntil = 0L)
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun render(s: KeyboardSettings) {
        val tile = qsTile ?: return
        val now = System.currentTimeMillis()
        val on = s.captureActive(now)
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = when {
            on -> "On"
            s.captureEnabled && s.capturePausedUntil > now ->
                "Paused till " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(s.capturePausedUntil))
            else -> "Paused"
        }
        tile.updateTile()
    }
}
