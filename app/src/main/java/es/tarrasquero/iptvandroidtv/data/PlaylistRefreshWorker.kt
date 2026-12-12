package es.tarrasquero.iptvandroidtv.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import es.tarrasquero.iptvandroidtv.PlaybackSettings
import es.tarrasquero.iptvandroidtv.tv.IptvChannelStore
import java.util.concurrent.TimeUnit

object PlaylistRefreshScheduler {
    private const val PERIODIC_WORK = "iptv_playlist_refresh_6h"
    private const val IMMEDIATE_WORK = "iptv_playlist_refresh_now"
    private const val PREFS = "iptv_playlist_refresh"
    private const val INITIAL_RUN_SCHEDULED = "initial_run_scheduled"

    private fun constraints() = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    fun ensureScheduled(context: Context) {
        val manager = WorkManager.getInstance(context)
        val periodic = PeriodicWorkRequestBuilder<PlaylistRefreshWorker>(6, TimeUnit.HOURS)
            .setConstraints(constraints())
            .build()
        manager.enqueueUniquePeriodicWork(
            PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            periodic
        )

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(INITIAL_RUN_SCHEDULED, false)) {
            requestImmediate(context)
            prefs.edit().putBoolean(INITIAL_RUN_SCHEDULED, true).apply()
        }
    }

    fun requestImmediate(context: Context) {
        val request = OneTimeWorkRequestBuilder<PlaylistRefreshWorker>()
            .setConstraints(constraints())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WORK,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }
}

class PlaylistRefreshWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : Worker(appContext, workerParams) {

    override fun doWork(): Result {
        val sources = PlaylistRepository.loadSources(applicationContext).filter { it.enabled }
        if (sources.isEmpty()) return Result.success()

        val groups = mutableListOf<List<TvChannel>>()
        var failedSources = 0
        val settings = PlaybackSettings.load(applicationContext)

        sources.forEach { source ->
            try {
                groups += PlaylistRepository.downloadChannels(source, settings, applicationContext)
            } catch (_: Exception) {
                // Do not write source names, URLs, credentials or server responses to logs.
                failedSources++
            }
        }

        val imported = EpgRepository.applyOverrides(
            applicationContext,
            PlaylistRepository.mergeChannels(groups)
        )
        val merged = LogoRepository.enrichMissingLogos(applicationContext, imported)

        // Never replace a previously published channel lineup with an empty result.
        if (merged.isEmpty()) {
            if (failedSources > 0) {
                android.util.Log.w("PlaylistRefreshWorker", "Falló la descarga de una o más fuentes privadas.")
                return Result.retry()
            }
            return Result.success()
        }

        return try {
            val published = IptvChannelStore.sync(applicationContext, merged, preserveExistingChannels = true)
            val summary = if (failedSources == 0) {
                "Actualización automática correcta: $published canales."
            } else {
                "Actualización parcial: $published canales. Fuentes con error: $failedSources."
            }
            applicationContext.getSharedPreferences("iptv_playlist_refresh", Context.MODE_PRIVATE)
                .edit()
                .putString("last_result", summary)
                .putLong("last_success", System.currentTimeMillis())
                .apply()
            android.util.Log.i("PlaylistRefreshWorker", summary)
            Result.success()
        } catch (e: Exception) {
            android.util.Log.e("PlaylistRefreshWorker", "No se pudieron publicar los canales.")
            Result.retry()
        }
    }
}
