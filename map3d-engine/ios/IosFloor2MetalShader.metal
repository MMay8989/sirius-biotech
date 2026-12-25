// =============================================================================
// IosFloor2MetalShader.metal
// Sirius.Biotech 2026/2027 — Programmatic 3D Floor-2 Metal Shading Language Suite
//
// 1:1 visual & mathematical parity with Android GLES 3.0 (`Map3DGLRenderer.kt`)
// and `programmatic_3d_floor2_spec.md` Sections 1–4.
//
// Coordinate frame: Floor2LocalMetric (Right-Handed, Z-Up, 1 unit = 1.0 m)
//   +lx = azimuth 180.78 deg (~South), +ly = 90.78 deg (~East), +lz = Up
//   glTF / S24 Ultra Y-Up drop-in matrix M_{Y->Z} applied to model matrix (det = +1)
//
// Vertex buffer layouts (identical to Android & KMP IosFloor2Renderer3D.kt):
//   - ArchVertexIn   (44 bytes = 11 floats): pos(3), norm(3), color(4), ao(1)
//   - RibbonVertexIn (24 bytes =  6 floats): pos(3), uv(2), param(1)
//   - HazardVertexIn (36 bytes =  9 floats): pos(3), norm(3), uv(2), kind(1)
// =============================================================================

#include <metal_stdlib>
using namespace metal;

// -----------------------------------------------------------------------------
// Uniform Buffers (16-byte aligned, matched to Kotlin MetalFrameUniforms)
// -----------------------------------------------------------------------------

struct FrameUniforms {
    float4x4 viewProj;           // Metal clip space (z in [0, 1])
    float4   eyePosAndTime;      // xyz = eyePos (local m), w = elapsed timeSec
    float4   sunDirAndExtrudeK;  // xyz = normalize(-0.42, -0.58, 0.70), w = extrudeK [0..1]
    float4   skyColorAndScale;   // rgb = hemisphere sky color, w = scale (px/m)
    float4   groundColorAndFade; // rgb = hemisphere ground color, w = photoFade [0..1]
    float4   photoClipAabb;      // xy = minXY, zw = maxXY of active S24 Ultra 3D Photo chunk
    float4   skyHorizonColor;    // rgb = horizon clear gradient color, w = pitchNorm [0..1]
    float4   skyZenithColor;     // rgb = zenith clear gradient color, w = isDarkTheme (0/1)
};

struct ArchMaterialUniforms {
    float4 rimColorAndTopZ;      // rgb = crown highlight tint, w = topZ (e.g. 3.80 m / 3.60 m)
    float4 params;               // x = isFloorGrid (0/1), y = gridAlpha, z = isGlass (0/1), w = ceilingAlpha
    float4 gridColorAndSpacing;  // rgb = architectural tile grid color, w = majorSpacingM (3.0 m)
};

struct RouteUniforms {
    float4 coreColorAndAlpha;    // rgb = #196EFF (Light) / #3B82F6 (Dark), w = alpha
    float4 casingColorAndWidth;  // rgb = #FFFFFF, w = casingStart (0.74)
    float4 animParams;           // x = chevronSpeed (2.4 m/s), y = spacing (3.2 m), z = isPassed, w = xrayAlpha
};

struct ClosureUniforms {
    float4 redColorAndAlpha;     // rgb = #DC2626 (Light) / #EF4444 (Dark), w = barrierAlpha
    float4 stripeColorAndSpeed;  // rgb = #FFFFFF (Light) / #1E293B (Dark), w = scrollSpeed (0.4 m/s)
    float4 animParams;           // x = stripePitch (1.1 m), y = fresnelPower (2.2), z = xrayAlpha, w = pad
};

struct EscalatorUniforms {
    float4 upColorAndSpeed;      // rgb = #38B2AC / #2EC4C9, w = speed (0.55 m/s)
    float4 downColorAndSpacing;  // rgb = #60A5FA, w = spacing (1.40 m)
    float4 treadColorAndAlpha;   // rgb = #CBD5E1 / #334155, w = alpha
};

struct PinUniforms {
    float4 primaryColorAndAlpha; // rgb = #196EFF / #2EC4C9, w = opacity
    float4 anchorAndRadius;      // xyz = goal (lx, ly, lz), w = maxRadiusM (2.90 m)
    float4 animParams;           // x = periodSec (1.8 s), y = minRadiusM (0.55 m), z = phaseOffset, w = pad
};

// -----------------------------------------------------------------------------
// Vertex Input / Output Structures
// -----------------------------------------------------------------------------

struct ArchVertexIn {
    float3 pos   [[attribute(0)]];
    float3 norm  [[attribute(1)]];
    float4 color [[attribute(2)]];
    float  ao    [[attribute(3)]];
};

struct ArchVertexOut {
    float4 clipPos  [[position]];
    float3 worldPos;
    float3 worldNorm;
    float4 color;
    float  ao;
    float  unscaledZ;
};

struct RibbonVertexIn {
    float3 pos   [[attribute(0)]];
    float2 uv    [[attribute(1)]]; // x = arcLenM, y = across [-1..+1]
    float  param [[attribute(2)]]; // direction sign (+1 UP / -1 DOWN) or opacity weight
};

struct RibbonVertexOut {
    float4 clipPos [[position]];
    float3 worldPos;
    float2 uv;
    float  param;
};

struct HazardVertexIn {
    float3 pos  [[attribute(0)]];
    float3 norm [[attribute(1)]];
    float2 uv   [[attribute(2)]]; // x = arcLenM, y = heightM
    float  kind [[attribute(3)]]; // 0 = curb/rail/post, 1 = hazard wall, 2 = ground hatch
};

struct HazardVertexOut {
    float4 clipPos [[position]];
    float3 worldPos;
    float3 worldNorm;
    float2 uv;
    float  kind;
};

struct SkyVertexOut {
    float4 clipPos [[position]];
    float2 uv;
};

// -----------------------------------------------------------------------------
// Shared Lighting & S24 Ultra Photogrammetry Zone Feather Helpers
// -----------------------------------------------------------------------------

static inline float photoZoneAlphaFactor(float2 worldXY, float4 clipAabb, float photoFade) {
    if (photoFade <= 0.001f) {
        return 1.0f;
    }
    float2 dLo = worldXY - clipAabb.xy;
    float2 dHi = clipAabb.zw - worldXY;
    float insideDist = min(min(dLo.x, dLo.y), min(dHi.x, dHi.y));
    // 1.5 m soft feather margin across scanned <-> unscanned boundary
    float clipMask = smoothstep(-0.75f, 0.75f, insideDist);
    return mix(1.0f, 1.0f - clipMask, photoFade);
}

static inline float3 computeArchitecturalLit(
    float3 N,
    float3 baseRgb,
    float ao,
    constant FrameUniforms& frame
) {
    float3 sunDir = normalize(frame.sunDirAndExtrudeK.xyz);
    float ndl = max(dot(N, sunDir), 0.0f);
    float hemiT = N.z * 0.5f + 0.5f;
    float3 hemi = mix(frame.groundColorAndFade.rgb, frame.skyColorAndScale.rgb, hemiT);
    return baseRgb * (hemi * 0.62f + float3(0.46f) * ndl) * ao;
}

// -----------------------------------------------------------------------------
// 0. Fullscreen Oblique Sky / Horizon Backdrop
// -----------------------------------------------------------------------------

vertex SkyVertexOut skyBackdropVertex(uint vid [[vertex_id]]) {
    constexpr float2 positions[3] = {
        float2(-1.0f, -1.0f),
        float2( 3.0f, -1.0f),
        float2(-1.0f,  3.0f)
    };
    SkyVertexOut out;
    out.clipPos = float4(positions[vid], 0.9999f, 1.0f);
    out.uv = positions[vid] * 0.5f + 0.5f;
    return out;
}

fragment float4 skyBackdropFragment(
    SkyVertexOut in [[stage_in]],
    constant FrameUniforms& frame [[buffer(0)]]
) {
    float pitchK = clamp(frame.skyHorizonColor.w, 0.0f, 1.0f);
    float gradT = smoothstep(0.42f, 1.0f, in.uv.y) * pitchK;
    float3 col = mix(frame.skyHorizonColor.rgb, frame.skyZenithColor.rgb, gradT);
    return float4(col, 1.0f);
}

// -----------------------------------------------------------------------------
// 1. Architectural Walls, Service Islands, Booths 9-31, Atom Tiers, WCs, Plinth
// -----------------------------------------------------------------------------

vertex ArchVertexOut archWallVertex(
    ArchVertexIn in [[stage_in]],
    constant FrameUniforms& frame [[buffer(1)]]
) {
    float extrudeK = frame.sunDirAndExtrudeK.w;
    // Preserve monotonic depth stratification in 2D (extrudeK == 0) so coplanar layers never Z-fight
    float zScale = mix(0.01f, 1.0f, extrudeK);
    float3 p = float3(in.pos.xy, in.pos.z * zScale);

    ArchVertexOut out;
    out.clipPos = frame.viewProj * float4(p, 1.0f);
    out.worldPos = p;
    out.worldNorm = in.norm;
    out.color = in.color;
    out.ao = mix(1.0f, in.ao, extrudeK);
    out.unscaledZ = in.pos.z;
    return out;
}

fragment float4 archWallFragment(
    ArchVertexOut in [[stage_in]],
    constant FrameUniforms& frame [[buffer(1)]],
    constant ArchMaterialUniforms& mat [[buffer(2)]]
) {
    float extrudeK = frame.sunDirAndExtrudeK.w;
    float3 N = normalize(in.worldNorm);
    float3 lit = computeArchitecturalLit(N, in.color.rgb, in.ao, frame);

    // Crisp architectural top crown rim highlight on sidewalls near topZ
    float topZ = mat.rimColorAndTopZ.w;
    if (topZ > 0.01f) {
        float isSide = 1.0f - step(0.85f, abs(N.z));
        float topBand = smoothstep(topZ - 0.18f, topZ, in.unscaledZ);
        lit += mat.rimColorAndTopZ.rgb * (isSide * topBand * 0.16f * extrudeK);
    }

    float alpha = in.color.a * photoZoneAlphaFactor(
        in.worldPos.xy,
        frame.photoClipAabb,
        frame.groundColorAndFade.w
    );
    if (alpha < 0.01f) {
        discard_fragment();
    }
    return float4(clamp(lit, 0.0f, 1.0f), alpha);
}

// -----------------------------------------------------------------------------
// 2. Walkable Floor-2 Slab with Screen-Space Derivative Antialiased Tile Grid
// -----------------------------------------------------------------------------

vertex ArchVertexOut floorSlabVertex(
    ArchVertexIn in [[stage_in]],
    constant FrameUniforms& frame [[buffer(1)]]
) {
    float extrudeK = frame.sunDirAndExtrudeK.w;
    float zScale = mix(0.01f, 1.0f, extrudeK);
    float3 p = float3(in.pos.xy, in.pos.z * zScale);

    ArchVertexOut out;
    out.clipPos = frame.viewProj * float4(p, 1.0f);
    out.worldPos = p;
    out.worldNorm = in.norm;
    out.color = in.color;
    out.ao = mix(1.0f, in.ao, extrudeK);
    out.unscaledZ = in.pos.z;
    return out;
}

fragment float4 floorSlabFragment(
    ArchVertexOut in [[stage_in]],
    constant FrameUniforms& frame [[buffer(1)]],
    constant ArchMaterialUniforms& mat [[buffer(2)]]
) {
    float3 N = normalize(in.worldNorm);
    float3 lit = computeArchitecturalLit(N, in.color.rgb, in.ao, frame);

    // Procedural architectural tile grid on walkable top face (N.z > 0.85)
    if (mat.params.x > 0.5f && N.z > 0.85f) {
        float majorPitch = max(0.5f, mat.gridColorAndSpacing.w); // 3.0 m
        float2 majorCoord = in.worldPos.xy / majorPitch;
        float2 majorGrid = abs(fract(majorCoord - 0.5f) - 0.5f) / max(fwidth(majorCoord), float2(1e-4f));
        float majorLine = 1.0f - min(min(majorGrid.x, majorGrid.y), 1.0f);

        // Minor 1.0 m architectural grid fades in smoothly when scale > 12 px/m
        float scalePxPerM = frame.skyColorAndScale.w;
        float minorFade = smoothstep(11.0f, 18.0f, scalePxPerM);
        float minorLine = 0.0f;
        if (minorFade > 0.005f) {
            float2 minorCoord = in.worldPos.xy;
            float2 minorGrid = abs(fract(minorCoord - 0.5f) - 0.5f) / max(fwidth(minorCoord), float2(1e-4f));
            minorLine = (1.0f - min(min(minorGrid.x, minorGrid.y), 1.0f)) * minorFade * 0.55f;
        }

        float gridStrength = clamp(max(majorLine, minorLine) * mat.params.y, 0.0f, 0.25f);
        lit = mix(lit, mat.gridColorAndSpacing.rgb, gridStrength);
    }

    float alpha = in.color.a * photoZoneAlphaFactor(
        in.worldPos.xy,
        frame.photoClipAabb,
        frame.groundColorAndFade.w
    );
    if (alpha < 0.01f) {
        discard_fragment();
    }
    return float4(clamp(lit, 0.0f, 1.0f), alpha);
}

// -----------------------------------------------------------------------------
// 3. Active Biotech Halls Translucent Glass Curtain, Mullions & X-Ray Roof
// -----------------------------------------------------------------------------

vertex ArchVertexOut glassHallVertex(
    ArchVertexIn in [[stage_in]],
    constant FrameUniforms& frame [[buffer(1)]]
) {
    float extrudeK = frame.sunDirAndExtrudeK.w;
    float zScale = mix(0.01f, 1.0f, extrudeK);
    float3 p = float3(in.pos.xy, in.pos.z * zScale);

    ArchVertexOut out;
    out.clipPos = frame.viewProj * float4(p, 1.0f);
    out.worldPos = p;
    out.worldNorm = in.norm;
    out.color = in.color;
    // For glass walls, `in.ao` encodes horizontal arc-length `u` (metres) for 2.40 m mullions
    out.ao = in.ao;
    out.unscaledZ = in.pos.z;
    return out;
}

fragment float4 glassHallFragment(
    ArchVertexOut in [[stage_in]],
    constant FrameUniforms& frame [[buffer(1)]],
    constant ArchMaterialUniforms& mat [[buffer(2)]]
) {
    float extrudeK = frame.sunDirAndExtrudeK.w;
    float3 N = normalize(in.worldNorm);
    float3 V = normalize(frame.eyePosAndTime.xyz - in.worldPos);
    if (dot(N, V) < 0.0f) {
        N = -N;
    }

    float3 lit = computeArchitecturalLit(N, in.color.rgb, 1.0f, frame);
    float isRoof = step(0.85f, abs(N.z));

    // Spec Section 1.4 Fresnel edge reflectance + 2.40 m vertical aluminum mullions
    float ndv = abs(dot(N, V));
    float fresnel = pow(1.0f - ndv, 2.4f);
    float glassAlpha = clamp(0.20f + 0.42f * fresnel, 0.20f, 0.68f);

    // Subtle vertical aluminum mullions spaced every 2.40 m along wall arc-length
    float mullionPhase = abs(fract(in.ao / 2.40f + 0.5f) - 0.5f) * 2.40f;
    float mullionMask = (1.0f - isRoof) * (1.0f - smoothstep(0.03f, 0.065f, mullionPhase));
    lit = mix(lit, mat.rimColorAndTopZ.rgb * 0.65f, mullionMask * 0.65f);
    glassAlpha = mix(glassAlpha, 0.85f, mullionMask);

    // Specular architectural glazing highlight
    float3 sunDir = normalize(frame.sunDirAndExtrudeK.xyz);
    float3 H = normalize(sunDir + V);
    float spec = pow(max(dot(N, H), 0.0f), 28.0f) * 0.26f * extrudeK;
    lit += float3(spec);

    float ceilingAlpha = mat.params.w; // 0.18 normal, 0.08 Atom oculus, 0.03 X-ray reveal
    float outAlpha = mix(glassAlpha, ceilingAlpha, isRoof) * in.color.a;
    outAlpha *= extrudeK;

    outAlpha *= photoZoneAlphaFactor(
        in.worldPos.xy,
        frame.photoClipAabb,
        frame.groundColorAndFade.w
    );
    if (outAlpha < 0.01f) {
        discard_fragment();
    }
    return float4(clamp(lit, 0.0f, 1.0f), outAlpha);
}

// -----------------------------------------------------------------------------
// 4. Twin-Bank Sloped Public Escalators (Animated UP / DOWN Chevrons)
// -----------------------------------------------------------------------------

vertex RibbonVertexOut escalatorBeltVertex(
    RibbonVertexIn in [[stage_in]],
    constant FrameUniforms& frame [[buffer(1)]]
) {
    float extrudeK = frame.sunDirAndExtrudeK.w;
    float zScale = mix(0.01f, 1.0f, extrudeK);
    float3 p = float3(in.pos.xy, in.pos.z * zScale);
    RibbonVertexOut out;
    out.clipPos = frame.viewProj * float4(p, 1.0f);
    out.worldPos = p;
    out.uv = in.uv;
    out.param = in.param; // +1.0 = UP lane, -1.0 = DOWN lane
    return out;
}

fragment float4 escalatorBeltFragment(
    RibbonVertexOut in [[stage_in]],
    constant FrameUniforms& frame [[buffer(1)]],
    constant EscalatorUniforms& esc [[buffer(2)]]
) {
    float timeSec = frame.eyePosAndTime.w;
    float dirSign = (in.param >= 0.0f) ? 1.0f : -1.0f;
    float speed = esc.upColorAndSpeed.w;       // 0.55 m/s
    float spacing = esc.downColorAndSpacing.w; // 1.40 m

    // Ribbed step treads every 0.40 m
    float treadPhase = fract((in.uv.x - dirSign * timeSec * speed) / 0.40f);
    float treadShade = mix(0.86f, 1.04f, smoothstep(0.05f, 0.22f, treadPhase));
    float3 baseCol = esc.treadColorAndAlpha.rgb * treadShade;

    // Animated directional chevrons
    float ax = abs(in.uv.y);
    float phase = fract((in.uv.x - dirSign * timeSec * speed) / spacing);
    float chevronDist = abs((phase - 0.5f) - dirSign * ax * 0.34f);
    float chev = (1.0f - smoothstep(0.06f, 0.13f, chevronDist)) * (1.0f - smoothstep(0.55f, 0.64f, ax));
    float3 chevCol = (dirSign > 0.0f) ? esc.upColorAndSpeed.rgb : esc.downColorAndSpacing.rgb;

    float3 col = mix(baseCol, chevCol, chev * 0.88f);
    return float4(col, esc.treadColorAndAlpha.w);
}

// -----------------------------------------------------------------------------
// 5. Elevated 3D Glowing Route Ribbon (Core + Casing + Chevrons + Halo + Shadow)
// -----------------------------------------------------------------------------

vertex RibbonVertexOut routeRibbonVertex(
    RibbonVertexIn in [[stage_in]],
    constant FrameUniforms& frame [[buffer(1)]]
) {
    float extrudeK = frame.sunDirAndExtrudeK.w;
    // Preserve route stratum ordering (shadow < passed < alt < halo < active) matching GLES3
    float zLift = in.pos.z * max(0.15f, extrudeK);
    float3 p = float3(in.pos.xy, zLift);
    RibbonVertexOut out;
    out.clipPos = frame.viewProj * float4(p, 1.0f);
    out.worldPos = p;
    out.uv = in.uv;
    out.param = in.param;
    return out;
}

fragment float4 routeRibbonFragment(
    RibbonVertexOut in [[stage_in]],
    constant FrameUniforms& frame [[buffer(1)]],
    constant RouteUniforms& route [[buffer(2)]]
) {
    float ax = abs(in.uv.y);
    float casingEdge = route.casingColorAndWidth.w; // 0.74
    float casingMask = smoothstep(casingEdge, casingEdge + 0.04f, ax);

    float3 core = route.coreColorAndAlpha.rgb;
    if (route.animParams.z < 0.5f) {
        // Active route: forward-scrolling animated white chevrons (2.4 m/s, 3.2 m pitch)
        float timeSec = frame.eyePosAndTime.w;
        float speed = route.animParams.x;
        float spacing = max(0.5f, route.animParams.y);
        float phase = fract((in.uv.x - timeSec * speed) / spacing);
        float chevronDist = abs((phase - 0.5f) - ax * 0.36f);
        float chev = (1.0f - smoothstep(0.07f, 0.13f, chevronDist)) * (1.0f - smoothstep(0.56f, 0.62f, ax));
        core = mix(core, float3(1.0f), chev * 0.90f);
    }

    float3 col = mix(core, route.casingColorAndWidth.rgb, casingMask);
    float alpha = route.coreColorAndAlpha.w * route.animParams.w; // xrayAlpha = 1.0 (Pass 3a) or 0.32 (Pass 3b)
    return float4(col, alpha);
}

fragment float4 routeGlowFragment(
    RibbonVertexOut in [[stage_in]],
    constant RouteUniforms& route [[buffer(2)]]
) {
    // Soft Gaussian outer halo (alpha = 0.32 * exp(-3.2 * v^2))
    float v = in.uv.y;
    float g = exp(-3.2f * v * v);
    float alpha = 0.32f * g * route.coreColorAndAlpha.w;
    return float4(route.coreColorAndAlpha.rgb, alpha);
}

fragment float4 routeShadowFragment(
    RibbonVertexOut in [[stage_in]]
) {
    float v = in.uv.y;
    float alpha = 0.22f * exp(-2.8f * v * v);
    return float4(0.059f, 0.090f, 0.165f, alpha); // #0F172A soft floor shadow
}

// -----------------------------------------------------------------------------
// 6. 3D Red Admin Closure Barriers (Scrolling 45-deg Hazard Stripes + Ground Hatch)
// -----------------------------------------------------------------------------

vertex HazardVertexOut closureBarrierVertex(
    HazardVertexIn in [[stage_in]],
    constant FrameUniforms& frame [[buffer(1)]]
) {
    float extrudeK = frame.sunDirAndExtrudeK.w;
    // Match GLES3 VS_HAZARD: preserve 2D depth separation without collapsing barriers to z = 0
    float zVal = in.pos.z * max(0.05f, extrudeK);
    float3 p = float3(in.pos.xy, zVal);

    HazardVertexOut out;
    out.clipPos = frame.viewProj * float4(p, 1.0f);
    out.worldPos = p;
    out.worldNorm = in.norm;
    out.uv = in.uv;
    out.kind = in.kind;
    return out;
}

fragment float4 closureBarrierFragment(
    HazardVertexOut in [[stage_in]],
    constant FrameUniforms& frame [[buffer(1)]],
    constant ClosureUniforms& cl [[buffer(2)]]
) {
    float timeSec = frame.eyePosAndTime.w;
    float3 redCol = cl.redColorAndAlpha.rgb;
    float3 stripeCol = cl.stripeColorAndSpeed.rgb;
    float speed = cl.stripeColorAndSpeed.w;   // 0.40 m/s
    float pitch = max(0.25f, cl.animParams.x);
    float xrayAlpha = cl.animParams.z;

    if (in.kind < 0.5f) {
        // Kind 0: opaque curb / neon-red top rail / steel stanchion posts
        float3 N = normalize(in.worldNorm);
        float3 lit = computeArchitecturalLit(N, redCol, 1.0f, frame);
        return float4(lit, 0.96f * xrayAlpha);
    } else if (in.kind < 1.5f) {
        // Kind 1: translucent scrolling 45-deg red/white hazard-stripe energy barrier
        float3 N = normalize(in.worldNorm);
        float3 V = normalize(frame.eyePosAndTime.xyz - in.worldPos);
        float fresnel = pow(1.0f - abs(dot(N, V)), cl.animParams.y);
        float diag = fract((in.uv.x + in.uv.y - timeSec * speed) / pitch);
        float stripe = smoothstep(0.45f, 0.52f, diag) - smoothstep(0.95f, 1.0f, diag);
        float3 col = mix(redCol, stripeCol, stripe * 0.82f);
        col += redCol * fresnel * 0.35f;
        float alpha = clamp(cl.redColorAndAlpha.w + 0.25f * fresnel, 0.38f, 0.88f) * xrayAlpha;
        return float4(col, alpha);
    } else {
        // Kind 2: animated diagonal caution hatch on ground footprint (z = 0.035 m)
        float diag = fract((in.worldPos.x + in.worldPos.y - timeSec * speed * 0.6f) / (pitch * 1.4f));
        float hatch = smoothstep(0.42f, 0.50f, diag) * (1.0f - smoothstep(0.70f, 0.78f, diag));
        float alpha = mix(0.18f, 0.36f, hatch) * xrayAlpha;
        return float4(redCol, alpha);
    }
}

// -----------------------------------------------------------------------------
// 7. Pulsing 3D Destination Pin Ground Ripples & Analytical Ground-Contact AO Skirt
// -----------------------------------------------------------------------------

vertex RibbonVertexOut pinRippleVertex(
    RibbonVertexIn in [[stage_in]],
    constant FrameUniforms& frame [[buffer(1)]],
    constant PinUniforms& pin [[buffer(2)]]
) {
    float period = max(0.4f, pin.animParams.x);
    float t = fract(frame.eyePosAndTime.w / period + pin.animParams.z);
    float radius = mix(pin.animParams.y, pin.anchorAndRadius.w, t);
    // `in.uv` stores unit disc coords in [-1, +1]
    float3 p = float3(
        pin.anchorAndRadius.x + in.uv.x * radius,
        pin.anchorAndRadius.y + in.uv.y * radius,
        0.045f
    );
    RibbonVertexOut out;
    out.clipPos = frame.viewProj * float4(p, 1.0f);
    out.worldPos = p;
    out.uv = in.uv;
    out.param = t;
    return out;
}

fragment float4 pinRippleFragment(
    RibbonVertexOut in [[stage_in]],
    constant PinUniforms& pin [[buffer(2)]]
) {
    float r = length(in.uv);
    float ring = smoothstep(0.72f, 0.86f, r) * (1.0f - smoothstep(0.92f, 1.0f, r));
    float fade = (1.0f - in.param) * (1.0f - in.param) * 0.65f;
    float alpha = ring * fade * pin.primaryColorAndAlpha.w;
    if (alpha < 0.005f) {
        discard_fragment();
    }
    return float4(pin.primaryColorAndAlpha.rgb, alpha);
}

fragment float4 aoSkirtFragment(
    ArchVertexOut in [[stage_in]],
    constant FrameUniforms& frame [[buffer(1)]]
) {
    float extrudeK = frame.sunDirAndExtrudeK.w;
    // `in.ao` encodes normalized inner-to-outer falloff [1.0 inner -> 0.0 outer]
    float falloff = clamp(in.ao, 0.0f, 1.0f);
    float alpha = 0.24f * falloff * falloff * extrudeK;
    alpha *= photoZoneAlphaFactor(
        in.worldPos.xy,
        frame.photoClipAabb,
        frame.groundColorAndFade.w
    );
    if (alpha < 0.004f) {
        discard_fragment();
    }
    return float4(0.059f, 0.165f, 0.180f, alpha); // #0F2A2E analytical contact shadow
}
