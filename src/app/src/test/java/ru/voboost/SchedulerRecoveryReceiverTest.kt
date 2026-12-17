package ru.voboost

import android.annotation.SuppressLint
import android.app.job.JobScheduler
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class SchedulerRecoveryReceiverTest {
    @Test
    fun recoveryRestoresPeriodicJobsAndWakesClusterDeliveryIdempotently() {
        val context = RuntimeEnvironment.getApplication()
        val receiver = SchedulerRecoveryReceiver()
        repeat(2) {
            val result = deliverOrdered(context, receiver)
            assertEquals(JobScheduler.RESULT_SUCCESS to "scheduler-ready", result)
        }
        val scheduler = context.getSystemService(JobScheduler::class.java)
        assertEquals(
            setOf(
                OtaScheduler.JOB_ID,
                ClusterScheduler.REPAIR_JOB_ID,
                ClusterScheduler.WAKE_JOB_ID,
            ),
            scheduler.allPendingJobs.map { it.id }.toSet(),
        )
        assertEquals(3, scheduler.allPendingJobs.size)
        val wake = scheduler.getPendingJob(ClusterScheduler.WAKE_JOB_ID)!!
        assertEquals(0L, wake.minLatencyMillis)
        val job = scheduler.getPendingJob(OtaScheduler.JOB_ID)!!
        assertEquals(OtaScheduler.JOB_ID, job.id)
        assertEquals(OtaJobService::class.java.name, job.service.className)
        assertTrue(job.isPersisted)
        assertTrue(job.isPeriodic)
        assertEquals(OtaScheduler.PERIOD_MS, job.intervalMillis)
    }

    @Test
    fun schedulingFailureCannotAcknowledgeReady() {
        val context = RuntimeEnvironment.getApplication()
        val scheduler = context.getSystemService(JobScheduler::class.java)
        scheduler.cancelAll()
        shadowOf(scheduler).failOnJob(OtaScheduler.JOB_ID)
        assertEquals(
            JobScheduler.RESULT_FAILURE to "scheduler-failed",
            deliverOrdered(context, SchedulerRecoveryReceiver()),
        )
        assertEquals(
            setOf(ClusterScheduler.REPAIR_JOB_ID, ClusterScheduler.WAKE_JOB_ID),
            scheduler.allPendingJobs.map { it.id }.toSet(),
        )
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag") // This host fixture runs only API 28.
    private fun deliverOrdered(
        context: Context,
        receiver: SchedulerRecoveryReceiver,
    ): Pair<Int, String?> {
        var result: Pair<Int, String?>? = null
        context.registerReceiver(receiver, IntentFilter(SchedulerRecoveryReceiver.ACTION))
        try {
            context.sendOrderedBroadcast(
                Intent(SchedulerRecoveryReceiver.ACTION),
                null,
                object : BroadcastReceiver() {
                    override fun onReceive(
                        context: Context,
                        intent: Intent,
                    ) {
                        result = resultCode to resultData
                    }
                },
                null,
                -1,
                null,
                null,
            )
            shadowOf(Looper.getMainLooper()).idle()
            return checkNotNull(result)
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    @Test
    fun unknownOrMissingActionCannotSchedule() {
        val context = RuntimeEnvironment.getApplication()
        val scheduler = context.getSystemService(JobScheduler::class.java)
        scheduler.cancelAll()
        val receiver = SchedulerRecoveryReceiver()
        for (action in listOf(null, Intent.ACTION_BOOT_COMPLETED, "foreign.RECONCILE_SCHEDULER")) {
            receiver.onReceive(context, Intent(action))
        }
        assertTrue(scheduler.allPendingJobs.isEmpty())
    }

    @Test
    fun courierDoesNotHoldPlatformSignaturePermission() {
        assertEquals(
            android.content.pm.PackageManager.PERMISSION_DENIED,
            RuntimeEnvironment.getApplication().checkSelfPermission(PERMISSION),
        )
    }

    companion object {
        private const val PERMISSION = "android.permission.BIND_JOB_SERVICE"
    }
}
