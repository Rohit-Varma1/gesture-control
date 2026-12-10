package com.rohitvarma.gesturecontrol

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope

/**
 * The goo behind Droplets' cards (2026-10-11): every drop and the pool they leave are one body,
 * so drops near each other and near the pool join by a neck and pinch apart as they separate.
 * Each drop adds r²/d² to a field and the goo is wherever the field passes 1 (the Lava tube's
 * way). Below Android 13 there are no programs: the drops are drawn as plain discs.
 */
internal object RecentsGoo {
    const val MAX_DROPS = 24

    /** x, y, radius and weight for each drop, [MAX_DROPS] times; an unused one has radius 0. */
    val drops = FloatArray(MAX_DROPS * 4)

    private val GooColor = Color(0xFF2C3D45)

    fun DrawScope.drawGoo(alpha: Float = 0.94f) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val brush = Api33.brush(drops, alpha) ?: return drawDiscs(alpha)
            drawRect(brush)
        } else {
            drawDiscs(alpha)
        }
    }

    private fun DrawScope.drawDiscs(alpha: Float) {
        for (i in 0 until MAX_DROPS) {
            val radius = drops[i * 4 + 2]
            val weight = drops[i * 4 + 3]
            if (radius <= 0f || weight <= 0.02f) continue
            drawCircle(GooColor.copy(alpha = alpha * weight.coerceIn(0f, 1f)), radius, Offset(drops[i * 4], drops[i * 4 + 1]))
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private object Api33 {
        private var failed = false
        private var program: RuntimeShader? = null

        fun brush(drops: FloatArray, alpha: Float): ShaderBrush? {
            if (failed) return null
            val shader = program ?: runCatching { RuntimeShader(GOO_AGSL) }.getOrElse {
                failed = true
                return null
            }.also { program = it }
            shader.setFloatUniform("uDrop", drops)
            shader.setFloatUniform("uColor", GooColor.red, GooColor.green, GooColor.blue, alpha)
            return ShaderBrush(shader)
        }
    }

    private const val GOO_AGSL = """
uniform float4 uDrop[24];    // centre, radius, how much of it is left
uniform float4 uColor;
half4 main(float2 xy) {
    float field = 0.0;
    for (int i = 0; i < 24; i++) {
        float4 d = uDrop[i];
        if (d.z <= 0.0) continue;
        float2 v = xy - d.xy;
        field += d.w * d.z * d.z / max(dot(v, v), 1.0);
    }
    float inside = smoothstep(0.93, 1.07, field);
    // thicker, and a shade lighter, toward the middle of a drop
    float3 c = uColor.rgb * (0.80 + 0.34 * smoothstep(1.0, 2.8, field));
    return half4(float4(c, 1.0) * inside * uColor.a);
}
"""
}
