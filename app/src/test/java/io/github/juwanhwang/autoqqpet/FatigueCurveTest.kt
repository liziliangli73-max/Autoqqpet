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

    @Test fun full18PointCurve() {
        // 2026-12-02 晚的 18 个完整采样点，逐点校验（误差 ≤ 3 个百分点）
        val pts = listOf(
            330 to 92, 360 to 75, 390 to 66, 420 to 50, 450 to 37, 480 to 25,
            510 to 25, 570 to 25, 600 to 23, 660 to 17, 690 to 12, 750 to 10,
            780 to 10, 840 to 10, 870 to 10, 930 to 10, 960 to 10, 990 to 10,
        )
        for ((min, want) in pts) {
            val got = (factor(min) * 100).toInt()
            assertTrue("$min 分钟：模型 $got% vs 实测 $want%（差超过 3）", kotlin.math.abs(got - want) <= 3)
        }
    }

    @Test fun flatUntil570ThenSlowDecline() {
        // **2026-12-02 第二次修正**：480–570 分钟仍是平的 25%（510/570 两个采样点），
        // 570 之后才缓降：600min 23%、660min 17%（拟合约 -0.09%/分钟，720 分钟约 12%）。
        assertEquals(0.25, factor(510), 0.01)
        assertEquals(0.25, factor(570), 0.01)
        assertEquals(0.23, factor(600), 0.02)
        assertEquals(0.17, factor(660), 0.02)
        assertEquals(0.115, factor(720), 0.02)
        assertEquals(0.10, factor(1000), 0.01)
        // 单调不增
        assertTrue(factor(600) <= factor(480) + 1e-9)
        assertTrue(factor(900) <= factor(720) + 1e-9)
    }

    @Test fun oldModelWasWrong() {
        // 旧模型在 480 之前都是 100%，这是被实测推翻的核心点
        val oldAt400 = 1.0   // 旧模型 400 分钟仍 100%
        val newAt400 = factor(400)
        assertTrue("400 分钟实测只有约 58%，旧模型高估了 $oldAt400", newAt400 < 0.70)
    }
}
