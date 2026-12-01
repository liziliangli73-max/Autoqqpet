package io.github.juwanhwang.autoqqpet

import io.github.juwanhwang.autoqqpet.optimizer.PayMonitor
import io.github.juwanhwang.autoqqpet.pet.Attr
import io.github.juwanhwang.autoqqpet.pet.CourseInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 疲劳采样点（2026-12-02）：求解器的 480/720 三档没有出处，靠服务器给的
 * 「本次 vs 今日首读」反推真实曲线。这里钉住"降效时会吐出采样点"。
 */
class FatigueSampleTest {

    private fun course(sub: Long, attrGain: Int, min: Int) = CourseInfo(
        name = "测试课$sub", subEventType = sub, attr = Attr.INTEL,
        attrGain = attrGain, fee = 70, staminaCost = 10, cleanCost = 10,
        durationMin = min, canDo = true,
    )

    @Test fun droppedTierProducesSample() {
        // 目录说 20 分钟 +20 智力（=60/h），今日首读是它的一半 → 应记一个点
        val c = course(111L, 20, 20)
        val a = PayMonitor.assess(listOf(c), emptyList(), emptySet()) { _, now -> now * 2 }
        assertEquals(1, a.points.size)
        val (now, peak) = a.points.single()
        assertEquals(peak / 2, now)                       // 本次正好是峰值的一半
        assertEquals(50, now * 100 / peak)                // 50%
        assertTrue("应当有说明文案", a.notes.isNotEmpty())
    }

    @Test fun noDropNoSample() {
        val c = course(222L, 20, 20)
        val a = PayMonitor.assess(listOf(c), emptyList(), emptySet()) { _, now -> now }
        assertTrue("没降效就不该有采样点", a.points.isEmpty())
    }

    @Test fun multipleTiersGiveMultiplePoints() {
        val cs = listOf(course(1L, 20, 20), course(2L, 10, 20), course(3L, 5, 20))
        val a = PayMonitor.assess(cs, emptyList(), emptySet()) { _, now -> now * 4 }
        assertEquals(3, a.points.size)
        assertTrue("三个档都降了 75%", a.points.all { (n, p) -> n * 100 / p == 25 })
    }
}
