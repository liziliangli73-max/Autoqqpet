package io.github.juwanhwang.autoqqpet

import io.github.juwanhwang.autoqqpet.optimizer.AutoGoal
import io.github.juwanhwang.autoqqpet.optimizer.HiddenCareer
import io.github.juwanhwang.autoqqpet.optimizer.OptimalPlanner
import io.github.juwanhwang.autoqqpet.pet.Attr
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 隐藏职业优先在**求解器里**的口径（2026-11-30）。
 *
 * [HiddenCareerTest] 钉的是倍率算法；这里钉的是「喂进去之后 DP 真的只排主属性课」——
 * 两者之间隔着 course weight 的映射，那一步最容易写错（写错的话倍率算得再对也没用，
 * 因为求解器会继续买副属性课）。
 */
class HiddenGoalPlannerTest {

    /** 三门课：涨力量（目标）、涨智力（副属性）、随机属性。时长/学费/消耗完全一样，只有属性不同。 */
    private fun input(
        goal: AutoGoal,
        stamina: Int = 100,
        clean: Int = 100,
        gold: Int = 5000,
        dayStartGold: Int = 0,
    ) = OptimalPlanner.Input(
        goal = goal, nowMin = 0, fatigueMin = 0, gold = gold,
        stamina = stamina, clean = clean, dayStartGold = dayStartGold, reserveGold = 0,
        courses = listOf(
            OptimalPlanner.CourseIn("力量课", 1, targetGain = 8.0 * HiddenCareer.gainWeight(Attr.STRENGTH, Attr.STRENGTH), fee = 20, staminaCost = 5, cleanCost = 2, durationMin = 10),
            OptimalPlanner.CourseIn("智力课", 2, targetGain = 8.0 * HiddenCareer.gainWeight(Attr.INTEL, Attr.STRENGTH), fee = 20, staminaCost = 5, cleanCost = 2, durationMin = 10),
            OptimalPlanner.CourseIn("随机课", 3, targetGain = 8.0 * HiddenCareer.gainWeight(Attr.RANDOM, Attr.STRENGTH), fee = 20, staminaCost = 5, cleanCost = 2, durationMin = 10),
        ),
        // 没有打工、没有冒险：只有上课这一条路，方便断言"排了哪些课"
        jobs = emptyList(),
        adventures = emptyList(), advPoolLeft = 0.0, biscuitPrice = 5, soapPrice = 2,
        endMin = 120,
    )

    @Test fun hiddenGoalOnlyTakesTargetAttrCourse() {
        val plan = OptimalPlanner.solve(input(AutoGoal.HIDDEN), timeBudgetMs = 60_000)
        assertNotNull("必须能解出计划", plan)
        plan!!
        assertEquals("只该排力量课（副属性课权重 0，随机课权重 1/3 排在后面）", "力量课", plan.first?.name)
        assertTrue("必须真的上了课：${plan.summary}", plan.studies > 0)
    }

    @Test fun attrGoalBehavesTheSameOnWeights() {
        // 属性优先用同一套权重（副属性 0、随机 1/3）——这是既有行为，此处只是钉住它没被改坏
        val plan = OptimalPlanner.solve(input(AutoGoal.ATTR), timeBudgetMs = 60_000)
        assertNotNull(plan)
        assertEquals("力量课", plan!!.first?.name)
    }

    @Test fun randomCourseIsWorthAThirdOfTarget() {
        // 只有随机课时，它的权重必须是 1/3 而不是 0 —— 否则"没主属性课就干等着"
        val onlyRandom = OptimalPlanner.Input(
            goal = AutoGoal.HIDDEN, nowMin = 0, fatigueMin = 0, gold = 5000,
            stamina = 100, clean = 100, dayStartGold = 0, reserveGold = 0,
            courses = listOf(
                OptimalPlanner.CourseIn("随机课", 3, targetGain = 8.0 / 3.0, fee = 20, staminaCost = 5, cleanCost = 2, durationMin = 10),
            ),
            jobs = emptyList(), adventures = emptyList(), advPoolLeft = 0.0,
            biscuitPrice = 5, soapPrice = 2, endMin = 60,
        )
        val plan = OptimalPlanner.solve(onlyRandom, timeBudgetMs = 30_000)
        assertNotNull(plan)
        assertTrue("随机课该被排上（权重 1/3 仍为正）：${plan!!.summary}", plan.studies > 0)
    }

    @Test fun hiddenGoalKeepsGoldBaselineLikeAttr() {
        // HIDDEN 与 ATTR 同口径：期末金币不得低于「早上金币」。
        // 基线 = 当前金币（今天还没赚过钱）时，上课就要花钱 → 破线 → 求解器选择不上课。
        val tight = input(AutoGoal.HIDDEN, gold = 5000, dayStartGold = 5000)
        val plan = OptimalPlanner.solve(tight, timeBudgetMs = 60_000)
        assertNotNull(plan)
        assertTrue("破基线时宁可不上课：${plan!!.summary}", plan.studies == 0)
        assertEquals("期末金币不能低于基线", 5000.0, plan.endGold, 0.01)

        // 给可亏额度后同一条基线放宽 → 可以上课
        val relaxed = OptimalPlanner.Input(
            goal = AutoGoal.HIDDEN, nowMin = 0, fatigueMin = 0, gold = 5000,
            stamina = 100, clean = 100, dayStartGold = 5000, reserveGold = 0, lossBudget = 1000,
            courses = tight.courses, jobs = emptyList(), adventures = emptyList(),
            advPoolLeft = 0.0, biscuitPrice = 5, soapPrice = 2, endMin = 60,
        )
        val p2 = OptimalPlanner.solve(relaxed, timeBudgetMs = 60_000)
        assertNotNull(p2)
        assertTrue("放宽后该上课：${p2!!.summary}", p2.studies > 0)
    }

    @Test fun attrLikeCoversBothGoals() {
        assertTrue(AutoGoal.ATTR.attrLike)
        assertTrue(AutoGoal.HIDDEN.attrLike)
        assertTrue("金币优先不是属性目标", !AutoGoal.GOLD.attrLike)
        assertTrue("工分优先不是属性目标", !AutoGoal.POINTS.attrLike)
    }
}
