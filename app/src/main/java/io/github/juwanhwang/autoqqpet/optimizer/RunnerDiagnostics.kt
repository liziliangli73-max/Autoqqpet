package io.github.juwanhwang.autoqqpet.optimizer

import io.github.juwanhwang.autoqqpet.pet.DailyStore
import io.github.juwanhwang.autoqqpet.pet.Schedule
import io.github.juwanhwang.autoqqpet.pet.Wrap

/**
 * 诊断快照文本（设置页“反馈问题”附带）。“此刻会怎么选”是真调了一次决策（纯函数，不发包不改状态），
 * 所以能直接回答“为什么不学习/为什么一直冒险”。
 */
object RunnerDiagnostics {

    fun render(
        config: RunnerConfig, daily: DailyStore, planner: DayPlanner,
        scheduleActive: Boolean, schedule: Schedule, scheduleStatus: String,
        snapshot: Snapshot?, stage: Long?,
    ): String = buildString {
        appendLine("【设置】${config.summary()}")
        if (snapshot == null) appendLine("【读数】快照读失败（下面只有当日计数）")
        else {
            val s = snapshot
            appendLine("【读数】金币=${s.gold} 体力=${s.stamina} 清洁=${s.clean} 饼干=${s.biscuits} 香皂=${s.soap}")
            appendLine("        目录：课程 ${s.courses.size} / 岗位 ${s.jobs.size} / 冒险 ${s.adventures.size}（可做 ${s.adventures.count { it.canDo }}）被削档=${s.penalizedSubs.size}")
            // 职业列表原文（2026-12-01）：隐藏职业的解锁检测全靠这份数据的 statusCode/名字，
            // 而它实际返回什么从没被验证过。这里原样列出来，用户报障时一眼能看到。
            runCatching {
                val careers = CatalogReader.lastCareersFull()
                if (careers.isEmpty()) appendLine("        职业列表：未读到（隐藏职业检测将退回公式估算）")
                else {
                    appendLine("        职业列表 ${careers.size} 个（含未解锁）：")
                    careers.forEach { c ->
                        appendLine("          「${c.name}」type=${c.careerType} status=${c.statusCode} " +
                            "解锁=${c.unlocked}${if (c.message.isNotEmpty()) " 文案=${c.message.take(20)}" else ""}")
                    }
                }
            }
            runCatching {
                if (scheduleActive) {
                    val r = SchedulePlanner(planner).decide(schedule, daily.scheduleCursor(), { st -> daily.stepProgress(st.id) }, s)
                    appendLine("【此刻会怎么选】${r.decision.kind} ${r.decision.detail} —— ${r.decision.reason}")
                    appendLine("【依据】排班第 ${r.cursor + 1}/${schedule.steps.size} 步（第 ${daily.scheduleRound() + 1} 轮）；阻塞=${r.blocked}；跑完一轮=${if (schedule.wrap == Wrap.LOOP) "回到第一步" else "停下"}")
                    schedule.steps.forEachIndexed { i, st ->
                        val (c, mn) = daily.stepProgress(st.id)
                        appendLine("  步 ${i + 1} ${st.summary()} → 已 ${st.progressText(c, mn)}${if (!st.enabled) "（已禁用）" else ""}${if (i == r.cursor) " ← 当前" else ""}")
                    }
                } else {
                    val d = planner.decide(s)
                    appendLine("【此刻会怎么选】${d.kind} ${d.detail} —— ${d.reason}")
                    if (d.trace.isNotEmpty()) appendLine("【依据】${d.trace}")
                }
            }
            s.courses.take(12).forEach { appendLine("  课 ${it.name} ${it.durationMin}min +${it.attrGain}${it.attr} 学费${it.fee} can=${it.canDo} rate=${"%.1f".format(planner.courseRate(it))}") }
            s.jobs.take(16).forEach {
                appendLine("  岗 ${it.name} ${it.durationMin}min 金币${if (it.incomeKnown) it.income.toString() + (if (it.incomeLearned) "(实收均值)" else "") else "?"} 工分${it.points} can=${it.canDo} rate=${"%.1f".format(planner.jobRate(it))}")
            }
            s.adventures.forEach { appendLine("  冒险 ${it.name} ${if (it.durationSec in 1..299) "${it.durationSec}s" else "${it.durationMin}min"} can=${it.canDo} rate=${"%.1f".format(planner.adventureRate(it))}") }
        }
        // 0x9b62 职业树里的「属性 当前/门槛」（2026-12-01）：隐藏职业到底叫什么、要多少，
        // 只有服务器这份文案里有。之前只取了三属性总量那一组，其余全丢了。
        runCatching {
            val reqs = io.github.juwanhwang.autoqqpet.hook.HostRuntime.view.attrRequirements
            if (reqs.isEmpty()) {
                appendLine("【职业门槛】未读到（0x9b62 还没采过；属性读取开关打开后每小时一次）")
            } else {
                val careers = reqs.filter { !it.isTotal }
                // 重要：这些数字**不是隐藏职业的解锁门槛**。
                // 2026-12-01 真机数据：need 全是 3/5/7/11/24/113/225/412 这类小数字，
                // 而 current（三属性总量）是 1484/613/301 —— 早就远超，所以它们不可能是门槛；
                // docs/pet-commands.md 自己也写着「逐职业“当前/要求”仅供参考」「门槛不当决策输入」。
                // 这里只原样列出（可能对辨认职业有用），不要拿来算解锁。
                appendLine("【职业树原文】共 ${reqs.size} 条（职业 ${careers.size} 条）；⚠️ 这些数字不是解锁门槛，仅供参考：")
                careers.take(30).forEach { r ->
                    val ctx = r.context.filter { it.isLetterOrDigit() || it in "（）()" }.takeLast(24)
                    appendLine("  ${r.attr} ${r.current}/${r.need}${if (ctx.isNotBlank()) "  ← $ctx" else ""}")
                }
                if (careers.size > 30) appendLine("  …另有 ${careers.size - 30} 条")
            }
        }
        // 疲劳降效采样（2026-12-02）：求解器的 480/720 三档没有出处，靠这里攒实测点拟合。
        // 只列已经攒到的点；一个都没有就不占版面。
        daily.fatigueSamples().takeIf { it.isNotBlank() }?.let { raw ->
            val pts = raw.split(',').mapNotNull { e ->
                val p = e.split(':')
                val m = p.getOrNull(0)?.toIntOrNull(); val r = p.getOrNull(1)?.toIntOrNull()
                if (m != null && r != null) m to r else null
            }
            if (pts.isNotEmpty()) {
                appendLine("【疲劳采样】共 ${pts.size} 个点（学工分钟→收益占比，每 30 分钟取该段最低）：")
                appendLine("  " + pts.joinToString("、") { "${it.first}min ${it.second}%" })
                // 粗拟合：找出第一个明显跌破 90% / 50% / 20% 的位置，作为分档参考
                fun firstBelow(t: Int): Int? = pts.firstOrNull { it.second < t }?.first
                val a = firstBelow(90); val b = firstBelow(50); val c = firstBelow(20)
                if (a != null || b != null || c != null) {
                    appendLine("  粗拟合：跌破 90% @ ${a ?: "?"}min，跌破 50% @ ${b ?: "?"}min，跌破 20% @ ${c ?: "?"}min")
                    appendLine("  （当前模型假设 480min 起 25%、720min 起 10%；点越多越准）")
                }
            }
        }
        appendLine("【学园阶段】${stage ?: "?"}")
        appendLine("【当日计数】${daily.snapshot()}")
        appendLine("【今日实收】${daily.rewards().entries.joinToString(" ") { "${it.key}+${it.value}" }.ifBlank { "暂无" }} ｜ 起始金币 ${daily.goldStart()}")
        appendLine("【历史实收均值】${daily.learnedSummary()}")
        appendLine("【当日决策统计】${daily.decisionStatsText()}")
        appendLine("【台账】${daily.ledgerSummary()}")
        if (scheduleStatus.isNotEmpty()) appendLine("【$scheduleStatus】")
        appendLine("【当日日志】共 ${daily.logLines()} 行（末尾见下）")
        append(daily.logTailChars(100_000))
    }
}
