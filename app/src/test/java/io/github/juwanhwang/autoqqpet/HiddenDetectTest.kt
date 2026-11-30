package io.github.juwanhwang.autoqqpet

import io.github.juwanhwang.autoqqpet.optimizer.CareerSource
import io.github.juwanhwang.autoqqpet.optimizer.HiddenDetect
import io.github.juwanhwang.autoqqpet.optimizer.HiddenLine
import io.github.juwanhwang.autoqqpet.pet.Attributes
import io.github.juwanhwang.autoqqpet.pet.CareerInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 隐藏职业解锁**检测**（2026-11-30，用户问「你能检测到什么时候解锁吗」）。
 *
 * 上一版只靠公式估算。这里钉住新的口径：游戏自己报告的状态（`0x9b60` statusCode）
 * 才是权威，公式只是兜底，且两者冲突时**以游戏为准**。
 */
class HiddenDetectTest {

    private fun a(s: Long, i: Long, c: Long) = Attributes(s, i, c)

    @Test fun gameListSaysUnlockedByStatusCode() {
        val careers = listOf(
            CareerInfo("武术家", 7, statusCode = 0),      // 已解锁
            CareerInfo("???", 8, statusCode = 3),         // 未解锁
            CareerInfo("大明星", 9, statusCode = 3),
        )
        val v = HiddenDetect.fromGameList(careers)!!
        assertTrue("statusCode=0 → 已解锁", v[HiddenLine.STRENGTH]!!.unlocked)
        assertEquals(CareerSource.GAME_LIST, v[HiddenLine.STRENGTH]!!.source)
        assertFalse("statusCode=3 → 未解锁", v[HiddenLine.INTEL]!!.unlocked)
        assertFalse(v[HiddenLine.CHARM]!!.unlocked)
    }

    @Test fun questionMarkNameIsLockedAtCareerLevel() {
        // 服务器把未解锁职业的名字写成 ???（statusCode=3 同时出现）。
        // 判定在 CareerInfo.unlocked 里：名字 ??? 或 status=3 都算未解锁。
        assertFalse("名字 ??? → 未解锁", CareerInfo("???", 7, statusCode = 0).unlocked)
        assertFalse("status=3 → 未解锁", CareerInfo("武术家", 7, statusCode = 3).unlocked)
        assertTrue("名字正常 + status=0 → 已解锁", CareerInfo("武术家", 7, statusCode = 0).unlocked)
    }

    @Test fun realWorldListHasNoHiddenCareerNames() {
        // 2026-12-01 真机实测的 0x9b60 原始返回：只有打工场所 + 两个未解锁的 ???
        // 里面没有任何一条叫「武术家/造梦师/大明星」→ 这份列表帮不上忙，必须返回 null，
        // 绝不能假装"游戏说未解锁"（那会让用户以为检测生效、实际永远等不到）。
        val real = listOf(
            CareerInfo("彩虹画室", 1, 0), CareerInfo("迷雾侦探所", 2, 0), CareerInfo("星尘魔法塔", 3, 0),
            CareerInfo("咕噜厨房", 4, 0), CareerInfo("竹影武馆", 5, 0),
            CareerInfo("???", 6, 3, "还没有解锁这个职业"), CareerInfo("???", 7, 3, "还没有解锁这个职业"),
            CareerInfo("风铃旅社", 8, 0),
        )
        assertNull("列表里没有隐藏职业名 → 返回 null，退回公式并如实标注", HiddenDetect.fromGameList(real))
    }

    @Test fun partialMatchStillJudges() {
        // 只要有一条能对上，就还是有用的
        val mixed = listOf(CareerInfo("武术家", 6, 3))
        val v = HiddenDetect.fromGameList(mixed)
        assertNotNull(v)
        assertFalse("status=3 → 未解锁", v!![HiddenLine.STRENGTH]!!.unlocked)
    }

    @Test fun emptyListReturnsNull() {
        assertNull("读不到职业列表 → null，交给上层换来源", HiddenDetect.fromGameList(emptyList()))
    }

    @Test fun missingCareerTreatedAsLocked() {
        val careers = listOf(CareerInfo("武术家", 7, statusCode = 0))
        val v = HiddenDetect.fromGameList(careers)!!
        assertTrue(v[HiddenLine.STRENGTH]!!.unlocked)
        assertFalse("列表里没有造梦师 → 按未解锁", v[HiddenLine.INTEL]!!.unlocked)
    }

    @Test fun gameBeatsFormula() {
        // 属性看起来"已解锁"（力量 600/(50+50)=6.0），但游戏说没解锁（statusCode=3）
        val attrs = a(600, 50, 50)
        val game = HiddenDetect.fromGameList(listOf(CareerInfo("武术家", 7, statusCode = 3)))
        val formula = HiddenDetect.fromFormula(attrs)
        assertTrue("公式认为已解锁", formula[HiddenLine.STRENGTH]!!.unlocked)
        assertFalse("游戏认为未解锁", game!![HiddenLine.STRENGTH]!!.unlocked)
        val merged = HiddenDetect.merge(game, formula)
        assertFalse("合并后以游戏为准（未解锁）", merged[HiddenLine.STRENGTH]!!.unlocked)
        assertEquals(CareerSource.GAME_LIST, merged[HiddenLine.STRENGTH]!!.source)
    }

    @Test fun formulaUsedWhenGameSilent() {
        val attrs = a(600, 50, 50)
        val merged = HiddenDetect.merge(null, HiddenDetect.fromFormula(attrs))
        assertTrue(merged[HiddenLine.STRENGTH]!!.unlocked)
        assertEquals(CareerSource.FORMULA, merged[HiddenLine.STRENGTH]!!.source)
    }

    @Test fun requirementUsesServerThresholdNotFormula() {
        // 服务器说武术家门槛是 800，当前 600 → 还差 200（公式会算 2.4×100-600 <0 = 已达成）
        val attrs = a(600, 50, 50)
        val v = HiddenDetect.fromRequirements(attrs, mapOf(HiddenLine.STRENGTH to 800L))
        assertEquals(200L, v[HiddenLine.STRENGTH]!!.gap)
        assertFalse("服务器门槛没到就不算达标", v[HiddenLine.STRENGTH]!!.unlocked)
        assertEquals(CareerSource.GAME_REQUIREMENT, v[HiddenLine.STRENGTH]!!.source)
    }

    @Test fun requirementMetMeansEligible() {
        val attrs = a(900, 50, 50)
        val v = HiddenDetect.fromRequirements(attrs, mapOf(HiddenLine.STRENGTH to 800L))
        assertEquals(0L, v[HiddenLine.STRENGTH]!!.gap)
        assertTrue(v[HiddenLine.STRENGTH]!!.unlocked)
    }

    @Test fun requirementOnlyJudgesProvidedLines() {
        val attrs = a(100, 100, 100)
        val v = HiddenDetect.fromRequirements(attrs, mapOf(HiddenLine.STRENGTH to 500L))
        assertNotNull(v[HiddenLine.STRENGTH])
        assertNull("没给门槛的路线不判定", v[HiddenLine.INTEL])
    }

    @Test fun sourcePriorityIsGameListThenRequirementThenFormula() {
        val attrs = a(300, 100, 100)
        val game = HiddenDetect.fromGameList(listOf(CareerInfo("武术家", 7, statusCode = 3)))
        val req = HiddenDetect.fromRequirements(attrs, mapOf(HiddenLine.STRENGTH to 100L))
        val formula = HiddenDetect.fromFormula(attrs)
        val merged = HiddenDetect.merge(game, req, formula)
        assertEquals("游戏列表优先级最高", CareerSource.GAME_LIST, merged[HiddenLine.STRENGTH]!!.source)
        // 去掉 game，门槛优先
        val merged2 = HiddenDetect.merge(null, req, formula)
        assertEquals(CareerSource.GAME_REQUIREMENT, merged2[HiddenLine.STRENGTH]!!.source)
    }
}
