package com.lbc.liblcat.planetsc.app.util

import android.os.Build

/**
 * 低性能/模拟器环境识别。
 *
 * Android 虚拟机（goldfish / ranchu）通常是软件 GL 与软件 H.264 编码器：
 * 大面积高斯模糊、每帧全屏星空重绘和 720p60 软件编码会把 CPU 吃满，
 * 导致整个 App 界面看起来卡顿。识别到这类环境时关闭装饰性动画与模糊，
 * 保留功能与可读性；真机不受影响。
 */
object PerformanceMode {
    val isLowPerformance: Boolean by lazy {
        val fp = Build.FINGERPRINT.orEmpty().lowercase()
        val hw = Build.HARDWARE.orEmpty().lowercase()
        val product = Build.PRODUCT.orEmpty().lowercase()
        val model = Build.MODEL.orEmpty().lowercase()
        val qemu = System.getProperty("ro.kernel.qemu") == "1"
        qemu ||
            fp.startsWith("generic") ||
            fp.contains("emulator") ||
            hw.contains("goldfish") ||
            hw.contains("ranchu") ||
            product.contains("sdk") ||
            product.contains("emulator") ||
            model.contains("sdk") ||
            model.contains("emulator")
    }
}
