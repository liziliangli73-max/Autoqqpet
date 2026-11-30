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

    @Test fun gameListNameQuestionMarkMeansLocked() {
        // 名字为 ??? 也算未解锁（即使 statusCode 看起来正常）
        val careers = listOf(CareerInfo("???", 7, statusCode = 0))
        val v = HiddenDetect.fromGameList(careers)!!
        // 名字对不上武术家 → 按"列表里没有"处理
        assertFalse(v[HiddenLine.STRENGTH]!!.unlocked)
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
