package io.github.juwanhwang.autoqqpet.optimizer

import io.github.juwanhwang.autoqqpet.pet.Reward

/**
 * 结算奖励的种类过滤（2026-12-02）。
 *
 * 依据（用户 12-02 两张游戏截图）：
 *  - 打工结算只显示「工分 +10 / 金币 +71 / 看视频 +10」
 *  - 学习结算只显示「学分 +20 / 智力 +20」
 *  **两者从不交叉**。
 *
 * 但 `settlementView(storyId)` 有时返回的是"最近一次结算"（上一趟的），于是日志里出现
 * `kind=study ... rewards=学分:20,智力:20,工分:10,金币:71` 这种混合，导致：
 *  - 「今日实收」虚高（金币/学分被算两遍）
 *  - 实收校准的样本被污染（`learnReward` 学到偏高的值）
 *
 * 所以按种类把明显不属于它的项剔掉。冒险不参与（奖励结构还没摸清）。
 */
object SettlementFilter {

    private val WORK_ONLY = setOf("工分", "金币", "看视频")
    private val STUDY_ONLY = setOf("学分", "力量", "智力", "魅力")

    fun apply(kind: String, rewards: List<Reward>): List<Reward> = rewards.filter { r ->
        when (kind) {
            "work" -> r.name !in STUDY_ONLY
            "study" -> r.name !in WORK_ONLY
            else -> true
        }
    }
}
