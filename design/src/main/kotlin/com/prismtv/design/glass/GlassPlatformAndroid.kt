package com.prismtv.design.glass

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.unit.Density

/** What this box can draw: live blur from Android 12, the lens shader from Android 13. */
object GlassPlatform {
    val liveBlur: Boolean = Build.VERSION.SDK_INT >= 31
    val lensShader: Boolean = Build.VERSION.SDK_INT >= 33

    /** The Liquid Glass lens for a surface of this size, or null where the box has no runtime shaders. */
    fun lensEffect(width: Float, height: Float, margin: Float, radius: Float, bevel: Float, strength: Float, dark: Boolean): RenderEffect? =
        if (lensShader) LensShader.effect(width, height, margin, radius, bevel, strength, dark) else null

    private val surface by lazy { SurfacePicture() }

    /**
     * Android 11 and older: a small picture of [page] as it is drawn now, [width] px wide, for the glass over it to
     * be blurred from. The launcher's way (its PR 37): the page's drawing handed to Android's drawing thread right
     * after a frame of the window, rendered into a surface kept from picture to picture and read back off the main
     * thread. Null when it could not be made. Call on the main thread.
     */
    suspend fun pagePicture(page: GraphicsLayer, width: Int, density: Density): ImageBitmap? {
        val w = page.size.width
        if (w <= 0) return null
        return surface.render(page, width / w.toFloat(), density)?.asImageBitmap()
    }
}

/**
 * Liquid Glass lens (Android 13+), from the launcher (ui/glass/LensShader.kt). A rounded-rect bevel refracts what's
 * just outside the shape into the rim (stronger toward the edge, like a thick convex slab), with slight chromatic
 * dispersion and a specular highlight from the top-left.
 */
private const val LENS_AGSL = """
uniform shader content;
uniform float2 size;
uniform float2 margin;
uniform float radius;
uniform float bevel;
uniform float strength;
uniform float dispersion;
uniform float darkMode;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r, r);
    return length(max(q, float2(0.0, 0.0))) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 p = coord - margin - halfSize;
    float r = min(radius, min(halfSize.x, halfSize.y));
    float d = sdRoundBox(p, halfSize, r);

    float e = 1.0;
    float gx = sdRoundBox(p + float2(e, 0.0), halfSize, r) - sdRoundBox(p - float2(e, 0.0), halfSize, r);
    float gy = sdRoundBox(p + float2(0.0, e), halfSize, r) - sdRoundBox(p - float2(0.0, e), halfSize, r);
    float2 grad = float2(gx, gy);
    float gl = length(grad);
    float2 n = gl > 0.0001 ? grad / gl : float2(0.0, 0.0);

    float t = clamp(1.0 + d / bevel, 0.0, 1.0);
    float curve = 1.0 - sqrt(max(1.0 - t * t, 0.0));

    float2 off = n * strength * curve;
    float2 mag = -p * 0.012;

    float4 cg = float4(content.eval(coord + off + mag));
    float4 cr = float4(content.eval(coord + off * (1.0 + dispersion) + mag));
    float4 cb = float4(content.eval(coord + off * (1.0 - dispersion) + mag));
    float3 col = float3(cr.r, cg.g, cb.b);
    float a = cg.a;

    float2 L = normalize(float2(-0.55, -0.85));
    float spec = pow(max(dot(n, L), 0.0), 2.0) * curve;
    float shade = pow(max(dot(n, -L), 0.0), 2.0) * curve;
    col = col + float3(spec * 0.42) * a;
    col = col * (1.0 - shade * mix(0.10, 0.22, darkMode));
    return half4(float4(min(col, float3(a)), a));
}
"""

@RequiresApi(33)
private object LensShader {
    private data class Key(val w: Float, val h: Float, val margin: Float, val radius: Float, val bevel: Float, val strength: Float, val dark: Boolean)

    /** Made once per size: each new RuntimeShader compiles the source again on the main thread. */
    private val made = object : LinkedHashMap<Key, RenderEffect>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, RenderEffect>?): Boolean = size > 64
    }

    fun effect(w: Float, h: Float, margin: Float, radius: Float, bevel: Float, strength: Float, dark: Boolean): RenderEffect =
        synchronized(made) {
            made.getOrPut(Key(w, h, margin, radius, bevel, strength, dark)) {
                val shader = RuntimeShader(LENS_AGSL)
                shader.setFloatUniform("size", w, h)
                shader.setFloatUniform("margin", margin, margin)
                shader.setFloatUniform("radius", radius)
                shader.setFloatUniform("bevel", bevel)
                shader.setFloatUniform("strength", strength)
                shader.setFloatUniform("dispersion", 0.14f)
                shader.setFloatUniform("darkMode", if (dark) 1f else 0f)
                android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
            }
        }
}
