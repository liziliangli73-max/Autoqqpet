package io.github.juwanhwang.autoqqpet

import io.github.juwanhwang.autoqqpet.optimizer.HiddenCareer
import io.github.juwanhwang.autoqqpet.pet.Attr
import io.github.juwanhwang.autoqqpet.pet.Attributes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 隐藏职业优先（2026-11-30 新增）。
 *
 * 游戏规则来自 `docs/game-economy-model.md` §1.1：偏科（主属性 ≥ 其余两属性之和 × 2.0~2.4）
 * 才解锁隐藏职业，2.4 是"稳"的档位；属性总量太低（平均不到 230）时公式不准。
 *
 * 这个功能的正确性几乎全在**倍率口径**上，所以这里逐条钉住边界：
 * 分母为 0、刚好等于阈值、均衡刷点、以及"解锁后不该再堆"这条最容易被写错的分支。
 */
class HiddenCareerTest {

    private fun a(s: Long, i: Long, c: Long) = Attributes(s, i, c)

    @Test fun ratioUsesOtherTwoAsDenominator() {
        // 力量 240，智力 50，魅力 50 → 240 / 100 = 2.4
        assertEquals(2.4, HiddenCareer.ratio(a(240, 50, 50), Attr.STRENGTH), 1e-9)
        // 换主属性：智力 240 / (240+50)=… 用同一份数据验另一条腿
        assertEquals(50.0 / 290.0, HiddenCareer.ratio(a(240, 50, 50), Attr.INTEL), 1e-9)
        assertEquals(50.0 / 290.0, HiddenCareer.ratio(a(240, 50, 50), Attr.CHARM), 1e-9)
    }

    @Test fun zeroDenominatorIsMaxNotCrash() {
        // 副属性全 0：随便涨一点主属性就够，不该除零崩溃
        assertEquals(Double.MAX_VALUE, HiddenCareer.ratio(a(10, 0, 0), Attr.STRENGTH), 0.0)
        assertEquals(0L, HiddenCareer.gap(a(10, 0, 0), Attr.STRENGTH))
    }

    @Test fun unlockBoundaryIsInclusive() {
        val exact = a(240, 50, 50)   // 正好 2.4
        assertTrue("等于阈值算解锁（≥）", HiddenCareer.unlocked(exact, Attr.STRENGTH))
        val just = a(239, 50, 50)    // 2.39
        assertFalse("差 1 点不算解锁", HiddenCareer.unlocked(just, Attr.STRENGTH))
    }

    @Test fun gapTellsHowMuchMainAttrIsMissing() {
        // 要到 2.4 × (50+50) = 240，当前 200 → 还差 40
        assertEquals(40L, HiddenCareer.gap(a(200, 50, 50), Attr.STRENGTH))
        // 已超过：不能返回负数
        assertEquals(0L, HiddenCareer.gap(a(300, 50, 50), Attr.STRENGTH))
        // 向上取整：2.4 × (7+7) = 33.6 → 需要 34
        assertEquals(34L - 10, HiddenCareer.gap(a(10, 7, 7), Attr.STRENGTH))
    }

    @Test fun balancedGrindNeverUnlocks() {
        // 均衡刷点：三属性同步涨，倍率恒为 0.5，永远到不了 2.4 —— 这正是"均衡刷点最亏"的数学原因
        assertEquals(0.5, HiddenCareer.ratio(a(500, 500, 500), Attr.STRENGTH), 1e-9)
        assertFalse(HiddenCareer.unlocked(a(500, 500, 500), Attr.STRENGTH))
        assertFalse(HiddenCareer.unlocked(a(9999, 9999, 9999), Attr.STRENGTH))
    }

    @Test fun onlyTargetAttrCourseHasValue() {
        // 涨主属性的课 = 1；随机 = 1/3（三门里只有一门是主属性）；副属性课 = 0
        assertEquals(1.0, HiddenCareer.gainWeight(Attr.STRENGTH, Attr.STRENGTH), 0.0)
        assertEquals(1.0 / 3.0, HiddenCareer.gainWeight(Attr.RANDOM, Attr.STRENGTH), 1e-9)
        assertEquals(0.0, HiddenCareer.gainWeight(Attr.INTEL, Attr.STRENGTH), 0.0)
        assertEquals(0.0, HiddenCareer.gainWeight(Attr.CHARM, Attr.STRENGTH), 0.0)
        assertEquals(0.0, HiddenCareer.gainWeight(Attr.NONE, Attr.STRENGTH), 0.0)
    }

    @Test fun formulaNeedsEnoughTotalAttr() {
        // 攻略：三属性平均 230+ 公式才好用 → 总量 690
        assertFalse(HiddenCareer.formulaReliable(a(200, 200, 200)))
        assertTrue(HiddenCareer.formulaReliable(a(240, 230, 230)))
    }

    @Test fun stopsStackingOnceUnlocked() {
        // 总量必须够 690 才走"公式可信"这条分支：600/(50+50)=6.0，power=700
        val done = a(600, 50, 50)
        assertTrue("前提：总量够，公式可信", HiddenCareer.formulaReliable(done))
        assertTrue("前提：已解锁", HiddenCareer.unlocked(done, Attr.STRENGTH))
        assertFalse("已解锁且公式可信 → 不该再堆主属性", HiddenCareer.stillWorthStacking(done, Attr.STRENGTH))
        assertTrue("没解锁 → 继续堆", HiddenCareer.stillWorthStacking(a(100, 50, 50), Attr.STRENGTH))
        // 总量低时公式不可信，倍率看着够了也要继续堆（碰运气）——见 lowTotalUnlockedStillStacks
        assertTrue(HiddenCareer.stillWorthStacking(a(60, 10, 10), Attr.STRENGTH))
    }

    @Test fun lowTotalUnlockedStillStacks() {
        // 总量 100（远低于 690）：倍率 4.0 看着早够了，但公式不可信 → 仍要继续堆
        val low = a(80, 10, 10)
        assertTrue("倍率 4.0", HiddenCareer.unlocked(low, Attr.STRENGTH))
        assertFalse("但公式不可信", HiddenCareer.formulaReliable(low))
        assertTrue("所以仍要堆", HiddenCareer.stillWorthStacking(low, Attr.STRENGTH))
    }
}
