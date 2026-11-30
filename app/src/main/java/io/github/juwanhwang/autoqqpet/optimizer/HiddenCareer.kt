package io.github.juwanhwang.autoqqpet.optimizer

import io.github.juwanhwang.autoqqpet.pet.Attr
import io.github.juwanhwang.autoqqpet.pet.Attributes

/**
 * 隐藏职业解锁进度（2026-11-30 新增「隐藏职业优先」目标）。
 *
 * 【游戏规则】三属性里**偏科**才能解锁隐藏职业（武术家 / 梦境旅人(造梦师) / 大明星），
 * 判据是「目标主属性 ≥ (其余两属性之和) × 倍率」。倍率按攻略实测在 2.0~2.4 之间：
 * 2.2 开始能"上课抽奖"，2.4 稳；属性总量太低（三属性平均不到 230）时公式不准，
 * 只能碰运气。
 *
 * 【为什么不能直接用「属性优先」】属性优先的目标是**主属性绝对值最大**，它会在主属性
 * 已经够解锁之后继续堆主属性——那时多堆 1 点主属性的边际价值是 0（解锁早已达成），
 * 而少 1 点副属性反而能提高倍率。本目标把「倍率」当目标函数，所以：
 *  - 倍率没到阈值：主属性收益最高（涨它最直接抬倍率）；
 *  - 倍率到了阈值：**停止**堆主属性，剩下的时间该去赚钱/打工（解锁后属性不再有价值）；
 *  - 副属性只会拉低倍率，所以本目标下副属性课一律不排（除非该课同时涨主属性）。
 *
 * 纯逻辑、无 Android 依赖，可单测。
 */
object HiddenCareer {

    /** 判定用的默认倍率：2.4 是攻略里"稳"的档位。 */
    const val DEFAULT_RATIO = 2.4

    /** 属性总量低于这个值时倍率公式不可靠（攻略：全属性平均 230+ 才好用）。 */
    const val MIN_TOTAL_FOR_FORMULA = 690L

    /**
     * 解锁进度：主属性 ÷ (其余两属性之和)。分母为 0 时返回 [Double.MAX_VALUE]（除零保护，
     * 表示"副属性还是 0，随便涨点主属性就够"）。
     */
    fun ratio(main: Long, other1: Long, other2: Long): Double {
        val denom = (other1 + other2).toDouble()
        return if (denom <= 0.0) Double.MAX_VALUE else main / denom
    }

    /** 从三属性算目标主属性的倍率。 */
    fun ratio(attrs: Attributes, target: Attr): Double = when (target) {
        Attr.STRENGTH -> ratio(attrs.strength, attrs.intel, attrs.charm)
        Attr.INTEL -> ratio(attrs.intel, attrs.strength, attrs.charm)
        Attr.CHARM -> ratio(attrs.charm, attrs.strength, attrs.intel)
        else -> 0.0
    }

    /** 是否已达解锁阈值。 */
    fun unlocked(attrs: Attributes, target: Attr, ratio: Double = DEFAULT_RATIO): Boolean =
        this.ratio(attrs, target) >= ratio

    /**
     * 倍率公式当前是否可信（属性总量够大）。不可信时只能靠上课次数"碰运气"，
     * 此时 [unlocked] 的结论不该被当成定论——调用方应当继续堆主属性。
     */
    fun formulaReliable(attrs: Attributes): Boolean = attrs.power >= MIN_TOTAL_FOR_FORMULA

    /**
     * 距离解锁还差多少主属性（给定阈值）。
     * 已解锁返回 0；公式不可信时也返回 0（无法可靠估算，按"继续堆"处理，由调用方决定）。
     *
     * 推导：要 main ≥ ratio × (o1+o2)，当前 main 固定、副属性不再增长时
     * 还差 `ratio × (o1+o2) - main`。
     */
    fun gap(main: Long, other1: Long, other2: Long, ratio: Double = DEFAULT_RATIO): Long {
        val need = Math.ceil(ratio * (other1 + other2)).toLong()
        return (need - main).coerceAtLeast(0L)
    }

    fun gap(attrs: Attributes, target: Attr, ratio: Double = DEFAULT_RATIO): Long = when (target) {
        Attr.STRENGTH -> gap(attrs.strength, attrs.intel, attrs.charm, ratio)
        Attr.INTEL -> gap(attrs.intel, attrs.strength, attrs.charm, ratio)
        Attr.CHARM -> gap(attrs.charm, attrs.strength, attrs.intel, ratio)
        else -> 0L
    }

    /**
     * 这门课对这个目标是否"有正面价值"：
     *  - 涨目标主属性 → 有价值（直接抬倍率）；
     *  - 涨副属性 → **无价值**（只会拉低倍率）；
     *  - 随机属性 → 有价值但只按 1/3 计（三门里只有一门是主属性）；
     *  - 其他/无属性 → 无价值。
     * 返回的是"每点属性折算成目标主属性的等效系数"，供求解器当收益用。
     */
    fun gainWeight(courseAttr: Attr, target: Attr): Double = when {
        courseAttr == target -> 1.0
        courseAttr == Attr.RANDOM -> 1.0 / 3.0
        else -> 0.0
    }

    /**
     * 解锁之后是否还值得继续堆主属性。**不值得**——解锁是门槛型目标，过了就不再产生价值；
     * 剩下的时间应当转去赚钱（打工/冒险），而不是继续买课。
     */
    fun stillWorthStacking(attrs: Attributes, target: Attr, ratio: Double = DEFAULT_RATIO): Boolean =
        !(formulaReliable(attrs) && unlocked(attrs, target, ratio))
}

/**
 * 自动挑主属性（2026-11-30，用户要求）：隐藏职业优先挡下不让用户选「练哪个」，
 * 由模块读三属性自己挑**最容易解锁**的那条路。
 *
 * 【为什么不能挑"绝对值最大"】三条路的解锁成本完全不同：主属性 800、另两项各 400 时
 * 倍率只有 1.0，还差 `2.4×800 - 800 = 1120` 点；而主属性 300、另两项各 100 时倍率 1.5，
 * 只差 `2.4×200 - 300 = 180` 点。后者属性少得多却更快解锁——所以判据必须是
 * [gap]（还差多少主属性），不是主属性本身。
 *
 * 【并列时怎么选】gap 相同就选**主属性更高**的那个（同样一步到位，练高的那个能让
 * 最终倍率更稳、也更快在解锁后转去赚钱）；再并列就按 力量→智力→魅力 的固定顺序，
 * 保证同一份输入每次给同一个答案（可预测、可单测）。
 *
 * 读不到属性（[attrs] 为 null）时返回 null，由调用方决定回退（沿用用户设置或按未解锁处理）。
 */
fun HiddenCareer.pickTarget(attrs: Attributes, ratio: Double = DEFAULT_RATIO): Attr? {
    val candidates = listOf(Attr.STRENGTH, Attr.INTEL, Attr.CHARM)
    // 已解锁的那条路优先（此时不必再练，调用方会转去赚钱）；都没解锁才比 gap
    candidates.firstOrNull { unlocked(attrs, it, ratio) }?.let { return it }
    return candidates
        .map { it to gap(attrs, it, ratio) }
        .minWithOrNull(
            compareBy<Pair<Attr, Long>> { it.second }
                .thenByDescending { attrs.of(it.first) },
        )
        ?.first
}

/**
 * 已解锁的隐藏职业路线（2026-11-30，用户要求「解锁完自动切下一个」）。
 *
 * 【为什么必须持久化】解锁是一次性事件，但三属性会继续涨——解锁后如果只靠"当前倍率 ≥ 2.4"
 * 判断，下一条路的判定会被已解锁那条的属性污染，而且"已经解锁过"这个事实本身
 * 不能从属性反推（属性只涨不跌，但倍率会因为副属性上涨而回落）。所以解锁状态单独记。
 *
 * 【为什么不能只记倍率】解锁后继续练下一条路时，已解锁那条的主属性还在涨（如果课程重叠），
 * 或者副属性上涨让它的倍率掉回 2.4 以下——那时若只看当前倍率，会误判成"没解锁"、
 * 又回去练它，来回震荡。记下来就不会。
 */
enum class HiddenLine(val attr: Attr, val careerName: String, val attrName: String) {
    STRENGTH(Attr.STRENGTH, "武术家", "力量"),
    INTEL(Attr.INTEL, "造梦师", "智力"),
    CHARM(Attr.CHARM, "大明星", "魅力");

    companion object {
        fun of(a: Attr): HiddenLine? = entries.firstOrNull { it.attr == a }
        /** 全部路线，顺序固定（力量→智力→魅力），保证同输入同结果。 */
        fun all(): List<HiddenLine> = entries.toList()

        /**
         * 按用户可读名找路线：属性名（力量/智力/魅力）或职业名（武术家/造梦师/大明星）都认。
         * 为什么要两套：设置里的开关标题写的是职业名，但存的值一直是属性名——
         * 只认一种就会像 2026-12-01 那样匹配不上、手动指定静默失效（单测抓到的真 bug）。
         */
        fun byName(n: String): HiddenLine? =
            entries.firstOrNull { it.attrName == n } ?: entries.firstOrNull { it.careerName == n }
    }
}

/**
 * 隐藏职业路线的进度管理器：判断哪条已解锁、下一条该练哪个。
 *
 * 纯逻辑，已解锁集合由调用方传入/保存（QQ 进程侧落在 DailyStore）。
 */
object HiddenProgress {

    /**
     * 挑下一个要练的路线。
     *
     * @param done 已确认解锁的路线
     * @return 下一条要练的；**全都解锁完了返回 null**（调用方据此转去赚钱）
     *
     * 选择口径与单条时一致：在**尚未解锁**的路线里挑 gap 最小的；
     * 并列时主属性高者优先，再并列按 力量→智力→魅力 固定顺序。
     */
    fun nextLine(attrs: Attributes, done: Set<HiddenLine>, ratio: Double = HiddenCareer.DEFAULT_RATIO): HiddenLine? {
        val remaining = HiddenLine.all().filter { it !in done }
        if (remaining.isEmpty()) return null
        return remaining
            .map { it to HiddenCareer.gap(attrs, it.attr, ratio) }
            .minWithOrNull(
                compareBy<Pair<HiddenLine, Long>> { it.second }
                    .thenByDescending { attrs.of(it.first.attr) },
            )
            ?.first
    }

    /**
     * 按当前属性判定哪些路线**已经**解锁（用于补记：用户可能在官方界面自己练到了）。
     * 只补记倍率确实够的；公式不可信（总量不足）时不补记，避免误判。
     */
    fun detectUnlocked(attrs: Attributes, ratio: Double = HiddenCareer.DEFAULT_RATIO): Set<HiddenLine> {
        if (!HiddenCareer.formulaReliable(attrs)) return emptySet()
        return HiddenLine.all().filter { HiddenCareer.unlocked(attrs, it.attr, ratio) }.toSet()
    }

    /** 进度文案（日志/界面用）：`武术家 ✓ / 造梦师 ✓ / 大明星 进行中` */
    fun describe(attrs: Attributes, done: Set<HiddenLine>, current: HiddenLine?): String =
        HiddenLine.all().joinToString(" / ") { line ->
            when {
                line in done -> "${line.careerName} ✓"
                line == current -> "${line.careerName} 进行中（还差 ${HiddenCareer.gap(attrs, line.attr)} 点${attrName(line.attr)}）"
                else -> line.careerName
            }
        }

    private fun attrName(a: Attr): String = when (a) {
        Attr.STRENGTH -> "力量"; Attr.INTEL -> "智力"; Attr.CHARM -> "魅力"; else -> "属性"
    }
}

/**
 * 隐藏职业的**权威解锁判据**（2026-11-30 追加，用户问「你能检测到什么时候解锁吗」）。
 *
 * 上一版只靠公式估算（主属性 ≥ 2.4 × 其余之和）。那只是**攻略经验值**，不是游戏口径，
 * 有三个不可靠之处：
 *  1. 阈值 2.0~2.4 是个区间，且随属性总量浮动（总量低时公式不准）；
 *  2. 文档明确写着"每次上课 = 一次解锁判定"，也就是**解锁带随机性**，不是够数就必得；
 *  3. 解锁后副属性继续涨会让倍率掉回阈值以下，公式会把"已解锁"判成"未解锁"。
 *
 * 游戏自己给了两个可靠来源：
 *  - **[CareerSource.GAME_LIST]** `0x9b60` 职业总览的 `statusCode`：`3` 或名字为 `???` = 未解锁。
 *    这是最直接的权威判据——服务器直接告诉你这个职业开没开。
 *  - **[CareerSource.GAME_REQUIREMENT]** `0x9b62` 职业树文案里逐职业的 `力量当前/门槛`：
 *    门槛是**服务器算好的**解锁要求，比攻略的 2.4 倍率准。当前 ≥ 门槛即达成（但可能仍在抽奖）。
 *
 * 本对象的职责：把"游戏说什么"翻译成"哪条路已解锁 / 下一条练哪个"，
 * 并且在游戏数据读不到时**退回公式估算**并标明来源，让日志和界面能说清依据。
 */
enum class CareerSource {
    /** 游戏职业总览的 statusCode（最权威）。 */
    GAME_LIST,
    /** 游戏职业树里的"当前/门槛"（权威，但只到"属性达标"，不保证已抽中）。 */
    GAME_REQUIREMENT,
    /** 攻略公式估算（兜底；游戏数据读不到时用）。 */
    FORMULA,
}

/** 一条隐藏职业路线的判定结果。 */
data class HiddenVerdict(
    val line: HiddenLine,
    val unlocked: Boolean,
    /** 依据来源。 */
    val source: CareerSource,
    /** 还差多少（GAME_REQUIREMENT 下是服务器门槛差；FORMULA 下是公式差；GAME_LIST 未解锁时可能为 0=未知）。 */
    val gap: Long = 0,
    /** 人类可读说明（进日志/诊断）。 */
    val detail: String = "",
)

object HiddenDetect {

    /**
     * 用**游戏职业列表**（`0x9b60` 的 statusCode）判定。
     *
     * @param careers 服务器返回的职业条目（含未解锁的，名字可能是 `???`）
     * @param names 各路线对应的职业名（用于匹配；匹配不上就靠 statusCode）
     * @return 判定结果；列表为空返回 null（读不到，交给上层换来源）
     */
    fun fromGameList(
        careers: List<io.github.juwanhwang.autoqqpet.pet.CareerInfo>,
        names: Map<HiddenLine, String> = defaultNames(),
    ): Map<HiddenLine, HiddenVerdict>? {
        if (careers.isEmpty()) return null
        // 2026-12-01 真机数据：0x9b60 返回的是「彩虹画室/迷雾侦探所/星尘魔法塔/咕噜厨房/
        // 竹影武馆/风铃旅社」这些**打工场所**，外加两个未解锁的 `???`。里面**没有任何一条**
        // 叫「武术家/造梦师/大明星」——那三个名字来自攻略，不是这份列表里的名字。
        //
        // 所以：一条都匹配不上时**返回 null**，表示"这份列表对隐藏职业判断帮不上忙"，
        // 让上层退回公式估算并如实标注"可能误判"。绝不能假装"游戏说未解锁"——
        // 那会让用户以为检测生效了，实际上永远等不到解锁。
        val hits = HiddenLine.all().mapNotNull { line -> careers.firstOrNull { it.name == names[line] } }
        if (hits.isEmpty()) return null
        val out = LinkedHashMap<HiddenLine, HiddenVerdict>()
        for (line in HiddenLine.all()) {
            val hit = careers.firstOrNull { it.name == names[line] }
            out[line] = if (hit == null) {
                HiddenVerdict(line, unlocked = false, source = CareerSource.GAME_LIST,
                    detail = "职业列表里没有「${names[line]}」")
            } else {
                HiddenVerdict(line, unlocked = hit.unlocked, source = CareerSource.GAME_LIST,
                    detail = "statusCode=${hit.statusCode} name=${hit.name}")
            }
        }
        return out
    }

    /**
     * 用**游戏职业树的"当前/门槛"**判定（`0x9b62` 文案里的 `力量当前/门槛`）。
     *
     * 注意：这里判的是"属性达标"，而游戏还要"上课抽奖"才真正解锁。
     * 所以 `unlocked=true` 只代表**够条件了**，不代表已经抽中——调用方应把它当作
     * "可以继续练/可以开始抽奖"，真正的解锁仍以 [fromGameList] 为准。
     *
     * @param requirements 各路线对应的门槛（服务器给的数字）；缺的路线不做判定
     * @param attrs 当前三属性
     */
    fun fromRequirements(
        attrs: io.github.juwanhwang.autoqqpet.pet.Attributes,
        requirements: Map<HiddenLine, Long>,
    ): Map<HiddenLine, HiddenVerdict> {
        val out = LinkedHashMap<HiddenLine, HiddenVerdict>()
        for (line in HiddenLine.all()) {
            val need = requirements[line] ?: continue
            val cur = attrs.of(line.attr)
            val gap = (need - cur).coerceAtLeast(0L)
            out[line] = HiddenVerdict(
                line, unlocked = gap == 0L, source = CareerSource.GAME_REQUIREMENT, gap = gap,
                detail = "${attrName(line.attr)} $cur/$need（服务器门槛）",
            )
        }
        return out
    }

    /** 公式兜底判定（游戏数据读不到时）。 */
    fun fromFormula(
        attrs: io.github.juwanhwang.autoqqpet.pet.Attributes,
        ratio: Double = HiddenCareer.DEFAULT_RATIO,
    ): Map<HiddenLine, HiddenVerdict> = HiddenLine.all().associateWith { line ->
        HiddenVerdict(
            line,
            unlocked = HiddenCareer.formulaReliable(attrs) && HiddenCareer.unlocked(attrs, line.attr, ratio),
            source = CareerSource.FORMULA,
            gap = HiddenCareer.gap(attrs, line.attr, ratio),
            detail = "${attrName(line.attr)} ${attrs.of(line.attr)}，还差 ${HiddenCareer.gap(attrs, line.attr, ratio)}（公式估算，阈值 $ratio）",
        )
    }

    /**
     * 合并多个来源：**权威优先**。GAME_LIST > GAME_REQUIREMENT > FORMULA。
     * 同一路线取最高优先级的判定。
     */
    fun merge(vararg sources: Map<HiddenLine, HiddenVerdict>?): Map<HiddenLine, HiddenVerdict> {
        val rank = mapOf(CareerSource.GAME_LIST to 3, CareerSource.GAME_REQUIREMENT to 2, CareerSource.FORMULA to 1)
        val out = LinkedHashMap<HiddenLine, HiddenVerdict>()
        for (m in sources) {
            if (m == null) continue
            for ((line, v) in m) {
                val cur = out[line]
                if (cur == null || (rank[v.source] ?: 0) > (rank[cur.source] ?: 0)) out[line] = v
            }
        }
        return out
    }

    fun defaultNames(): Map<HiddenLine, String> = HiddenLine.all().associateWith { it.careerName }

    private fun attrName(a: Attr): String = when (a) {
        Attr.STRENGTH -> "力量"; Attr.INTEL -> "智力"; Attr.CHARM -> "魅力"; else -> "属性"
    }
}
