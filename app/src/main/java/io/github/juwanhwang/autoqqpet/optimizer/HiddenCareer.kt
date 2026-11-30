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
