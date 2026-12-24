package com.lxq.yunmenhu

import com.lxq.yunmenhu.BackgroundReceipt.Step
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BackgroundReceiptTest {
    @Test fun processRestartDoesNotImplySuccessfulDelivery() {
        val log = BackgroundReceipt()
        log.record(Step.LEFT, 1000L, 42L)
        log.record(Step.QUEUED, 2000L, 42L)
        val restored = BackgroundReceipt(JSONObject(log.toString()))
        val report = restored.describe(43L)
        assertTrue(report.contains("进程已重新启动"))
        assertTrue(report.contains("未记录到补收执行"))
        assertFalse(report.contains("已提交通知"))
        assertFalse(report.contains("已划掉任务"))
    }

    @Test fun syncAndNotificationAreDifferentStages() {
        val log = BackgroundReceipt()
        assertEquals("", log.describe(1L))
        listOf(Step.LEFT, Step.QUEUED, Step.REMOVED, Step.STARTED, Step.SYNCED).forEachIndexed { i, step ->
            log.record(step, i * 1000L, 1L)
        }
        assertFalse(log.describe(1L).contains("已提交通知"))
        repeat(50) { log.record(Step.POSTED, 6000L + it, 1L) }
        val report = log.describe(1L)
        assertEquals(6, report.lines().size)
        assertTrue(report.endsWith("已提交通知"))
        assertFalse(report.contains("重新启动"))
    }
}
