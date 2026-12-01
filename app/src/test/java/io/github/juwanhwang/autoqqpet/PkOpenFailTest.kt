package io.github.juwanhwang.autoqqpet

import io.github.juwanhwang.autoqqpet.pet.PkOpenFail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PK 开局失败当天跳过（2026-12-01 用户要求）。
 *
 * 重点：**只跳过今天**，不写长期拉黑 —— 对方可能只是今天在打别人的 PK。
 */
class PkOpenFailTest {

    private val today = 20788

    @Test fun firstFailDoesNotBlock() {
        val h = PkOpenFail.nextHits(0, 0, today)
        assertEquals(1, h)
        assertFalse("一次可能是偶发，不该立刻跳过", PkOpenFail.blocked(h, today, today))
    }

    @Test fun secondFailBlocksToday() {
        val h = PkOpenFail.nextHits(1, today, today)
        assertEquals(2, h)
        assertTrue("连续两次开局失败 → 今天不再选", PkOpenFail.blocked(h, today, today))
    }

    @Test fun blockExpiresNextDay() {
        assertFalse("隔天自动恢复", PkOpenFail.blocked(2, today, today + 1))
        assertEquals("跨天重新从 1 数", 1, PkOpenFail.nextHits(5, today, today + 1))
    }

    @Test fun differentDayDoesNotAccumulate() {
        // 昨天失败 1 次，今天再失败 → 应该从 1 开始，不是 2
        assertEquals(1, PkOpenFail.nextHits(1, today - 1, today))
    }

    @Test fun oldRecordIgnored() {
        assertFalse("上周的记录不该影响今天", PkOpenFail.blocked(99, today - 7, today))
    }

    @Test fun negativeHitsTreatedAsZero() {
        assertEquals(1, PkOpenFail.nextHits(-5, today, today))
    }
}
