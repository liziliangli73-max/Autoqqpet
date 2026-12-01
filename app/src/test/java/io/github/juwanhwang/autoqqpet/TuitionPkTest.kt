package io.github.juwanhwang.autoqqpet

import io.github.juwanhwang.autoqqpet.optimizer.TuitionPk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 学费不足时用 PK 补（2026-12-01 用户要求）。
 *
 * 关键边界：全效时段（8 小时）之外不该为学费 PK —— 那时上课本来就只有一折，补钱毫无意义。
 */
class TuitionPkTest {

    private fun should(
        gold: Int = 100, feeEach: Int = 66, reserve: Int = 300,
        pkCount: Int = 0, pkMax: Int = 8, fatigue: Int = 0, ready: Boolean = true,
    ) = TuitionPk.should(gold, feeEach, reserve, pkCount, pkMax, fatigue, ready)

    @Test fun needsMoneyInFullEfficiencyWindow() {
        // 66×2 + 300 = 432；只有 100 → 该去 PK
        assertTrue(should(gold = 100))
    }

    @Test fun enoughMoneyDoesNothing() {
        assertFalse("刚好够两节 + 预留 → 不打扰", should(gold = 432))
        assertFalse(should(gold = 5000))
    }

    @Test fun afterEightHoursNeverPkForTuition() {
        // 学工累计 480 分钟（8 小时）起上课只有 25%/10%，不值得为它补钱
        assertFalse("刚好到 8 小时", should(gold = 0, fatigue = 480))
        assertFalse(should(gold = 0, fatigue = 600))
        assertTrue("还差 1 分钟仍在全效时段", should(gold = 0, fatigue = 479))
    }

    @Test fun respectsPkDailyCap() {
        assertFalse("次数用满", should(gold = 0, pkCount = 8, pkMax = 8))
        assertTrue("还剩一次", should(gold = 0, pkCount = 7, pkMax = 8))
    }

    @Test fun pkMaxNegativeMeansUnlimited() {
        // 本项目的上限约定：-1 = 不限（见 Caps.allows / PK_MAX 的说明），0 表示一次都不做
        assertTrue("-1 = 不限", should(gold = 0, pkCount = 100, pkMax = -1))
        assertFalse("0 = 一次都不做", should(gold = 0, pkCount = 0, pkMax = 0))
    }

    @Test fun noCourseMeansNoTuition() {
        assertFalse("没课可上，补钱没意义", should(gold = 0, feeEach = 0))
    }

    @Test fun disabledWhenPkOffOrNoFriends() {
        assertFalse(should(gold = 0, ready = false))
    }

    @Test fun needGoldMatchesFormula() {
        assertEquals(432, TuitionPk.needGold(66, 300))
        assertEquals(100, TuitionPk.needGold(50, 0))
    }
}

/** 「先攒钱」的总目标：把剩余全部课程学费一次攒够。 */
class SaveGoldTargetTest {

    @Test fun allLessonsCost() {
        // 188 节课 × 70 + 预留 300 = 13460
        assertEquals(13_460L, TuitionPk.needGoldForAllLessons(188, 70, 300))
    }

    @Test fun zeroLessonsNeedsOnlyReserve() {
        assertEquals(300L, TuitionPk.needGoldForAllLessons(0, 70, 300))
    }

    @Test fun negativeInputsAreClamped() {
        assertEquals(0L, TuitionPk.needGoldForAllLessons(-5, 70, -100))
    }

    @Test fun realDeviceNumbers() {
        // 2026-12-01 15:54 真机：还差 3373 点 ≈ 188 节课，学费 70，预留 300
        val gap = 3373L
        val lessons = Math.ceil(gap / 18.0).toLong()
        assertEquals(188L, lessons)
        assertEquals(13_460L, TuitionPk.needGoldForAllLessons(lessons, 70, 300))
    }
}
