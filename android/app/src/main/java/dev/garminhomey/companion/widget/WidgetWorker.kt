package dev.garminhomey.companion.widget

import android.content.Context
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.garminhomey.companion.HomeyApi
import dev.garminhomey.companion.Settings
import dev.garminhomey.companion.isGroupId
import dev.garminhomey.companion.island.IslandHome
import kotlinx.coroutines.CancellationException
import org.json.JSONException
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * The widget's work away from the app: reading the starred devices from Homey
 * (every 30 minutes, and when refresh is tapped), and sending a tap.
 * It uses the same Settings and HomeyApi as the app; the API key stays there.
 */
class WidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val settings = Settings(applicationContext)
        val api = HomeyApi(settings)
        when (inputData.getString(KEY_JOB)) {
            JOB_SEND -> send(settings, api)
            else -> refresh(settings, api)
        }
        // Failures are shown on the widget; trying again later is the next refresh's job.
        return Result.success()
    }

    private suspend fun refresh(settings: Settings, api: HomeyApi) {
        val context = applicationContext
        if (!settings.isConfigured) {
            WidgetStore.update(context) { it.copy(refreshingSince = 0) }
            return
        }
        try {
            val favourites = settings.favourites
            val devices = api.someDevices(idsToLoad(favourites, settings))
            val rows = widgetRows(favourites, devices, settings.groups)
            WidgetStore.update(context) {
                it.copy(rows = rows, updatedAt = System.currentTimeMillis(), error = null, refreshingSince = 0)
            }
        } catch (e: CancellationException) {
            WidgetStore.update(context) { it.copy(refreshingSince = 0) }
            throw e
        } catch (e: Exception) {
            WidgetStore.update(context) { it.copy(error = e.message ?: "Couldn't update", refreshingSince = 0) }
        }
    }

    private suspend fun send(settings: Settings, api: HomeyApi) {
        val context = applicationContext
        val before = try {
            widgetRowFromJson(JSONObject(inputData.getString(KEY_ROW).orEmpty()))
        } catch (_: JSONException) {
            null
        } ?: return
        val action = WidgetAction.of(inputData.getString(KEY_ACTION)) ?: return
        val number = inputData.getLong(KEY_TAP, 0)
        val value = widgetCommand(before, action) ?: return

        // Every target gets the change, even when one fails (as in the app).
        var failure: Exception? = null
        for (target in before.targets) {
            try {
                api.setCapability(target, before.capability, value)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (failure == null) failure = e
            }
        }
        // Ask Homey what it has now; if it can't say, a failed change goes back to how it was.
        val fresh = try {
            val ids = if (isGroupId(before.id)) idsToLoad(listOf(before.id), settings) else listOf(before.id)
            widgetRows(listOf(before.id), api.someDevices(ids), settings.groups).firstOrNull()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val error = failure?.let { "Couldn't change ${before.name}: ${it.message ?: "no answer"}" }
        // Sent but not read back: show where it went, not "Opening…" until the next refresh.
        val shown = fresh ?: if (failure != null) before else before.settledAfter(action)
        WidgetStore.tapDone(context, number, shown, error)
        if (failure == null) IslandHome.controls(context).adopt(listOf(shown))
        if (failure == null && fresh != null) {
            WidgetStore.update(context) { it.copy(updatedAt = System.currentTimeMillis()) }
        }
    }

    companion object {
        private const val KEY_JOB = "job"
        private const val JOB_REFRESH = "refresh"
        private const val JOB_SEND = "send"
        private const val KEY_ROW = "row"
        private const val KEY_ACTION = "action"
        private const val KEY_TAP = "tap"

        private const val PERIODIC = "homey-widget-periodic"
        private const val REFRESH_NOW = "homey-widget-refresh"

        /** The starred devices, and the members of starred groups. */
        fun idsToLoad(favourites: List<String>, settings: Settings): List<String> {
            val groups = settings.groups.associateBy { it.id }
            return favourites.flatMap { id -> if (isGroupId(id)) groups[id]?.memberIds.orEmpty() else listOf(id) }.distinct()
        }

        /** Every 30 minutes while a widget is on the home screen, with a network. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<WidgetWorker>(30, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInputData(workDataOf(KEY_JOB to JOB_REFRESH))
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
        }

        /** Refresh now (the widget's refresh button). No network needed, so a failure shows. */
        fun refreshNow(context: Context) {
            val request = soon(OneTimeWorkRequestBuilder<WidgetWorker>())
                .setInputData(workDataOf(KEY_JOB to JOB_REFRESH))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(REFRESH_NOW, ExistingWorkPolicy.KEEP, request)
        }

        /** Sends a tap. Taps on one row go in order, one after another. */
        fun send(context: Context, before: WidgetRow, action: WidgetAction, number: Long) {
            val request = soon(OneTimeWorkRequestBuilder<WidgetWorker>())
                .setInputData(
                    workDataOf(
                        KEY_JOB to JOB_SEND,
                        KEY_ROW to before.toJson().toString(),
                        KEY_ACTION to action.id,
                        KEY_TAP to number,
                    ),
                )
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork("homey-widget-send-${before.id}", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }

        /**
         * Run as soon as possible. Expedited only from Android 12: before that,
         * expedited work has to show a notification.
         */
        private fun soon(builder: OneTimeWorkRequest.Builder): OneTimeWorkRequest.Builder =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            } else builder
    }
}
