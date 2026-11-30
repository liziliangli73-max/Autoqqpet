package io.github.juwanhwang.autoqqpet

import io.github.juwanhwang.autoqqpet.pet.service.AdComponentShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.ref.WeakReference

/**
 * 广告组件的**按形状发现**（issue #35）。
 *
 * 旧代码把 QQ 的混淆类名写死，QQ 一改版就整体失效。这里用一组假宿主类复现那个形状，
 * 验证：形状对得上的能认出来、形状差一点的（多一个参数 / 参数顺序变 / 构造器不对）**必须认不出**，
 * 以及「候选名字筛选」不会把真正的混淆类漏掉。
 */
class AdComponentShapeTest {

    // —— 假宿主：模拟 QQ 的混淆形状（类名故意换掉，证明不靠名字） ——

    interface FakeCallback {
        fun onOk(rsp: Any?)
        fun onErr(code: Int, msg: String)
    }

    class FakeLoadParams(val type: Int, val item: String, val flag: Int, val tag: String)

    class FakeRsp
    class FakeReportInfo
    class FakeAdInfo

    class FakeReportParams(
        val seq: Long, val finished: Boolean, val type: Int, val item: String, val flag: Int,
        val rsp: FakeRsp?, val info: FakeReportInfo?,
    )

    interface FakeShowCallback {
        fun onEnd(isEnd: Boolean, elapsed: Int, total: Int)
    }

    class FakeHelper private constructor() {
        companion object {
            @JvmField val a: FakeHelper = FakeHelper()
            @JvmStatic fun b(): Long = 1L
            @JvmStatic fun d(seq: Long): FakeRsp? = null
            @JvmStatic fun j(seq: Long, rsp: FakeRsp?) {}
            @JvmStatic fun h(p: FakeLoadParams, cb: FakeCallback) {}
            @JvmStatic fun g(p: FakeReportParams, cb: FakeCallback) {}
            @JvmStatic fun i(act: android.app.Activity?, ad: FakeAdInfo?, cb: WeakReference<FakeShowCallback>, src: String, text: String) {}
        }
    }

    /** 只差一点：加载参数构造器多一个参数（QQ 加字段时的典型变化）——必须认不出。 */
    class WrongLoadParams(val type: Int, val item: String, val flag: Int, val tag: String, val extra: Int)

    class WrongHelper private constructor() {
        companion object {
            @JvmField val a: WrongHelper = WrongHelper()
            @JvmStatic fun b(): Long = 1L
            @JvmStatic fun d(seq: Long): FakeRsp? = null
            @JvmStatic fun j(seq: Long, rsp: FakeRsp?) {}
            @JvmStatic fun h(p: WrongLoadParams, cb: FakeCallback) {}
            @JvmStatic fun g(p: FakeReportParams, cb: FakeCallback) {}
            @JvmStatic fun i(act: android.app.Activity?, ad: FakeAdInfo?, cb: WeakReference<FakeShowCallback>, src: String, text: String) {}
        }
    }

    /** 没有单例字段的类：即使方法形状对，也不能认。 */
    class NoInstanceHelper {
        companion object {
            @JvmStatic fun b(): Long = 1L
            @JvmStatic fun d(seq: Long): FakeRsp? = null
            @JvmStatic fun j(seq: Long, rsp: FakeRsp?) {}
            @JvmStatic fun h(p: FakeLoadParams, cb: FakeCallback) {}
            @JvmStatic fun g(p: FakeReportParams, cb: FakeCallback) {}
            @JvmStatic fun i(act: android.app.Activity?, ad: FakeAdInfo?, cb: WeakReference<FakeShowCallback>, src: String, text: String) {}
        }
    }

    @Test fun resolvesByShapeNotByName() {
        val spec = AdComponentShape.resolve(FakeHelper::class.java, "scan:test", javaClass.classLoader)
        assertTrue("形状正确的宿主类必须能认出", spec != null)
        spec!!
        assertEquals(FakeHelper::class.java, spec.helper)
        assertEquals(FakeLoadParams::class.java, spec.loadParams)
        assertEquals(FakeReportParams::class.java, spec.reportParams)
        assertEquals(FakeCallback::class.java, spec.callback)
        assertEquals(FakeShowCallback::class.java, spec.showCallback)
        assertEquals(FakeRsp::class.java, spec.rspClass)
        assertEquals(FakeReportInfo::class.java, spec.reportInfoClass)
        assertEquals(FakeAdInfo::class.java, spec.adInfoClass)
        // 两个构造器都要能按抓到的形状建出来（QQ 侧真正调用时用的就是它们）
        assertEquals(4, spec.loadCtor.parameterCount)
        assertEquals(7, spec.reportCtor.parameterCount)
    }

    @Test fun rejectsWrongLoadConstructor() {
        assertNull(
            "加载参数构造器多一个参数 = QQ 加了字段，必须认不出（宁可不认，也不能错认）",
            AdComponentShape.resolve(WrongHelper::class.java, "scan:test", javaClass.classLoader),
        )
    }

    @Test fun rejectsMissingSingleton() {
        assertNull(
            "没有静态单例字段的类不能认",
            AdComponentShape.resolve(NoInstanceHelper::class.java, "scan:test", javaClass.classLoader),
        )
    }

    @Test fun rejectsPlainClass() {
        assertNull(AdComponentShape.resolve(String::class.java, "scan:test", javaClass.classLoader))
    }

    @Test fun showCallbackShape() {
        assertTrue(AdComponentShape.looksLikeShowCallback(FakeShowCallback::class.java))
        assertFalse("参数不是 (boolean,int,int) 的接口不算", AdComponentShape.looksLikeShowCallback(FakeCallback::class.java))
        assertFalse("类不算（必须是接口）", AdComponentShape.looksLikeShowCallback(FakeHelper::class.java))
    }

    @Test fun plausibleNamesKeepsShortObfuscatedPackages() {
        val all = listOf(
            "au2.i", "au2.a", "cu2.b", "kt2.a", "bu2.a", "xx.y",
            "com.tencent.mobileqq.activity.SplashActivity",
            "io.github.juwanhwang.autoqqpet.pet.service.RewardAdApi",
            "au2.tooLongName",
            "a.b.c.d.E",
        )
        val got = AdComponentShape.plausibleNames(all)
        assertTrue("两段短包名要留下：$got", got.contains("au2.i"))
        assertTrue(got.contains("cu2.b"))
        assertTrue(got.contains("xx.y"))
        assertFalse("长包名的应用类不该进候选", got.contains("com.tencent.mobileqq.activity.SplashActivity"))
        assertFalse("类名过长的不该进候选", got.contains("au2.tooLongName"))
        assertFalse(got.contains("a.b.c.d.E"))
        // 形如 [a-z]{1,3}\d 的混淆包排在最前，真命中的第一屏就试到
        assertEquals("au2.i", got.first())
    }
}
