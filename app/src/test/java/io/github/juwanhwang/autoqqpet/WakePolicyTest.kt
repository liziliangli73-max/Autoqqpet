package io.github.juwanhwang.autoqqpet

import io.github.juwanhwang.autoqqpet.keepalive.WakePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 保活服务的唤醒预算（issue #34「一天耗电 350%」）。
 *
 * 旧行为：服务一启动就持 PARTIAL_WAKE_LOCK 并在每 15 秒的刷新里续期 → 托管开着期间 CPU 永不深睡。
 * 这里钉住新的口径：间隔自适应、只在状态真变时重发通知。
 */
class WakePolicyTest {

    @Test fun healthyLoopWakesLessOften() {
        assertEquals(WakePolicy.HEALTHY_TICK_MS, WakePolicy.nextTickDelayMs(healthy = true))
        assertEquals(WakePolicy.UNHEALTHY_TICK_MS, WakePolicy.nextTickDelayMs(healthy = false))
        assertTrue(
            "健康时间隔必须明显更长（否则等于旧版每 15s 一醒）",
            WakePolicy.HEALTHY_TICK_MS >= WakePolicy.UNHEALTHY_TICK_MS * 3,
        )
    }

    @Test fun repostOnlyWhenSomethingChanged() {
        assertFalse("文本与健康度都没变 → 不重发", WakePolicy.shouldRepost("运行中", true, "运行中", true))
        assertTrue("文本变了 → 重发", WakePolicy.shouldRepost("运行中", true, "已暂停", true))
        assertTrue("健康度变了 → 重发", WakePolicy.shouldRepost("运行中", true, "运行中", false))
        assertTrue("首次（没有上次）→ 必须发", WakePolicy.shouldRepost(null, null, "启动中…", false))
    }

    @Test fun actionLockIsShort() {
        assertTrue(
            "动作锁必须短（旧版是 10 分钟一续，等于常驻）",
            WakePolicy.ACTION_LOCK_MS <= 120_000L,
        )
    }
}
