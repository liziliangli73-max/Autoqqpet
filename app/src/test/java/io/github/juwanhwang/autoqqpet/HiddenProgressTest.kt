package io.github.juwanhwang.autoqqpet

import io.github.juwanhwang.autoqqpet.optimizer.HiddenCareer
import io.github.juwanhwang.autoqqpet.optimizer.HiddenLine
import io.github.juwanhwang.autoqqpet.optimizer.HiddenProgress
import io.github.juwanhwang.autoqqpet.pet.Attr
import io.github.juwanhwang.autoqqpet.pet.Attributes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 隐藏职业逐条解锁（2026-11-30，用户要求「解锁完自动切下一个」）。
 *
 * 关键行为：
 *  - 解锁一条后，下一条要自动换（而不是像之前那样直接转去赚钱）；
 *  - 三条全解锁完才返回 null（转赚钱）；
 *  - 已解锁集合必须持久化——只看当前倍率会来回震荡（副属性涨了倍率会掉回去）。
 */
class HiddenProgressTest {

    private fun a(s: Long, i: Long, c: Long) = Attributes(s, i, c)

    @Test fun linesMapToAttrsInFixedOrder() {
        assertEquals(Attr.STRENGTH, HiddenLine.STRENGTH.attr)
        assertEquals(Attr.INTEL, HiddenLine.INTEL.attr)
        assertEquals(Attr.CHARM, HiddenLine.CHARM.attr)
        assertEquals(listOf("武术家", "造梦师", "大明星"), HiddenLine.all().map { it.careerName })
    }

    @Test fun picksNextUnfinishedLine() {
        // 力量已解锁 → 下一条该在智力/魅力里挑
        val attrs = a(600, 100, 100)
        val next = HiddenProgress.nextLine(attrs, setOf(HiddenLine.STRENGTH))
        assertTrue("必须换到下一条，不能还是力量", next != HiddenLine.STRENGTH)
        assertEquals("智力与魅力缺口相同（2.4×700-100=1580），主属性并列 → 按固定顺序取智力",
            HiddenLine.INTEL, next)
    }

    @Test fun allDoneReturnsNull() {
        val attrs = a(600, 100, 100)
        assertNull(
            "三条全解锁完 → null（调用方据此转去赚钱）",
            HiddenProgress.nextLine(attrs, HiddenLine.all().toSet()),
        )
    }

    @Test fun emptyDonePicksSmallestGap() {
        // 力量 300/(200)=1.5 差 180；智力 100/(400)=0.25 差 860；魅力 100/(400) 差 860
        val attrs = a(300, 100, 100)
        assertEquals(HiddenLine.STRENGTH, HiddenProgress.nextLine(attrs, emptySet()))
    }

    @Test fun detectsAlreadyUnlockedFromAttrs() {
        // 力量 600/(50+50)=6.0 → 已解锁；其余未到
        val attrs = a(600, 50, 50)
        val done = HiddenProgress.detectUnlocked(attrs)
        assertEquals(setOf(HiddenLine.STRENGTH), done)
        // 下一条应该是智力或魅力（都不够），不该再是力量
        assertTrue(HiddenProgress.nextLine(attrs, done) != HiddenLine.STRENGTH)
    }

    @Test fun detectIgnoresUnreliableFormula() {
        // 总量 100 < 690：倍率再高也不补记（公式不可信，避免误判）
        val low = a(80, 10, 10)
        assertTrue(HiddenCareer.unlocked(low, Attr.STRENGTH))
        assertEquals(emptySet<HiddenLine>(), HiddenProgress.detectUnlocked(low))
    }

    @Test fun noOscillationAfterUnlock() {
        // 这是持久化存在的理由：解锁后副属性继续涨，力量倍率会掉回 2.4 以下。
        // 若只看当前倍率，会误判成"没解锁"又回去练力量。
        val afterUnlock = a(600, 150, 150)   // 600/300 = 2.0 < 2.4
        assertTrue("倍率已掉回阈值以下", !HiddenCareer.unlocked(afterUnlock, Attr.STRENGTH))
        assertEquals("但 detect 会漏判——所以必须靠持久化集合", emptySet<HiddenLine>(),
            HiddenProgress.detectUnlocked(afterUnlock))
        // 传了已解锁集合就不会回头练力量
        val next = HiddenProgress.nextLine(afterUnlock, setOf(HiddenLine.STRENGTH))
        assertTrue("不能回头练已解锁的力量", next != HiddenLine.STRENGTH)
    }

    @Test fun describeShowsProgress() {
        val attrs = a(600, 100, 100)
        val txt = HiddenProgress.describe(attrs, setOf(HiddenLine.STRENGTH), HiddenLine.INTEL)
        assertTrue("已解锁的要打勾：$txt", txt.contains("武术家 ✓"))
        assertTrue("在练的要标出来：$txt", txt.contains("造梦师 进行中"))
        assertTrue("没开始的只写名字：$txt", txt.contains("大明星"))
    }
}

/** 手动指定已解锁（2026-12-01，用户指出：自动检测读不到真实解锁状态）。 */
class HiddenManualOverrideTest {

    private fun parse(raw: String) = raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        .mapNotNull { HiddenLine.byName(it) }.toSet()

    @Test fun parseChineseNames() {
        assertEquals(setOf(HiddenLine.STRENGTH), parse("力量"))
        assertEquals(setOf(HiddenLine.INTEL, HiddenLine.CHARM), parse("智力,魅力"))
        assertEquals(emptySet<HiddenLine>(), parse(""))
        assertEquals(emptySet<HiddenLine>(), parse(", ,"))
    }

    @Test fun unknownNameIgnored() {
        // 打错或写法不同（比如写成"武功家"）不该炸，只是忽略
        assertEquals(setOf(HiddenLine.STRENGTH), parse("力量,武功家"))
    }

    @Test fun acceptsCareerNameToo() {
        // 职业名与属性名都认：设置标题写的是"已解锁武术家"，但值可能是"力量"
        assertEquals(setOf(HiddenLine.STRENGTH), parse("武术家"))
        assertEquals(setOf(HiddenLine.INTEL, HiddenLine.CHARM), parse("造梦师,大明星"))
        assertEquals(setOf(HiddenLine.STRENGTH), parse("力量"))
        assertEquals(HiddenLine.STRENGTH, HiddenLine.byName("力量"))
        assertEquals(HiddenLine.STRENGTH, HiddenLine.byName("武术家"))
    }

    @Test fun manualBeatsAutomaticForPicking() {
        // 手动说力量已解锁 → 下一条必须从剩下的两条里选
        val attrs = Attributes(600, 100, 100)
        val done = setOf(HiddenLine.STRENGTH)
        val next = HiddenProgress.nextLine(attrs, done)
        assertTrue("不能回头练已解锁的力量", next != HiddenLine.STRENGTH)
    }

    @Test fun allManualMeansMoneyGoal() {
        // 三条都手动勾上 → 无路可练，调用方应转去赚钱
        val attrs = Attributes(100, 100, 100)
        assertNull(HiddenProgress.nextLine(attrs, HiddenLine.all().toSet()))
    }
}
