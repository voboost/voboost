package ru.voboost

import android.app.job.JobScheduler
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class PackageReplacedReceiverTest {
    @Test
    fun replacementRestoresOnePersistedOtaJob() {
        val context = RuntimeEnvironment.getApplication()
        val scheduler = context.getSystemService(JobScheduler::class.java)
        scheduler.cancelAll()
        val receiver = PackageReplacedReceiver()
        receiver.onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        BootReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        assertEquals(0, scheduler.allPendingJobs.size)
        repeat(2) { receiver.onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED)) }
        val pending = scheduler.allPendingJobs
        assertEquals(2, pending.size)
        assertEquals(
            setOf(OtaScheduler.JOB_ID, ClusterScheduler.REPAIR_JOB_ID),
            pending.map {
                it.id
            }.toSet(),
        )
        val ota = pending.single { it.id == OtaScheduler.JOB_ID }
        assertEquals(true, ota.isPersisted)
        assertEquals(true, ota.isPeriodic)
        assertEquals(OtaJobService::class.java.name, ota.service.className)
        repeat(2) { BootReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED)) }
        assertEquals(3, scheduler.allPendingJobs.size)
        assertEquals(
            setOf(
                OtaScheduler.JOB_ID,
                ClusterScheduler.REPAIR_JOB_ID,
                ClusterScheduler.WAKE_JOB_ID,
            ),
            scheduler.allPendingJobs.map { it.id }.toSet(),
        )
    }
}
