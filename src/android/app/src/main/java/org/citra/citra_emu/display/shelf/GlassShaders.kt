// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

package org.citra.citra_emu.display.shelf

/** The light of the glass city: what glass and chrome mirror. +x right, +y up, +z to the viewer. */
private const val GLASS_LIGHT = """
uniform vec2 uTilt;       // how far the phone has been turned lately, in radians
vec3 turned(vec3 d) {
    float a = uTilt.x * 1.5, b = uTilt.y * 1.5;
    d = vec3(d.x * cos(a) + d.z * sin(a), d.y, d.z * cos(a) - d.x * sin(a));
    return vec3(d.x, d.y * cos(b) - d.z * sin(b), d.z * cos(b) + d.y * sin(b));
}
float box(vec2 p, vec2 c, vec2 h, float s) {
    vec2 q = abs(p - c) - h;
    return 1.0 - smoothstep(-s, s, max(q.x, q.y));
}
/** A window with a cross bar at the upper left and a tall strip at the right, both behind you */
float lamps(vec3 d) {
    if (d.z < 0.05) return 0.0;
    vec2 p = d.xy / d.z;
    float w = box(p, vec2(-0.86, 0.92), vec2(0.36, 0.36), 0.02);
    w *= 1.0 - box(p, vec2(-0.86, 0.92), vec2(0.022, 0.5), 0.01);
    w *= 1.0 - box(p, vec2(-0.86, 0.92), vec2(0.5, 0.022), 0.01);
    return w + 0.7 * box(p, vec2(1.35, 0.35), vec2(0.10, 0.95), 0.03);
}
vec3 sky(vec3 d) {
    float y = d.y;
    vec3 up = mix(vec3(0.84, 0.96, 0.97), vec3(0.22, 0.68, 0.89), smoothstep(0.02, 0.38, y));
    up = mix(up, vec3(0.05, 0.38, 0.68), smoothstep(0.38, 1.0, y));
    vec3 down = mix(vec3(1.0, 0.95, 0.89), vec3(0.72, 0.94, 0.97), smoothstep(0.0, 0.5, -y));
    vec3 c = mix(down, up, smoothstep(-0.015, 0.015, y));
    return c * (1.0 - 0.55 * exp(-pow((y - 0.01) / 0.05, 2.0)));   // the dark line of the horizon
}
"""

internal const val GLASS_QUAD_VS = """#version 300 es
layout(location = 0) in vec2 aPos;
uniform vec2 uView;
out vec2 vPx;             // pixels from the top left
void main() {
    vPx = vec2(aPos.x * 0.5 + 0.5, 0.5 - aPos.y * 0.5) * uView;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

/** The bubble, worked out per pixel: first what is seen through it, later what lies on it. */
internal const val GLASS_BALL_FS = """#version 300 es
precision highp float;
in vec2 vPx;
uniform int uPass;        // 0 behind the card, 1 in front of it
uniform vec3 uCentre;
uniform float uRadius;
uniform float uFocal;
uniform vec2 uPrincipal;
uniform sampler2D uCity;
uniform vec4 uCityRect;   // where the picture of the city lies: left, top, width, height
uniform float uAlpha;
$GLASS_LIGHT
out vec4 outColor;
void main() {
    vec3 dir = normalize(vec3((vPx.x - uPrincipal.x) / uFocal,
                              (uPrincipal.y - vPx.y) / uFocal, -1.0));
    float along = dot(uCentre, dir);
    float d = length(uCentre - dir * along);
    float edge = clamp((uRadius - d) * uFocal / -uCentre.z + 0.5, 0.0, 1.0);
    if (edge <= 0.0) discard;
    float half_ = sqrt(max(uRadius * uRadius - d * d, 0.0));
    float rr = min(d / uRadius, 1.0);
    if (uPass == 0) {
        // a hollow ball hardly bends the middle and squeezes everything else in at the rim
        vec2 mid = uPrincipal + vec2(uCentre.x, -uCentre.y) * uFocal / -uCentre.z;
        vec2 at = mid + (vPx - mid) * (1.06 + 0.16 * rr * rr + 0.75 * pow(rr, 9.0));
        at += vec2(uTilt.x, uTilt.y) * uFocal * 0.05 * (1.0 - rr * rr);
        vec3 c = texture(uCity, (at - uCityRect.xy) / uCityRect.zw).rgb;
        // the far wall, seen from inside: the world upside down, faintly
        vec3 nb = (dir * (along + half_) - uCentre) / uRadius;
        vec3 rb = turned(reflect(dir, -nb));
        float fb = 0.05 + 0.50 * pow(1.0 - max(dot(dir, nb), 0.0), 3.0);
        c = mix(c, sky(rb), fb * 0.55);
        c += vec3(0.9, 0.97, 1.0) * lamps(rb) * 0.16;
        // more glass to look through towards the rim
        float thick = smoothstep(0.72, 1.0, rr);
        c = mix(c, c * vec3(0.40, 0.74, 0.92), thick * 0.75);
        c = mix(c, c * vec3(0.93, 0.98, 1.0), 0.6);
        outColor = vec4(c, 1.0) * edge * uAlpha;
        return;
    }
    vec3 n = (dir * (along - half_) - uCentre) / uRadius;
    vec3 r = turned(reflect(dir, n));
    float f = 0.035 + 0.965 * pow(1.0 - max(dot(-dir, n), 0.0), 4.2);
    vec3 c = sky(r) * f;
    float a = f * 0.80;
    float w = lamps(r);
    c += vec3(1.0) * w * 0.80;
    a = max(a, w * 0.78);
    // colours part a little where the glass is steepest
    float rim = smoothstep(0.90, 0.985, rr) * (1.0 - smoothstep(0.985, 1.0, rr));
    c += rim * 0.10 * vec3(0.7 + 0.3 * n.y, 0.85, 1.0 - 0.25 * n.x);
    outColor = vec4(min(c, vec3(1.0)), min(a, 1.0)) * edge * uAlpha;
}
"""

internal const val GLASS_MESH_VS = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNor;
layout(location = 2) in vec2 aUv;
uniform mat4 uModel;
uniform mat4 uProj;
out vec3 vAt;
out vec3 vNor;
out vec2 vUv;
void main() {
    vec4 w = uModel * vec4(aPos, 1.0);
    vAt = w.xyz;
    vNor = mat3(uModel) * aNor;
    vUv = aUv;
    gl_Position = uProj * w;
}
"""

/** The cartridge and the chrome rings, seen from the origin */
internal const val GLASS_MESH_FS = """#version 300 es
precision highp float;
in vec3 vAt;
in vec3 vNor;
in vec2 vUv;
uniform int uKind;        // 0 plastic, 1 label, 2 gold contacts, 3 chrome
uniform sampler2D uTex;
uniform float uAlpha;
uniform float uShine;     // 1 in the glass city, 0 as the insert animation lights the card
uniform vec3 uLamp;       // the insert animation's light
uniform vec3 uHalf;       // for the rings: the ball's centre z, which half to draw, the ball's radius
$GLASS_LIGHT
out vec4 outColor;
void main() {
    vec3 v = normalize(-vAt);
    vec3 n = normalize(vNor);
    if (dot(n, v) < 0.0) n = -n;
    vec3 r = turned(reflect(-v, n));
    float f = pow(1.0 - max(dot(n, v), 0.0), 4.0);
    if (uKind == 3) {
        if (uHalf.y != 0.0 && (vAt.z - uHalf.x) * uHalf.y < 0.0) discard;
        vec3 c = sky(r);
        c = mix(vec3(dot(c, vec3(0.3, 0.5, 0.2))), c, 0.72);   // chrome is greyer than the sky
        c = pow(c, vec3(1.25)) * 1.08 + lamps(r);
        outColor = vec4(min(c, vec3(1.0)), 1.0) * uAlpha;
        return;
    }
    vec3 light = normalize(vec3(-0.45, 0.62, 0.66));
    float dif = max(dot(n, light), 0.0);
    float lit = 0.66 + 0.46 * dif + 0.06 * n.y;
    vec3 base;
    float gloss;
    if (uKind == 1) {
        vec4 t = texture(uTex, vUv);
        if (t.a < 0.02) discard;
        base = t.rgb;
        lit = mix(lit, 1.06, 0.6);
        gloss = 0.03;
    } else if (uKind == 2) {
        base = texture(uTex, vUv).rgb;
        gloss = 0.16;
    } else {
        base = vec3(0.955, 0.965, 0.975);
        gloss = 0.03;
    }
    vec3 c = base * lit;
    c = mix(c, sky(r), gloss + 0.55 * f);
    c += lamps(r) * (uKind == 1 ? 0.30 : 0.10);
    vec3 plain = base;
    if (uKind == 0) {
        float d = max(dot(n, uLamp), 0.0);
        plain = vec3(0.86, 0.86, 0.84) * (0.33 + 0.62 * d)
            + 0.08 * pow(max(dot(n, normalize(uLamp + v)), 0.0), 14.0);
    }
    c = mix(plain, c, uShine);
    outColor = vec4(clamp(c, 0.0, 1.0), 1.0) * uAlpha;
}
"""
