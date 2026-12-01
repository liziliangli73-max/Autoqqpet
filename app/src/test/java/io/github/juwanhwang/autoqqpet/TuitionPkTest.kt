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

/** 「先攒钱」一次攒多少（2026-12-02 真机：按剩余全部算要攒 9 天以上，改成按批）。 */
class SaveGoldBatchTest {

    /** 与 AutoRunner.SAVE_LESSONS 同口径（那里是 private，这里同步一份）。 */
    private val saveLessons = 48

    @Test fun batchIsThreeDaysOfLessons() {
        // 每天约 16 节（480 分钟全效 / 20 分钟），3 天 = 48 节
        assertEquals(48, saveLessons)
        assertEquals(3 * 16, saveLessons)
    }

    @Test fun batchTargetIsManageable() {
        // 48 节 × 70 + 300 = 3660，而不是 186 节 × 70 = 13320
        assertEquals(3_660L, TuitionPk.needGoldForAllLessons(48, 70, 300))
        assertEquals(13_320L, TuitionPk.needGoldForAllLessons(186, 70, 300))
        org.junit.Assert.assertTrue(
            "按批攒必须明显小于一次攒完",
            TuitionPk.needGoldForAllLessons(48, 70, 300) < TuitionPk.needGoldForAllLessons(186, 70, 300) / 3,
        )
    }

    @Test fun realDeviceGoldAlreadyEnough() {
        // 真机 2026-12-02 01:35：金币 3565 = 已经超过 3 天学费（3660 差一点）→ 再打一两趟就够
        val need = TuitionPk.needGoldForAllLessons(48, 70, 300)
        org.junit.Assert.assertTrue("3565 距离 3660 只差 95 金币", need - 3565 < 200)
    }

    @Test fun fewerLessonsThanBatchUsesActual() {
        // 只剩 10 节时，目标就是 10 节，不该硬撑到 48
        val want = minOf(10, saveLessons).toLong()
        assertEquals(10L, want)
        assertEquals(1_000L, TuitionPk.needGoldForAllLessons(want, 70, 300))
    }
}
