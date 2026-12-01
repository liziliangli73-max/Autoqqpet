package io.github.juwanhwang.autoqqpet.optimizer

/**
 * 「金币不够交学费时先用 PK 补」的判定（2026-12-01 用户要求）。
 *
 * 背景：求解器里根本没有 PK（[OptimalPlanner.ActKind] 只有学/工/冒险/照顾），
 * 因为它是一次同步阻塞 8.5~10.5 秒的动作，没法当 DP 的一步。但 PK 恰恰是最划算的补钱方式：
 * 一场约 40 金币 / 8 秒（≈300 金币/分钟），打工 10 分钟才 71 金币（≈7 金币/分钟），差 40 倍。
 * 而"为了凑学费去打工"占掉的正是**宝贵的全效时段**（学工累计 8 小时内 100% 收益）。
 *
 * 抽成纯函数便于单测：这两个数（8 小时、两节课缓冲）写错都会让用户白跑一整天。
 */
object TuitionPk {

    /** 全效时段上界：学工累计满 8 小时后上课只有 25%/10%，不再为学费去 PK。 */
    const val FULL_EFFICIENCY_MIN = 480

    /** 留出几节课的钱才不动手（1 会每轮都去 PK，太小；2 足够避免抖动）。 */
    const val LESSONS_BUFFER = 2

    /**
     * @param gold 当前金币
     * @param feeEach 最便宜那节课的学费
     * @param reserveGold 预留金（不能动）
     * @param pkCount 今日已 PK 次数
     * @param pkMax 每日 PK 上限
     * @param fatigueMin 今日学工累计分钟
     * @param pkReady PK 开关开着且有好友名单
     */
    fun should(
        gold: Int, feeEach: Int, reserveGold: Int,
        pkCount: Int, pkMax: Int, fatigueMin: Int, pkReady: Boolean,
    ): Boolean {
        if (!pkReady) return false
        if (feeEach <= 0) return false                    // 没课可上，补钱没意义
        if (fatigueMin >= FULL_EFFICIENCY_MIN) return false   // 已过全效时段，上课本来就不值
        if (pkMax in 0..pkCount) return false              // 次数用完了（pkMax<=0 视为不限，见下）
        val need = feeEach * LESSONS_BUFFER + reserveGold
        return gold < need
    }

    /** 还需要多少金币才算"够上课"。 */
    fun needGold(feeEach: Int, reserveGold: Int): Int = feeEach * LESSONS_BUFFER + reserveGold

    /**
     * 「先攒钱」需要的总金币：把**剩余全部课程**的学费一次攒够，再加预留金。
     *
     * 为什么按全部算：用户点这个按钮的意图是"别一边赚一边学、来回折腾"，
     * 而是一口气把钱攒够、然后专心上课。按全部算最符合这个意图。
     */
    fun needGoldForAllLessons(lessons: Long, feeEach: Int, reserveGold: Int): Long =
        lessons.coerceAtLeast(0) * feeEach.coerceAtLeast(0) + reserveGold.coerceAtLeast(0)
}
