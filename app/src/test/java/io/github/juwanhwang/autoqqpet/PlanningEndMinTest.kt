package io.github.juwanhwang.autoqqpet

import io.github.juwanhwang.autoqqpet.optimizer.PauseGate
import org.junit.Assert.assertEquals
import org.junit.Test

/** 夜间暂停对求解器时间上界的影响（2026-12-01）。 */
class PlanningEndMinTest {

    private val start = 90    // 01:30
    private val end = 390     // 06:30

    @Test fun offMeansMidnight() {
        assertEquals(1440, PauseGate.planningEndMin(60, start, end, nightOn = false))
    }

    @Test fun beforeWindowCapsAtStart() {
        // 00:30（30 分）→ 只能排到 01:30
        assertEquals(90, PauseGate.planningEndMin(30, start, end, nightOn = true))
    }

    @Test fun insideWindowReturnsZero() {
        // 02:00 正在暂停里 → 0（不该排工作）
        assertEquals(0, PauseGate.planningEndMin(120, start, end, nightOn = true))
    }

    @Test fun afterWindowMeansMidnight() {
        // 12:00 窗口早过了 → 明天 01:30 才再暂停，今天可排到 24:00
        assertEquals(1440, PauseGate.planningEndMin(720, start, end, nightOn = true))
    }

    @Test fun wrapWindowAfternoonCapsAtNightStart() {
        // 跨零点时段 23:00–02:00：中午 12:00 规划，应截止到 23:00
        assertEquals(1380, PauseGate.planningEndMin(720, 1380, 120, nightOn = true))
    }

    @Test fun wrapWindowInsideEarlyMorning() {
        // 01:00 落在 23:00–02:00 里 → 0
        assertEquals(0, PauseGate.planningEndMin(60, 1380, 120, nightOn = true))
    }

    @Test fun emptyWindowNeverPauses() {
        assertEquals(1440, PauseGate.planningEndMin(90, 90, 90, nightOn = true))
    }
}
