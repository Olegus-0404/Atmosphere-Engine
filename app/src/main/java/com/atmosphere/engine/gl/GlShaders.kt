package com.atmosphere.engine.gl

/**
 * Шейдеры GLSL ES 1.00. Фон (фото или видео) рисуется на весь экран.
 * Поверх него дождь: карта высот капель (рисуется симуляцией на CPU)
 * даёт нормали, по ним фон преломляется внутри капель, края темнеют,
 * добавляются блики и тонкие струи дождя в воздухе.
 */
object GlShaders {

    const val VERTEX = """
attribute vec2 aPos;
uniform vec2 uCropScale;
uniform vec2 uCropCenter;
varying vec2 vUv;

void main() {
    gl_Position = vec4(aPos, 0.0, 1.0);
    vec2 base = aPos * 0.5 + 0.5;
    vUv = uCropCenter + (base - 0.5) * uCropScale;
}
"""

    private const val PRECISION = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
"""

    private const val UNIFORMS = """
uniform sampler2D uHeight;
uniform mat4 uTexMatrix;
uniform vec2 uRes;
uniform vec2 uTexel;
uniform vec2 uHeightScale;
uniform vec2 uScaleF;
uniform float uTime;
uniform float uRain;
uniform float uIntensity;
uniform float uDropSize;
uniform float uTransparency;
uniform float uStrength;
uniform float uLayers;
uniform float uBlur;
uniform float uHaze;
uniform float uShadowStrength;
uniform float uDetailMode;
varying vec2 vUv;

vec3 sampleBg(vec2 uv) {
    vec2 t = (uTexMatrix * vec4(uv, 0.0, 1.0)).xy;
    return texture2D(uTex, t).rgb;
}
"""

    private const val RAIN_FUNCTIONS = """
float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

float heightAt(vec2 hv) {
    return texture2D(uHeight, hv).a;
}

// Тонкие падающие струи дождя в воздухе.
float airRain(vec2 st, float t, float cols, float amount, float seed) {
    vec2 p = st;
    p.x += p.y * 0.12;
    float cx = p.x * cols + seed * 53.0;
    float cid = floor(cx);
    float lx = fract(cx) - 0.5;
    float rnd = hash(vec2(cid, 4.4 + seed));
    float on = step(hash(vec2(cid, 8.8 + seed)), amount);
    float y = p.y * 1.6 + t * (1.1 + 0.9 * rnd) + rnd * 20.0;
    float s = fract(y);
    float streak = smoothstep(0.0, 0.02, s) * (1.0 - smoothstep(0.0, 0.18, s));
    float width = 1.0 - smoothstep(0.03, 0.12, abs(lx));
    return streak * width * on;
}
"""

    private const val MAIN_RAIN = """
void main() {
    vec2 fc = gl_FragCoord.xy;
    vec2 uvd = vUv;
    float body = 0.0;
    float shadow = 0.0;
    float edge = 0.0;
    float spec = 0.0;
    float glow = 0.0;
    float air = 0.0;

    if (uRain > 0.5) {
        vec2 hv = vec2(fc.x, uRes.y - fc.y) * uHeightScale;
        float h = heightAt(hv);
        float hx = heightAt(hv + vec2(uTexel.x, 0.0)) - heightAt(hv - vec2(uTexel.x, 0.0));
        float hy = heightAt(hv + vec2(0.0, uTexel.y)) - heightAt(hv - vec2(0.0, uTexel.y));
        vec2 grad = vec2(hx, -hy);

        // Преломление: капля работает как линза и тянет картинку к центру.
        vec2 refr = clamp(grad * 0.075 * uStrength, vec2(-0.075), vec2(0.075));
        uvd = vUv + refr * uScaleF;

        body = smoothstep(0.02, 0.35, h);
        // Мягкая тень немного смещена вниз от капли.
        shadow = max(
            heightAt(hv + vec2(-uTexel.x * 1.5, uTexel.y * 2.5)),
            heightAt(hv + vec2(uTexel.x * 1.5, uTexel.y * 2.5))
        );
        shadow = clamp(shadow * mix(0.28, 0.82, uDetailMode),
            0.0, mix(0.2, 0.58, uDetailMode)) * (1.0 - body);
        float slope = clamp(length(grad) * 1.6, 0.0, 1.0);
        edge = slope * body;

        vec2 light = normalize(vec2(-0.5, 0.8));
        vec2 n = normalize(-grad + vec2(0.0001, 0.0001));
        spec = pow(max(dot(n, light), 0.0), mix(18.0, 34.0, uDetailMode)) * edge;
        vec2 g = normalize(grad + vec2(0.0001, 0.0001));
        glow = pow(max(dot(g, light), 0.0), 8.0) * body * (1.0 - edge);

        vec2 st = fc / uRes.y;
        float airAmount = uIntensity * 0.7;
        air = airRain(st, uTime, 70.0 / uDropSize, airAmount, 1.0);
        if (uLayers > 1.5) {
            air += airRain(st, uTime * 0.7, 45.0 / uDropSize, airAmount, 2.0) * 0.6;
        }
    }

    vec3 col = sampleBg(uvd);

    if (uRain > 0.5) {
        float dry = 1.0 - body;
        if (uBlur > 0.5) {
            float fog = dry * uIntensity * 0.006 * (1.0 - uTransparency * 0.65);
            vec3 acc = col;
            acc += sampleBg(uvd + vec2(fog, 0.0));
            acc += sampleBg(uvd - vec2(fog, 0.0));
            acc += sampleBg(uvd + vec2(0.0, fog));
            acc += sampleBg(uvd - vec2(0.0, fog));
            col = acc / 5.0;
        }
        float glassTint = 1.0 - uTransparency;
        col *= 1.0 - 0.14 * uIntensity * glassTint * dry;
        col = mix(col, col * vec3(0.9, 0.95, 1.05), glassTint * 0.5);
        col *= 1.0 - 0.12 * edge * glassTint;
        col *= 1.0 - min(
            0.85, shadow * mix(0.65, 1.35, uDetailMode) * uShadowStrength
        );
        // Мутность капли: внутри капли картинка размывается и светлеет.
        // При uHaze = 0 капля остаётся полностью прозрачной.
        if (uHaze > 0.001 && body > 0.001) {
            float bl = 0.003 + 0.016 * uHaze;
            vec3 hz = col;
            hz += sampleBg(uvd + vec2(bl, bl));
            hz += sampleBg(uvd + vec2(-bl, bl));
            hz += sampleBg(uvd + vec2(bl, -bl));
            hz += sampleBg(uvd + vec2(-bl, -bl));
            hz /= 5.0;
            hz = mix(hz, hz * 0.8 + vec3(0.12), uHaze * 0.6);
            col = mix(col, hz, body * uHaze * (1.0 - uTransparency * 0.65));
        }
        float highlight = mix(0.55, 1.0, uTransparency);
        col += vec3(glow) * 0.18 * highlight;
        col += vec3(spec) * mix(0.9, 1.25, uDetailMode) * highlight;
        col += vec3(0.75, 0.82, 0.95) * air * 0.3 * uIntensity * highlight;
    }

    gl_FragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""

    private const val MAIN_PLAIN = """
void main() {
    gl_FragColor = vec4(sampleBg(vUv), 1.0);
}
"""

    /**
     * Собирает исходник фрагментного шейдера.
     * external = true: фон берётся из видео (samplerExternalOES).
     * withRain = false: упрощённый шейдер без дождя, запасной вариант.
     */
    fun fragment(external: Boolean, withRain: Boolean): String {
        val header = if (external) {
            "#extension GL_OES_EGL_image_external : require\n" +
                PRECISION +
                "uniform samplerExternalOES uTex;\n"
        } else {
            PRECISION + "uniform sampler2D uTex;\n"
        }

        return header +
            UNIFORMS +
            (if (withRain) RAIN_FUNCTIONS + MAIN_RAIN else MAIN_PLAIN)
    }
}
