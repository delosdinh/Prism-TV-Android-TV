package com.prismtv.probe

import android.app.ActivityManager
import android.content.Context
import android.os.Build

/** What this box is and can draw, read once at start. Logged in debug builds; never holds anything private. */
data class BoxInfo(
    val sdk: Int,
    val model: String,
    val abis: List<String>,
    /** The app's memory class in MB (how much a picture cache may use). */
    val memoryClassMb: Int,
    val totalRamMb: Long,
    val lowRam: Boolean,
    /** Live blur behind glass (RenderEffect, Android 12+). Before that: a blurred still made beforehand. */
    val liveBlur: Boolean,
    /** The Liquid Glass lens shader (AGSL, Android 13+). */
    val lensShader: Boolean,
) {
    /** A 32-bit box (the Xiaomi class): keep pictures and caches small. */
    val is32Bit: Boolean get() = abis.none { it.contains("64") }
}

object BoxProbe {
    fun read(ctx: Context): BoxInfo {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        return BoxInfo(
            sdk = Build.VERSION.SDK_INT,
            model = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            abis = Build.SUPPORTED_ABIS.toList(),
            memoryClassMb = am.memoryClass,
            totalRamMb = mem.totalMem / (1024L * 1024L),
            lowRam = am.isLowRamDevice,
            liveBlur = Build.VERSION.SDK_INT >= 31,
            lensShader = Build.VERSION.SDK_INT >= 33,
        )
    }
}
