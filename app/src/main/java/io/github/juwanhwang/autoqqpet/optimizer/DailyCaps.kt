package io.github.juwanhwang.autoqqpet.optimizer

/**
 * 每日学习/打工次数上限的判定（2026-12-01）。纯逻辑，便于单测。
 *
 * 单独抽出来是因为"到量了要不要摘掉这一类候选"这个判断同时受两个上限与两个计数影响，
 * 写在决策主干里容易写成 `&&` / `||` 混用的坑（两类都到量时必须都摘）。
 */
object DailyCaps {

    /** @param studyMax/workMax 0=不限 */
    data class Result(val dropStudy: Boolean, val dropWork: Boolean)

    fun eval(studyCount: Int, workCount: Int, studyMax: Int, workMax: Int): Result =
        Result(
            dropStudy = studyMax > 0 && studyCount >= studyMax,
            dropWork = workMax > 0 && workCount >= workMax,
        )

    /** 全部到量（学习、打工都封顶）：此时该休息，不该再排别的去凑数。 */
    fun bothCapped(r: Result): Boolean = r.dropStudy && r.dropWork
}
