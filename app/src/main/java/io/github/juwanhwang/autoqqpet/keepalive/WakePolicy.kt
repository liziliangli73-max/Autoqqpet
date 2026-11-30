package io.github.juwanhwang.autoqqpet.keepalive

/**
 * 保活服务的**唤醒预算**（2026-11-30 维护分支，对应 issue #34「一天耗电 350%」）。
 *
 * 旧行为：服务一启动就 `PARTIAL_WAKE_LOCK.acquire(10min)`，并且每 15 秒一次的 ticker 里
 * `updateNotification()` 发现锁没持有时再续一次 —— 等于**托管开着期间 CPU 永不深睡**，
 * 再加上每 15 秒重建一次常驻通知，息屏时的唤醒次数远超实际需要。
 *
 * 现在的口径：
 *  - **唤醒锁只在真干活时拿**（看门狗要唤 QQ / 补一轮 tick / 排兜底闹钟），干完立刻放，最长 [ACTION_LOCK_MS]；
 *  - ticker 间隔**按健康度自适应**：循环健康时 [HEALTHY_TICK_MS]，不健康才回到 [UNHEALTHY_TICK_MS]；
 *  - 常驻通知只在**文本或健康度变了**才重发。
 *
 * 为什么这样不会把循环拖死：准点唤醒从来不靠这个服务，靠的是 QQ 进程自己排的 AlarmManager
 * 闹钟（[io.github.juwanhwang.autoqqpet.hook.AlarmScheduler]，Doze 下也放行）；本服务只在
 * 「心跳断了 / 排程过期 / 请求连续超时」时补一手，那本来就是要临时把 CPU 叫醒的时刻。
 *
 * 纯逻辑、无 Android 依赖，可单测。
 */
object WakePolicy {

    /** 循环健康时的 ticker 间隔：只是看一眼状态、必要时刷新通知，不需要 15 秒一次。 */
    const val HEALTHY_TICK_MS = 60_000L

    /** 不健康时的 ticker 间隔：要尽快发现「唤回来了没有」。 */
    const val UNHEALTHY_TICK_MS = 15_000L

    /** 一次动作最多持锁多久（唤进程 + 补广播 + 排闹钟，正常 1 秒内就完）。 */
    const val ACTION_LOCK_MS = 60_000L

    /** ticker 下一次该等多久。 */
    fun nextTickDelayMs(healthy: Boolean): Long = if (healthy) HEALTHY_TICK_MS else UNHEALTHY_TICK_MS

    /**
     * 这次刷新要不要真的重新发常驻通知。
     * 只有文本或健康度变了才发：`NotificationManager.notify` 每次都会走系统通知服务，
     * 高频重发在部分 ROM 上还会被反复置顶。
     */
    fun shouldRepost(lastText: String?, lastHealthy: Boolean?, text: String, healthy: Boolean): Boolean =
        lastText != text || lastHealthy != healthy
}
