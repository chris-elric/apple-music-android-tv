package com.megarohas.amtv.ui

import android.graphics.RecordingCanvas
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.os.Build
import com.megarohas.amtv.data.Prefs

/**
 * The glass's rim bending what lies behind it (Settings → Glass refraction; Android 13+, off unless turned on): the
 * blurred picture a surface shows is drawn through a small AGSL program that takes the pixels near the edge from
 * further inside, the way a thick rounded pane does; the middle is left as it is.
 */
object Refraction {
    val supported: Boolean get() = Build.VERSION.SDK_INT >= 33
    /** Why this TV's graphics refused the program ("" = nothing went wrong). */
    @Volatile var error = ""
    val on: Boolean get() = supported && error.isEmpty() && Prefs.bool("refract")
    /** For the statistics panel. */
    val state: String get() = when {
        !supported -> "no disponible (Android ${Build.VERSION.RELEASE})"
        error.isNotEmpty() -> "falló: $error"
        Prefs.bool("refract") -> "encendida"
        else -> "apagada"
    }
}

/** One surface's lens (made only on Android 13+ with the refraction on). */
@android.annotation.TargetApi(33)
internal class Lens {
    private val node = RenderNode("glassLens")
    private val shader = RuntimeShader(SRC)
    private var key = ""

    /** The surface was off screen and the system let go of its drawing: it has to be drawn again. */
    val lost: Boolean get() = key.isNotEmpty() && !node.hasDisplayList()

    fun draw(c: RecordingCanvas, w: Int, h: Int, r: Float, band: Float, push: Float, picture: (RecordingCanvas) -> Unit) {
        val k = "$w:$h:$r:$band:$push"
        if (k != key) {
            key = k
            shader.setFloatUniform("size", w.toFloat(), h.toFloat())
            shader.setFloatUniform("r", r)
            shader.setFloatUniform("band", band)
            shader.setFloatUniform("push", push)
            node.setPosition(0, 0, w, h)
            node.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "content"))
        }
        val rc = node.beginRecording(w, h)
        try { picture(rc) } finally { node.endRecording() }
        c.drawRenderNode(node)
    }

    private companion object {
        const val SRC = """
uniform shader content;
uniform float2 size;
uniform float r;
uniform float band;
uniform float push;
half4 main(float2 p) {
    float2 c = p - size * 0.5;
    float2 q = abs(c) - (size * 0.5 - float2(r));
    float2 o = max(q, float2(0.0));
    float len = length(o);
    float sd = len + min(max(q.x, q.y), 0.0) - r;
    float t = clamp(1.0 + sd / band, 0.0, 1.0);
    if (t <= 0.0) return content.eval(p);
    float2 n = (q.x > 0.0 && q.y > 0.0) ? o / max(len, 0.001) : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
    float d = push * (1.0 - sqrt(max(0.0, 1.0 - t * t)));
    half4 col = content.eval(p - n * sign(c) * d);
    return half4(min(col.rgb * half(1.0 + 0.16 * t * t * t), half3(1.0)), col.a);
}
"""
    }
}
