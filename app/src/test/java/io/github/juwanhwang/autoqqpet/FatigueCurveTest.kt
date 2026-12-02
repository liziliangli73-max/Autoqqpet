package io.github.juwanhwang.autoqqpet

import io.github.juwanhwang.autoqqpet.optimizer.OptimalPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 疲劳曲线（2026-12-02 实测拟合）：真机采样 6 个点，证明是"从 300 分钟起连续线性衰减"，
 * 不是原来的"480 前一直满效"三档阶梯。
 *
 * 采样原始数据（学工分钟 → 收益占今日首读的比例）：
 *   330→92%、360→75%、390→66%、420→50%、450→37%、480→25%
 */
class FatigueCurveTest {

    private fun factor(min: Int) = OptimalPlanner.tierFactor(min, 1)

    @Test fun fullEfficiencyBefore300() {
        assertEquals(1.0, factor(0), 0.001)
        assertEquals(1.0, factor(299), 0.001)
        assertEquals(1.0, OptimalPlanner.tierFactor(0, 300), 0.001)
    }

    @Test fun measuredPointsWithinFivePercent() {
        // 每个实测点，模型值误差不超过 5 个百分点
        val pts = listOf(330 to 92, 360 to 75, 390 to 66, 420 to 50, 450 to 37, 480 to 25)
        for ((min, want) in pts) {
            val got = (factor(min) * 100).toInt()
            assertTrue("$min 分钟：模型 $got% vs 实测 $want%（差超过 5）", kotlin.math.abs(got - want) <= 5)
        }
    }

    @Test fun exactAtKeyAnchors() {
        // 拟合锚点：480 分钟 = 25%
        assertEquals(0.25, factor(480), 0.02)
        // 420 分钟实测 50%，模型应很接近
        assertEquals(0.50, factor(420), 0.03)
        // 360 分钟实测 75%
        assertEquals(0.75, factor(360), 0.03)
    }

    @Test fun flatAfter480() {
        // **2026-12-02 修正**：实测 510 / 570 分钟都还是 25%，480 之后是平的，不再下降。
        // fork.30 曾断言"继续降到 10%"，被新数据推翻（那会让求解器整天不排课）。
        assertEquals(0.25, factor(510), 0.01)
        assertEquals(0.25, factor(570), 0.01)
        assertEquals(0.25, factor(720), 0.01)
        assertEquals(0.25, factor(1000), 0.01)
        // 但仍必须 ≤ 480 处的值（不能反弹）
        assertTrue(factor(600) <= factor(480) + 1e-9)
    }

    @Test fun oldModelWasWrong() {
        // 旧模型在 480 之前都是 100%，这是被实测推翻的核心点
        val oldAt400 = 1.0   // 旧模型 400 分钟仍 100%
        val newAt400 = factor(400)
        assertTrue("400 分钟实测只有约 58%，旧模型高估了 $oldAt400", newAt400 < 0.70)
    }
}
