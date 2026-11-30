package io.github.juwanhwang.autoqqpet.pet.service

import io.github.juwanhwang.autoqqpet.log.PLog

/**
 * 宿主 dex 里的**类名索引**（2026-11-30）。给「按形状发现」用：QQ 每次改版重新混淆，
 * 名字会变，只有形状稳定，所以要先能列出候选名字再去 `loadClass` 试。
 *
 * 走的是 dalvik 自己的结构（API 26+ 都在，本模块 minSdk 26）：
 *   `BaseDexClassLoader.pathList` → `DexPathList.dexElements[]` → `Element.dexFile` → `DexFile.entries()`
 *
 * 全程反射 + 全程兜底：任何一步拿不到就返回空表（调用方退回「只用已知类名」的老行为，不会崩）。
 * 结果按 loader 缓存一次——扫一遍 dex 比一次 loadClass 贵得多，而 loader 在一次进程里基本不变。
 */
object HostClassIndex {
    private const val TAG = "HostClassIndex"

    @Volatile private var cachedLoader: ClassLoader? = null
    @Volatile private var cachedNames: List<String> = emptyList()

    /** 全部类名（不保证有序）。拿不到返回空表。 */
    fun names(loader: ClassLoader): List<String> {
        if (cachedLoader === loader) return cachedNames
        val got = runCatching { scan(loader) }
            .onFailure { PLog.w(TAG, "列类名失败（退回只用已知类名）：${it.javaClass.simpleName}: ${it.message?.take(80)}") }
            .getOrDefault(emptyList())
        cachedLoader = loader
        cachedNames = got
        if (got.isNotEmpty()) PLog.i(TAG, "🧾 宿主 dex 类名索引：${got.size} 个")
        return got
    }

    private fun scan(loader: ClassLoader): List<String> {
        val pathList = field(loader.javaClass, "pathList").get(loader) ?: return emptyList()
        val elements = field(pathList.javaClass, "dexElements").get(pathList) as? Array<*> ?: return emptyList()
        val out = LinkedHashSet<String>()
        for (el in elements) {
            if (el == null) continue
            val dex = runCatching { field(el.javaClass, "dexFile").get(el) }.getOrNull() ?: continue
            val entries = runCatching { dex.javaClass.getMethod("entries").invoke(dex) as? java.util.Enumeration<*> }
                .getOrNull() ?: continue
            while (entries.hasMoreElements()) {
                val n = entries.nextElement() as? String ?: continue
                if (n.isNotEmpty()) out.add(n)
            }
        }
        return out.toList()
    }

    /** 沿父类链找字段（混淆/继承都可能让字段不在声明的那个类上）。 */
    private fun field(from: Class<*>, name: String): java.lang.reflect.Field {
        var c: Class<*>? = from
        while (c != null) {
            runCatching { return c.getDeclaredField(name).apply { isAccessible = true } }
            c = c.superclass
        }
        throw NoSuchFieldException(name)
    }
}
