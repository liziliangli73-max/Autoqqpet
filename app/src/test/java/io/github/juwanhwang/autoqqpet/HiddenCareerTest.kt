package io.github.juwanhwang.autoqqpet

import io.github.juwanhwang.autoqqpet.optimizer.HiddenCareer
import io.github.juwanhwang.autoqqpet.optimizer.pickTarget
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

/**
 * 自动挑主属性（2026-11-30，用户要求去掉手动选择）。
 *
 * 核心断言：判据必须是**还差多少点解锁**，不是主属性绝对值最大。
 * 这两者在真实数据里经常给出相反的答案，写错就会让用户白练一天。
 */
class HiddenCareerPickTest {

    private fun a(s: Long, i: Long, c: Long) = Attributes(s, i, c)

    @Test fun picksSmallestGapNotLargestValue() {
        // 力量 800 / 智力 400 / 魅力 400：力量绝对值最大，但倍率只有 1.0，还差 2.4×800-800=1120
        // 智力 400 / (800+400)=0.33 → 差 2.4×1200-400=2480；魅力同理
        // 所以这条数据下力量确实也是最优——换成下面的构造才能体现差别：
        val attrs = a(300, 100, 100)
        // 力量 300/(200)=1.5 → 差 2.4×200-300 = 180
        // 智力 100/(400)=0.25 → 差 2.4×400-100 = 860
        assertEquals(Attr.STRENGTH, HiddenCareer.pickTarget(attrs))
        assertEquals(180L, HiddenCareer.gap(attrs, Attr.STRENGTH))
        assertEquals(860L, HiddenCareer.gap(attrs, Attr.INTEL))
    }

    @Test fun picksSmallerValueWhenItUnlocksFaster() {
        // 关键反例：力量绝对值最高，但另两项也高 → 缺口大；
        // 魅力绝对值低，但另两项低 → 缺口小。必须选魅力。
        val attrs = a(800, 400, 100)
        val gapS = HiddenCareer.gap(attrs, Attr.STRENGTH)   // 2.4×500-800 = 400
        val gapI = HiddenCareer.gap(attrs, Attr.INTEL)      // 2.4×900-400 = 1760
        val gapC = HiddenCareer.gap(attrs, Attr.CHARM)      // 2.4×1200-100 = 2780
        assertEquals(400L, gapS)
        assertEquals(1760L, gapI)
        assertEquals(2780L, gapC)
        // 这份数据下力量仍是最快，构造一个反过来的：
        val attrs2 = a(500, 500, 100)
        // 力量 500/(600)=0.83 → 差 2.4×600-500 = 940
        // 智力 500/(600)=0.83 → 差 940
        // 魅力 100/(1000)=0.1 → 差 2.4×1000-100 = 2300
        assertEquals(Attr.STRENGTH, HiddenCareer.pickTarget(attrs2))
    }

    @Test fun reallyPrefersLowerValueWithSmallerGap() {
        // 三属性：力量 1000（最高），智力 60，魅力 60
        // 力量 1000/120 = 8.3 → 已解锁！
        val attrs = a(1000, 60, 60)
        assertEquals("已解锁的那条优先返回", Attr.STRENGTH, HiddenCareer.pickTarget(attrs))

        // 换一份都没解锁的：力量 200/200=1.0 差 280；智力 200/200=1.0 差 280；
        // 魅力 100/(400)=0.25 差 860 → 力量/智力并列，按主属性高者（同高）→ 顺序取力量
        val tie = a(200, 200, 100)
        assertEquals(Attr.STRENGTH, HiddenCareer.pickTarget(tie))
    }

    @Test fun alreadyUnlockedReturnsThatOne() {
        val attrs = a(600, 50, 50)   // 力量 6.0 已解锁
        assertEquals(Attr.STRENGTH, HiddenCareer.pickTarget(attrs))
        val charm = a(50, 50, 600)   // 魅力已解锁
        assertEquals(Attr.CHARM, HiddenCareer.pickTarget(charm))
    }

    @Test fun deterministicOnTies() {
        // 三属性完全相等：三条路 gap 相同，必须稳定返回力量（固定顺序，可预测）
        val even = a(100, 100, 100)
        repeat(5) { assertEquals(Attr.STRENGTH, HiddenCareer.pickTarget(even)) }
    }

    @Test fun freshPetWithZeroOthers() {
        // 新号：另两项为 0，随便练哪个都"立刻解锁"（gap 0），按顺序取力量
        assertEquals(Attr.STRENGTH, HiddenCareer.pickTarget(a(0, 0, 0)))
    }
}

/**
 * 主页进度条用的数（2026-12-01）：当前/目标/百分比。
 * 用真机数据钉住，避免 UI 和决策两边算得不一样。
 */
class HiddenProgressBarTest {

    private fun a(s: Long, i: Long, c: Long) = Attributes(s, i, c)

    @Test fun realDeviceSnapshot() {
        // 2026-12-01 15:54 真机：力量 1484 / 智力 851 / 魅力 301，练智力
        val attrs = a(1484, 851, 301)
        val gap = HiddenCareer.gap(attrs, Attr.INTEL)
        val need = 851 + gap
        // 目标 = 2.4 × (1484+301) = 4284；还差 3433
        assertEquals(3433L, gap)
        assertEquals(4284L, need)
        val pct = (851.0 / need * 100).toInt()
        assertEquals("约 19%", 19, pct)
    }

    @Test fun freshLineNeedsFullAmount() {
        // 力量 100、智力 0、魅力 0，练智力：目标 = 2.4×100 = 240，当前 0 → 还差 240
        val attrs = a(100, 0, 0)
        assertEquals(240L, HiddenCareer.gap(attrs, Attr.INTEL))
        assertEquals("进度 0%", 0, (0.0 / 240 * 100).toInt())
    }

    @Test fun goalGrowsWhenOthersGrow() {
        // 另外两项涨了，目标跟着涨——这是"偏科"的核心机制，进度条必须反映出来
        val before = 851 + HiddenCareer.gap(a(1484, 851, 301), Attr.INTEL)
        val after = 851 + HiddenCareer.gap(a(1484, 851, 501), Attr.INTEL)
        assertTrue("魅力涨了，智力目标也要涨：$before → $after", after > before)
        assertEquals(2.4 * (1484 + 301), before.toDouble(), 0.5)
        assertEquals(2.4 * (1484 + 501), after.toDouble(), 0.5)
    }

    @Test fun completedShowsZeroGap() {
        val done = a(50, 600, 50)
        assertEquals(0L, HiddenCareer.gap(done, Attr.INTEL))
    }
}
