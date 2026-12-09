// Stand-ins for the Android-only files (*Android.kt) of :design, with the same names and signatures.
package com.prismtv.design.theme

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import java.io.File

/** Inter from :design's own font files when the check runs from the repository (renders); else the default. */
val Inter: FontFamily = run {
    val dir = File(System.getProperty("prism.fonts", "../../design/src/main/res/font"))
    val files = listOf("inter_regular" to FontWeight.Normal, "inter_medium" to FontWeight.Medium, "inter_semibold" to FontWeight.SemiBold, "inter_bold" to FontWeight.Bold)
        .map { (name, w) -> File(dir, "$name.ttf") to w }
    if (files.all { it.first.isFile }) FontFamily(files.map { (f, w) -> Font(f, w) }) else FontFamily.Default
}
