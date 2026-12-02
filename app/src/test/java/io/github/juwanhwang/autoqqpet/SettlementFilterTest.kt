package io.github.juwanhwang.autoqqpet

import io.github.juwanhwang.autoqqpet.optimizer.SettlementFilter
import io.github.juwanhwang.autoqqpet.pet.Reward
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 结算种类过滤（2026-12-02）：用户截图确认游戏里一次结算只显示一趟的奖励，
 * 但模块有时读到"最近一次结算"（上一趟的），导致学习结算里混进金币/工分。
 */
class SettlementFilterTest {

    private fun r(n: String, v: Long) = Reward(n, v)

    @Test fun studyDropsWorkRewards() {
        val mixed = listOf(r("学分", 20), r("智力", 20), r("工分", 10), r("金币", 71), r("看视频", 10))
        val out = SettlementFilter.apply("study", mixed)
        assertEquals(listOf("学分", "智力"), out.map { it.name })
    }

    @Test fun workDropsStudyRewards() {
        val mixed = listOf(r("工分", 10), r("金币", 71), r("看视频", 10), r("学分", 20), r("智力", 20))
        val out = SettlementFilter.apply("work", mixed)
        assertEquals(listOf("工分", "金币", "看视频"), out.map { it.name })
    }

    @Test fun cleanSettlementUnchanged() {
        val work = listOf(r("工分", 10), r("金币", 71), r("看视频", 10))
        assertEquals(3, SettlementFilter.apply("work", work).size)
        val study = listOf(r("学分", 20), r("智力", 20))
        assertEquals(2, SettlementFilter.apply("study", study).size)
    }

    @Test fun realDeviceCases() {
        // 12-02 日志里的两条：学习结算串了打工奖励，打工结算串了学习奖励
        val study = listOf(r("学分", 20), r("智力", 20), r("工分", 10), r("金币", 71), r("看视频", 10))
        val s = SettlementFilter.apply("study", study)
        assertEquals("学习结算不该有金币", 0L, s.filter { it.name == "金币" }.sumOf { it.amount })
        assertEquals("学习结算不该有工分", 0L, s.filter { it.name == "工分" }.sumOf { it.amount })

        val work = listOf(r("工分", 10), r("金币", 71), r("看视频", 10), r("学分", 20), r("智力", 20))
        val w = SettlementFilter.apply("work", work)
        assertEquals("打工结算不该有学分", 0L, w.filter { it.name == "学分" }.sumOf { it.amount })
        assertEquals("打工结算不该有智力", 0L, w.filter { it.name == "智力" }.sumOf { it.amount })
        assertEquals("金币要保留", 71L, w.filter { it.name == "金币" }.sumOf { it.amount })
    }

    @Test fun adventureUntouched() {
        val any = listOf(r("金币", 5), r("学分", 1))
        assertEquals(2, SettlementFilter.apply("adventure", any).size)
    }
}
