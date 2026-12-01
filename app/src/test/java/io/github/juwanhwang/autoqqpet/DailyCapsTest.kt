package io.github.juwanhwang.autoqqpet

import io.github.juwanhwang.autoqqpet.optimizer.DailyCaps
import io.github.juwanhwang.autoqqpet.optimizer.TaskGapWake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** 每日学习/打工上限（2026-12-01）与任务间隔抖动。 */
class DailyCapsTest {

    @Test fun zeroMeansUnlimited() {
        val r = DailyCaps.eval(999, 999, 0, 0)
        assertFalse(r.dropStudy)
        assertFalse(r.dropWork)
    }

    @Test fun capsIndependently() {
        // 学习到量、打工没到：只摘学习
        val r = DailyCaps.eval(20, 3, 20, 40)
        assertTrue(r.dropStudy)
        assertFalse(r.dropWork)
        // 打工到量、学习没到：只摘打工
        val r2 = DailyCaps.eval(3, 40, 20, 40)
        assertFalse(r2.dropStudy)
        assertTrue(r2.dropWork)
    }

    @Test fun bothCapped() {
        val r = DailyCaps.eval(20, 40, 20, 40)
        assertTrue(DailyCaps.bothCapped(r))
    }

    @Test fun belowCapDoesNotDrop() {
        assertFalse(DailyCaps.eval(19, 39, 20, 40).dropStudy)
        assertFalse(DailyCaps.eval(19, 39, 20, 40).dropWork)
    }

    @Test fun gapJitterStaysWithinBounds() {
        val base = 10_000L      // 10s
        repeat(200) {
            val ms = TaskGapWake.gapMs(10, 20, Random(it.toLong()))
            assertTrue("抖动应在 ±20% 内：$ms", ms in 8_000L..12_000L)
        }
    }

    @Test fun zeroJitterIsExact() {
        assertEquals(10_000L, TaskGapWake.gapMs(10, 0, Random(1)))
    }

    @Test fun jitterClampedTo50Percent() {
        // 传 99% 也必须夹到 50%：不能把间隔抖成负数或离谱值
        val ms = TaskGapWake.gapMs(10, 99, Random(7))
        assertTrue(ms in 5_000L..15_000L)
    }

    @Test fun zeroGapStaysZero() {
        assertEquals(0L, TaskGapWake.gapMs(0, 20, Random(1)))
    }
}

/** 结算等待也吃同一套抖动（2026-12-01 用户要求：任务间隔与结算等待都要抖）。 */
class SettleJitterTest {

    @Test fun settleTenSecondsStaysInRange() {
        val base = 10_000L
        repeat(200) {
            val ms = io.github.juwanhwang.autoqqpet.optimizer.TaskGapWake.jitterMs(base, 20, Random(it.toLong()))
            assertTrue("结算等待应在 ±20% 内：$ms", ms in 8_000L..12_000L)
        }
    }

    @Test fun zeroJitterKeepsExactSettle() {
        assertEquals(10_000L, io.github.juwanhwang.autoqqpet.optimizer.TaskGapWake.jitterMs(10_000L, 0, Random(1)))
    }

    @Test fun zeroBaseStaysZero() {
        assertEquals(0L, io.github.juwanhwang.autoqqpet.optimizer.TaskGapWake.jitterMs(0L, 20, Random(1)))
    }

    @Test fun clampsTo50Percent() {
        val ms = io.github.juwanhwang.autoqqpet.optimizer.TaskGapWake.jitterMs(10_000L, 99, Random(3))
        assertTrue("夹到 ±50%：$ms", ms in 5_000L..15_000L)
    }
}
