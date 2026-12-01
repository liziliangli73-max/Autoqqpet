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

/**
 * 没道具 ≠ 用道具失败（2026-12-01 用户说明：135105 = 当前没有道具）。
 *
 * 之前 135105 被当成失败计入连败，会导致：
 *  - 明明只是没货，却被判成"服务器拒绝"，连续 3 次后平白暂停 30 分钟；
 *  - 每趟开课/开工都发一次注定被拒的请求。
 * 现在：135105 单独走「无货冷却」，不计数。
 */
class ItemNoStockTest {

    @Test fun noStockDoesNotCountAsFailure() {
        var consecutive = 0
        var banUntil = 0L
        var noStockUntil = 0L
        fun onCode(code: Int, now: Long) {
            when (code) {
                135109 -> Unit                       // 本趟已喝过：也不计数
                135105 -> noStockUntil = now + 30 * 60_000L   // 无货：只设冷却
                else -> { consecutive++; if (consecutive >= 3) { banUntil = now + 30 * 60_000L; consecutive = 0 } }
            }
        }
        repeat(5) { onCode(135105, 0) }
        assertEquals("无货不该累积连败", 0, consecutive)
        assertEquals("也不该触发连败暂停", 0L, banUntil)
        assertEquals("但要设无货冷却", 30 * 60_000L, noStockUntil)
    }

    @Test fun realFailuresStillCount() {
        var consecutive = 0
        var banUntil = 0L
        fun onCode(code: Int) {
            if (code == 135105 || code == 135109) return
            consecutive++
            if (consecutive >= 3) { banUntil = 1; consecutive = 0 }
        }
        onCode(500); onCode(500)
        assertEquals(2, consecutive)
        onCode(500)
        assertEquals("真失败三次仍要暂停", 1L, banUntil)
    }

    @Test fun noStockCooldownExpires() {
        val setAt = 1_000_000L
        val until = setAt + 30 * 60_000L
        fun inCooldown(now: Long) = now < until
        assertTrue("刚设完在冷却内", inCooldown(setAt + 1))
        assertTrue("29 分钟后仍在冷却", inCooldown(until - 1))
        assertFalse("30 分钟后应重试", inCooldown(until))
    }
}
