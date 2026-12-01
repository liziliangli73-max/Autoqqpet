package io.github.juwanhwang.autoqqpet.pet

/**
 * 「PK 开局失败」当天跳过（2026-12-01 用户要求）。
 *
 * 什么算开局失败：`startPk` 没回 `6900_` 开头的 storyId —— 对方拒绝、宠物不在家、
 * 已有进行中的 PK、或账号限制。这类失败**重试同一个人没用**，但换个人往往能打。
 *
 * 和「打输了」区分开：
 *  - 输给强敌是正常结果，不该计入失败，更不该拉黑；
 *  - 通用 `noteFailure` 是 3 次拉黑 3 天，对"今天暂时打不了"太重。
 *
 * 所以：单独按天计，连续 [LIMIT] 次当天跳过，**第二天自动恢复**（不写进长期拉黑名单）。
 * 纯逻辑，便于单测。
 */
object PkOpenFail {

    /** 当天连续几次开局失败就不再选这个人。2 次：一次可能是偶发（对方刚好在打）。 */
    const val LIMIT = 2

    /** 这次失败后新的连击数：同一天累加，跨天重置为 1。 */
    fun nextHits(prevHits: Int, prevDay: Int, today: Int): Int =
        if (prevDay == today) prevHits.coerceAtLeast(0) + 1 else 1

    /** 今天是否该跳过这个人（跨天的旧记录自动失效）。 */
    fun blocked(hits: Int, day: Int, today: Int): Boolean =
        day == today && hits >= LIMIT
}
