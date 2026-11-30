package io.github.juwanhwang.autoqqpet.pet.service

import android.app.Activity
import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.Method

/**
 * 广告组件（激励视频）的**按形状发现**（2026-11-30 维护分支，对应 issue #35「广告组件不可用」）。
 *
 * 旧做法把 QQ 的混淆类名写死：`au2.i` / `cu2.b` / `cu2.a` / `kt2.a` / `bu2.a`。
 * QQ 每次改版重新混淆，这几个名字任意一个变了，整个激励视频能力就**静默失效**
 * （`RewardAdApi.meta` 构造失败 → 一律回「广告组件不可用（QQ 版本可能已变）」）。
 *
 * 现在：类名只当**快速路径**（当前版本 QQ 仍先命中，行为与旧版完全一致），
 * 命中不了再按方法形状在宿主 dex 里找一遍——
 *  - 单例类上有一个静态字段 `a`，且同时具备这些**静态**方法：
 *      0 参返回 long（发号）、1 参 long（取回包）、2 参首参 long（存回包）、
 *      5 参首参是 Activity 且第 3 参是 WeakReference（播放）、
 *      2 参末参是接口且首参的构造器是 (int,String,int,String)（加载）、
 *      2 参末参是接口且首参的构造器是 (long,boolean,int,String,int,?,?)（上报）；
 *  - 其余类（参数类、回调接口、protobuf 类）**全部从这几个方法的签名里反推**，不再写死。
 *
 * 形状判定是纯逻辑（只吃 [Class] / 名字列表），可在 JVM 上单测，不需要设备。
 */
object AdComponentShape {

    /**
     * 快速路径：已知类名。
     *
     * 【证据】`au2.i` 来自本仓库 2026-11-11 的抓包记录（QQ **9.3.80**，见 RewardAdApi 头注释）；
     * `bu2.a` 来自同一份记录。**只在这两个版本上被验证过**——9.3.75 与 9.3.90 我手上没有证据，
     * 不要写成「实测」。真机没命中的版本会走下面的形状扫描，那才是这条快速路径失效时的兜底。
     */
    val KNOWN_HELPERS = listOf("au2.i")

    /** 快速路径里那些非单例类（只用于给 `showCallback` 兜底）。 */
    private const val KNOWN_SHOW_CALLBACK = "bu2.a"

    /** 一个可用的广告组件句柄：所有成员都从宿主反射得到。 */
    class Spec(
        /** 单例所在类（其静态字段 `a` 就是 helper 实例）。 */
        val helper: Class<*>,
        val load: Method,
        val show: Method,
        val report: Method,
        val getRsp: Method,
        val nextSeq: Method,
        val store: Method,
        /** 加载/上报共用的回调接口。 */
        val callback: Class<*>,
        /** 播放完成回调接口。 */
        val showCallback: Class<*>,
        /** 加载参数类（构造器 (int,String,int,String)）。 */
        val loadParams: Class<*>,
        /** 上报参数类（构造器 (long,boolean,int,String,int,rsp,reportInfo)）。 */
        val reportParams: Class<*>,
        val rspClass: Class<*>,
        val reportInfoClass: Class<*>,
        val adInfoClass: Class<*>,
        /** 这个句柄是怎么找到的（`known:au2.i` / `scan:xx.y`），进日志与诊断。 */
        val source: String,
    ) {
        val loadCtor: Constructor<*> = loadParams.getConstructor(
            Int::class.javaPrimitiveType, String::class.java, Int::class.javaPrimitiveType, String::class.java,
        )

        val reportCtor: Constructor<*> = reportParams.getConstructor(
            Long::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, Int::class.javaPrimitiveType,
            String::class.java, Int::class.javaPrimitiveType, rspClass, reportInfoClass,
        )
    }

    /**
     * 从宿主 ClassLoader 拿一个可用句柄：先试已知类名，再按形状扫一遍。
     * @throws IllegalStateException 两种路径都没命中（消息里带上试了多少个候选，进诊断用）。
     */
    fun discover(loader: ClassLoader): Spec {
        val tried = StringBuilder()
        for (name in KNOWN_HELPERS) {
            val c = runCatching { loader.loadClass(name) }.getOrNull()
                ?: run { tried.append("$name=无此类;"); continue }
            val spec = runCatching { resolve(c, "known:$name", loader) }.getOrNull()
            if (spec != null) return spec
            tried.append("$name=形状不符;")
        }
        val names = runCatching { HostClassIndex.names(loader) }.getOrDefault(emptyList())
        val candidates = plausibleNames(names)
        for (name in candidates) {
            val c = runCatching { loader.loadClass(name) }.getOrNull() ?: continue
            val spec = runCatching { resolve(c, "scan:$name", loader) }.getOrNull() ?: continue
            return spec
        }
        throw IllegalStateException(
            "没找到广告组件（已知类名：${tried.toString().ifEmpty { "均无" }}；" +
                "扫描候选 ${candidates.size} 个 / dex 类 ${names.size} 个）",
        )
    }

    /**
     * 纯函数：从宿主全部类名里挑出**值得 loadClass 试一次**的候选。
     *
     * 混淆后的辅助类都在两段式短包名里（`au2.i`），所以只留「包 1~2 段、每段 ≤5 字符、类名 ≤3 字符」的，
     * 并把形如 `[a-z]{1,3}\d` 的包排前面——真正命中的通常第一屏就试到，不必加载几千个类。
     */
    fun plausibleNames(all: List<String>): List<String> {
        val shortPkg = Regex("^[a-z]{1,3}\\d+$")
        val out = ArrayList<String>()
        for (n in all) {
            val parts = n.split('.')
            if (parts.size < 2 || parts.size > 3) continue
            val simple = parts.last()
            if (simple.isEmpty() || simple.length > 3) continue
            val pkg = parts.subList(0, parts.size - 1)
            if (pkg.any { it.isEmpty() || it.length > 5 }) continue
            out.add(n)
        }
        return out.sortedBy { n ->
            val pkg = n.substringBeforeLast('.')
            if (shortPkg.matches(pkg)) 0 else 1
        }
    }

    /**
     * 按形状把一个类解释成 [Spec]；形状不对返回 null（**宁可不认，也不能认错一个同名方法**）。
     */
    fun resolve(helper: Class<*>, source: String, loader: ClassLoader): Spec? {
        // 单例：静态字段 a（旧版还可能叫 INSTANCE，一并兼容）
        val instance = instanceField(helper) ?: return null
        val methods = helper.methods.filter { java.lang.reflect.Modifier.isStatic(it.modifiers) }

        val nextSeq = methods.firstOrNull {
            it.parameterCount == 0 && it.returnType == Long::class.javaPrimitiveType
        } ?: return null
        val getRsp = methods.firstOrNull {
            it.parameterCount == 1 && it.parameterTypes[0] == Long::class.javaPrimitiveType && it.returnType != Void.TYPE
        } ?: return null
        val store = methods.firstOrNull {
            it.parameterCount == 2 && it.parameterTypes[0] == Long::class.javaPrimitiveType
        } ?: return null
        val show = methods.firstOrNull {
            it.parameterCount == 5 &&
                it.parameterTypes[0].isAssignableFrom(Activity::class.java) &&
                it.parameterTypes[2] == WeakReference::class.java
        } ?: return null

        // 加载：2 参，末参接口，首参构造器 (int,String,int,String)
        val intT = Int::class.javaPrimitiveType
        val load = methods.firstOrNull { m ->
            m.parameterCount == 2 && m.parameterTypes[1].isInterface &&
                hasCtor(m.parameterTypes[0], intT, String::class.java, intT, String::class.java)
        } ?: return null
        // 上报：2 参，末参接口，首参构造器 (long,boolean,int,String,int,?,?)
        val report = methods.firstOrNull { m ->
            if (m.parameterCount != 2 || !m.parameterTypes[1].isInterface || m == load) return@firstOrNull false
            val c = m.parameterTypes[0].constructors.firstOrNull { it.parameterCount == 7 } ?: return@firstOrNull false
            val t = c.parameterTypes
            t[0] == Long::class.javaPrimitiveType && t[1] == Boolean::class.javaPrimitiveType &&
                t[2] == Int::class.javaPrimitiveType && t[3] == String::class.java && t[4] == Int::class.javaPrimitiveType
        } ?: return null

        val loadParams = load.parameterTypes[0]
        val reportParams = report.parameterTypes[0]
        val callback = load.parameterTypes[1]
        val rspClass = reportParams.constructors.first { it.parameterCount == 7 }.parameterTypes[5]
        val reportInfo = reportParams.constructors.first { it.parameterCount == 7 }.parameterTypes[6]
        val adInfoClass = show.parameterTypes[1]
        // 播放完成回调接口：`show` 的签名里被 `WeakReference` 擦掉了，但**泛型签名还在**——
        // 先读 genericParameterTypes 的实际类型参数（最准），再退到同包扫描与已知名字。
        val showCallback = showCallbackFromGeneric(show)
            ?: showCallback(loader, callback)
            ?: return null

        return Spec(
            helper = helper, load = load, show = show, report = report,
            getRsp = getRsp, nextSeq = nextSeq, store = store,
            callback = callback, showCallback = showCallback,
            loadParams = loadParams, reportParams = reportParams,
            rspClass = rspClass, reportInfoClass = reportInfo, adInfoClass = adInfoClass,
            source = source,
        )
    }

    /** 单例实例字段（`a` 为主，兼容个别版本的 `INSTANCE`）；取不到或为 null 返回 null。 */
    private fun instanceField(c: Class<*>): Any? =
        listOf("a", "INSTANCE").firstNotNullOfOrNull { n ->
            runCatching { c.getField(n).get(null) }
                .getOrNull()?.takeIf { java.lang.reflect.Modifier.isStatic(c.getField(n).modifiers) }
        }

    private fun hasCtor(c: Class<*>, vararg types: Class<*>?): Boolean =
        c.constructors.any { ctor ->
            ctor.parameterCount == types.size && ctor.parameterTypes.indices.all { i ->
                types[i] != null && ctor.parameterTypes[i] == types[i]
            }
        }

    /** 从 `WeakReference<X>` 的泛型签名里取 X（`X` 必须是那个 (boolean,int,int) 接口）。 */
    private fun showCallbackFromGeneric(show: Method): Class<*>? = runCatching {
        val g = show.genericParameterTypes.getOrNull(2) as? java.lang.reflect.ParameterizedType ?: return null
        val arg = g.actualTypeArguments.firstOrNull() as? Class<*> ?: return null
        arg.takeIf { it.isInterface && looksLikeShowCallback(it) }
    }.getOrNull()

    /**
     * 播放完成回调接口：形状是「只有一个方法、参数 (boolean,int,int)」。
     *
     * 它的类型在 `show` 的签名里被 `WeakReference` 擦掉了，所以只能找：
     * 先在与加载回调同一个包里找（混淆器通常把同一模块的类放同一包），找不到再退到已知名字。
     */
    private fun showCallback(loader: ClassLoader, near: Class<*>): Class<*>? {
        val pkg = near.`package`?.name
        if (pkg != null) {
            val names = runCatching { HostClassIndex.names(loader) }.getOrDefault(emptyList())
            for (n in names) {
                if (!n.startsWith("$pkg.")) continue
                val c = runCatching { loader.loadClass(n) }.getOrNull() ?: continue
                if (c.isInterface && looksLikeShowCallback(c)) return c
            }
        }
        return runCatching { loader.loadClass(KNOWN_SHOW_CALLBACK) }
            .getOrNull()?.takeIf { it.isInterface && looksLikeShowCallback(it) }
    }

    /** 纯逻辑：接口里恰好一个方法，参数为 (boolean,int,int)。 */
    fun looksLikeShowCallback(c: Class<*>): Boolean {
        val own = c.declaredMethods
        if (own.size != 1) return false
        val t = own[0].parameterTypes
        return t.size == 3 && t[0] == Boolean::class.javaPrimitiveType &&
            t[1] == Int::class.javaPrimitiveType && t[2] == Int::class.javaPrimitiveType
    }
}
