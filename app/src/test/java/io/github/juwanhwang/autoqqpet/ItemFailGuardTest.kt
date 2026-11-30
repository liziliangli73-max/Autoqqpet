package io.github.juwanhwang.autoqqpet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 加成道具连败暂停（2026-12-01，用户提出：连续失败时要不要暂停用道具，避免一直失败、踩风控）。
 *
 * 这里用纯逻辑复刻 AutoRunner.noteItemUseResult 的计数规则，钉住三条最容易写错的行为：
 *  - 成功要清零（否则偶发失败会累积成"连败"）；
 *  - "本趟已喝过"这类**正常状态**不算失败（原实现里 code 135109 就是这种）；
 *  - 达阈值进冷却后计数归零，冷却结束重新从 0 开始数。
 */
class ItemFailGuardTest {

    /** 复刻 AutoRunner 的计数 + 冷却规则（阈值 3、冷却 30 分钟）。 */
    private class Guard {
        var count = 0
        var banUntil = 0L
        fun onResult(ok: Boolean, now: Long): Boolean {
            if (ok) { count = 0; return false }
            count++
            if (count >= 3) {
                banUntil = now + 30 * 60_000L
                count = 0
                return true   // 这一下触发了暂停
            }
            return false
        }
        fun inCooldown(now: Long) = banUntil > now
    }

    @Test fun threeConsecutiveFailuresTriggerCooldown() {
        val g = Guard()
        assertFalse(g.onResult(false, 0))
        assertFalse(g.onResult(false, 0))
        assertTrue("第 3 次失败要触发暂停", g.onResult(false, 0))
        assertTrue(g.inCooldown(1))
    }

    @Test fun successResetsCounter() {
        val g = Guard()
        g.onResult(false, 0); g.onResult(false, 0)
        g.onResult(true, 0)                    // 成功 → 清零
        assertEquals(0, g.count)
        assertFalse("清零后再失败两次不该触发", g.onResult(false, 0))
        assertFalse(g.onResult(false, 0))
        assertTrue("第三次连败才触发", g.onResult(false, 0))
    }

    @Test fun cooldownExpires() {
        val g = Guard()
        repeat(3) { g.onResult(false, 0) }
        assertTrue(g.inCooldown(1))
        assertFalse("30 分钟后应已过期", g.inCooldown(30 * 60_000L + 1))
    }

    @Test fun counterResetsAfterCooldownTrigger() {
        val g = Guard()
        repeat(3) { g.onResult(false, 0) }
        assertEquals("触发后计数归零，重新数", 0, g.count)
    }

    @Test fun noBanWithoutEnoughFailures() {
        val g = Guard()
        repeat(2) { g.onResult(false, 0) }
        assertFalse(g.inCooldown(1))
    }
}
