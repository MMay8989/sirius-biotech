#!/usr/bin/env python3
"""Generate KMP Compose Kotlin tokens and PWA CSS variables from shared/design-tokens.json.

Usage:
    python3 scripts/generate_design_tokens.py
    python3 scripts/generate_design_tokens.py --check
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path
from typing import Any

HEX_COLOR_RE = re.compile(r"^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$")
REPO_ROOT = Path(__file__).resolve().parent.parent
DEFAULT_INPUT = REPO_ROOT / "shared" / "design-tokens.json"
DEFAULT_KOTLIN_OUT = (
    REPO_ROOT
    / "composeApp"
    / "src"
    / "commonMain"
    / "kotlin"
    / "ru"
    / "siriusbiotech"
    / "app"
    / "design"
    / "GeneratedTokens.kt"
)
DEFAULT_CSS_OUT = REPO_ROOT / "pwa" / "src" / "tokens.css"


def to_pascal_case(name: str) -> str:
    parts = re.split(r"[^A-Za-z0-9]+", name)
    result: list[str] = []
    for part in parts:
        if not part:
            continue
        # Preserve existing camelCase splits inside each token
        subparts = re.findall(r"[A-Z]?[a-z0-9]+|[A-Z]+(?=[A-Z]|$)", part)
        for sub in subparts:
            result.append(sub[0].upper() + sub[1:])
    return "".join(result)


def to_kebab_case(name: str) -> str:
    s1 = re.sub(r"([A-Z]+)([A-Z][a-z])", r"\1-\2", name)
    s2 = re.sub(r"([a-z0-9])([A-Z])", r"\1-\2", s1)
    return re.sub(r"[^a-zA-Z0-9]+", "-", s2).strip("-").lower()


def validate_hex_color(value: Any, label: str) -> str:
    if not isinstance(value, str) or not HEX_COLOR_RE.match(value):
        raise ValueError(f"Invalid hex color for {label}: {value!r}")
    return value.upper()


def hex_to_compose_color(value: str, label: str) -> str:
    """Convert #RRGGBB or CSS #RRGGBBAA into Compose Color(0xAARRGGBB)."""
    hex_str = validate_hex_color(value, label)[1:]
    if len(hex_str) == 6:
        argb = f"FF{hex_str}"
    else:
        # Input is CSS #RRGGBBAA -> Compose expects 0xAARRGGBB
        argb = f"{hex_str[6:8]}{hex_str[0:6]}"
    return f"Color(0x{argb})"


def hex_to_css_color(value: str, label: str) -> str:
    """Convert #RRGGBB -> #RRGGBB, or #RRGGBBAA -> rgba(r, g, b, a)."""
    hex_str = validate_hex_color(value, label)[1:]
    if len(hex_str) == 6:
        return f"#{hex_str}"
    r = int(hex_str[0:2], 16)
    g = int(hex_str[2:4], 16)
    b = int(hex_str[4:6], 16)
    a = round(int(hex_str[6:8], 16) / 255.0, 3)
    return f"rgba({r}, {g}, {b}, {a})"


def fmt_kotlin_number(value: int | float) -> str:
    if isinstance(value, bool):
        raise ValueError(f"Unexpected boolean numeric token: {value!r}")
    if isinstance(value, int) or float(value).is_integer():
        n = int(value)
        return f"({n})" if n < 0 else str(n)
    text = f"{float(value):.3f}".rstrip("0").rstrip(".")
    return f"({text}f)" if float(value) < 0 else f"{text}f"


def fmt_kotlin_float(value: int | float) -> str:
    text = f"{float(value):.4f}".rstrip("0").rstrip(".")
    if "." not in text:
        text += ".0"
    return f"({text}f)" if float(value) < 0 else f"{text}f"


def validate_tokens(data: dict[str, Any]) -> None:
    required_top = [
        "palette",
        "themes",
        "typography",
        "spacing",
        "radii",
        "elevation",
        "motion",
        "badges",
    ]
    missing = [key for key in required_top if key not in data]
    if missing:
        raise ValueError(f"Missing required sections in design-tokens.json: {missing}")

    themes = data["themes"]
    if "light" not in themes or "dark" not in themes:
        raise ValueError("themes must contain both 'light' and 'dark' objects")

    light_keys = set(themes["light"].keys())
    dark_keys = set(themes["dark"].keys())
    if light_keys != dark_keys:
        only_light = sorted(light_keys - dark_keys)
        only_dark = sorted(dark_keys - light_keys)
        raise ValueError(
            f"Light and dark theme token mismatch. Only in light: {only_light}; only in dark: {only_dark}"
        )


def render_kotlin(data: dict[str, Any]) -> str:
    palette: dict[str, str] = data["palette"]
    light: dict[str, str] = data["themes"]["light"]
    dark: dict[str, str] = data["themes"]["dark"]
    typography: dict[str, Any] = data["typography"]
    spacing: dict[str, int | float] = data["spacing"]
    radii: dict[str, int | float] = data["radii"]
    elevation: dict[str, dict[str, Any]] = data["elevation"]
    motion: dict[str, int | float] = data["motion"]
    badges: dict[str, dict[str, Any]] = data["badges"]
    version = data.get("meta", {}).get("version", "2.0.0")

    lines: list[str] = [
        "// AUTO-GENERATED FILE — DO NOT EDIT DIRECTLY.",
        "// Source: shared/design-tokens.json",
        "// Generator: scripts/generate_design_tokens.py",
        "",
        "package ru.siriusbiotech.app.design",
        "",
        "import androidx.compose.ui.graphics.Brush",
        "import androidx.compose.ui.graphics.Color",
        "import androidx.compose.ui.unit.Dp",
        "import androidx.compose.ui.unit.TextUnit",
        "import androidx.compose.ui.unit.dp",
        "import androidx.compose.ui.unit.sp",
        "",
        "/**",
        f" * Raw brand palette for Sirius.Biotech 2027 (Design System v{version}).",
        " */",
        "object SiriusPalette {",
    ]
    for key, value in palette.items():
        lines.append(f"    val {to_pascal_case(key)}: Color = {hex_to_compose_color(value, f'palette.{key}')}")
    lines.append("}")
    lines.append("")

    # Semantic color token container
    lines.append("/**")
    lines.append(" * Semantic color palette supporting Light and Dark themes.")
    lines.append(" */")
    lines.append("data class SiriusColorTokens(")
    for key in light.keys():
        lines.append(f"    val {key}: Color,")
    lines.append(") {")
    lines.append("    val heroGradientColors: List<Color>")
    lines.append("        get() = listOf(heroGradientStart, heroGradientMid, heroGradientEnd)")
    lines.append("")
    lines.append("    val heroGradient: Brush")
    lines.append("        get() = Brush.linearGradient(heroGradientColors)")
    lines.append("}")
    lines.append("")

    # GeneratedTokens master object
    lines.append("/**")
    lines.append(f" * Generated design tokens for Sirius.Biotech 2027 (v{version}).")
    lines.append(" */")
    lines.append("object GeneratedTokens {")
    lines.append(f'    const val Version: String = "{version}"')
    lines.append("")

    for mode_name, theme_map in (("Light", light), ("Dark", dark)):
        lines.append(f"    object {mode_name} {{")
        for key, value in theme_map.items():
            lines.append(
                f"        val {to_pascal_case(key)}: Color = {hex_to_compose_color(value, f'themes.{mode_name.lower()}.{key}')}"
            )
        lines.append("")
        lines.append("        val heroGradientColors: List<Color> = listOf(")
        lines.append("            HeroGradientStart,")
        lines.append("            HeroGradientMid,")
        lines.append("            HeroGradientEnd,")
        lines.append("        )")
        lines.append("")
        lines.append("        val heroGradient: Brush = Brush.linearGradient(heroGradientColors)")
        lines.append("")
        lines.append("        fun toColorTokens(): SiriusColorTokens = SiriusColorTokens(")
        for key in theme_map.keys():
            lines.append(f"            {key} = {to_pascal_case(key)},")
        lines.append("        )")
        lines.append("    }")
        lines.append("")

    lines.append("    val LightColorTokens: SiriusColorTokens = Light.toColorTokens()")
    lines.append("    val DarkColorTokens: SiriusColorTokens = Dark.toColorTokens()")
    lines.append("")

    # Typography
    lines.append("    object Typography {")
    lines.append(f'        const val FontFamily: String = "{typography["fontFamily"]}"')
    lines.append(f'        const val TabularNums: Boolean = {str(bool(typography.get("tabularNums", True))).lower()}')
    lines.append("")
    lines.append("        object Weights {")
    for wkey, wval in typography["weights"].items():
        lines.append(f"            const val {to_pascal_case(wkey)}: Int = {int(wval)}")
    lines.append("        }")
    lines.append("")
    for skey, spec in typography["scale"].items():
        lines.append(f"        object {to_pascal_case(skey)} {{")
        lines.append(f"            val Size: TextUnit = {fmt_kotlin_number(spec['sizeSp'])}.sp")
        lines.append(f"            val LineHeight: TextUnit = {fmt_kotlin_number(spec['lineHeightSp'])}.sp")
        lines.append(f"            const val Weight: Int = {int(spec['weight'])}")
        lines.append(
            f"            val LetterSpacing: TextUnit = {fmt_kotlin_number(spec['letterSpacingSp'])}.sp"
        )
        lines.append("        }")
    lines.append("    }")
    lines.append("")

    # Spacing
    lines.append("    object Spacing {")
    for key, val in spacing.items():
        lines.append(f"        val {to_pascal_case(key)}: Dp = {fmt_kotlin_number(val)}.dp")
    lines.append("    }")
    lines.append("")

    # Radii
    lines.append("    object Radii {")
    for key, val in radii.items():
        lines.append(f"        val {to_pascal_case(key)}: Dp = {fmt_kotlin_number(val)}.dp")
    lines.append("    }")
    lines.append("")

    # Elevation
    lines.append("    object Elevation {")
    for key, spec in elevation.items():
        lines.append(f"        val {to_pascal_case(key)}: Dp = {fmt_kotlin_number(spec['dp'])}.dp")
    lines.append("    }")
    lines.append("")

    # Motion
    lines.append("    object Motion {")
    for key, val in motion.items():
        if isinstance(val, float) and not val.is_integer():
            lines.append(f"        const val {to_pascal_case(key)}: Float = {fmt_kotlin_float(val)}")
        else:
            lines.append(f"        const val {to_pascal_case(key)}: Int = {int(val)}")
    lines.append("    }")
    lines.append("")

    # MSS & Summit Badges
    lines.append("    object Badges {")
    for badge_name, spec in badges.items():
        lines.append(f"        object {to_pascal_case(badge_name)} {{")
        for prop, val in spec.items():
            p_name = to_pascal_case(prop)
            if isinstance(val, str) and HEX_COLOR_RE.match(val):
                lines.append(
                    f"            val {p_name}: Color = {hex_to_compose_color(val, f'badges.{badge_name}.{prop}')}"
                )
            elif prop.endswith("Dp"):
                dp_name = to_pascal_case(prop[:-2])
                lines.append(f"            val {dp_name}: Dp = {fmt_kotlin_number(val)}.dp")
            elif isinstance(val, (int, float)) and not isinstance(val, bool):
                lines.append(f"            const val {p_name}: Int = {int(val)}")
        lines.append("        }")
    lines.append("    }")

    lines.append("}")
    lines.append("")
    return "\n".join(lines)


def render_css_theme_block(
    theme_map: dict[str, str],
    elevation: dict[str, dict[str, Any]],
    badges: dict[str, dict[str, Any]],
    is_dark: bool,
    indent: str = "  ",
) -> list[str]:
    mode_suffix = "Dark" if is_dark else "Light"
    shadow_key = "cssDark" if is_dark else "cssLight"
    lines: list[str] = [f"{indent}color-scheme: {'dark' if is_dark else 'light'};"]

    for key, value in theme_map.items():
        css_val = hex_to_css_color(value, f"themes.{mode_suffix.lower()}.{key}")
        lines.append(f"{indent}--sbs-{to_kebab_case(key)}: {css_val};")

    lines.append(
        f"{indent}--sbs-hero-gradient: linear-gradient(135deg, var(--sbs-hero-gradient-start) 0%, var(--sbs-hero-gradient-mid) 52%, var(--sbs-hero-gradient-end) 100%);"
    )

    for key, spec in elevation.items():
        lines.append(f"{indent}--sbs-shadow-{to_kebab_case(key)}: {spec[shadow_key]};")

    for badge_name, spec in badges.items():
        prefix = f"--sbs-badge-{to_kebab_case(badge_name)}"
        bg_key = "darkBg" if is_dark else "lightBg"
        text_key = "darkText" if is_dark else "lightText"
        if bg_key in spec:
            lines.append(f"{indent}{prefix}-bg: {hex_to_css_color(spec[bg_key], f'badges.{badge_name}.{bg_key}')};")
        if text_key in spec:
            lines.append(
                f"{indent}{prefix}-text: {hex_to_css_color(spec[text_key], f'badges.{badge_name}.{text_key}')};"
            )
        for cap_key in ("free", "filling", "full"):
            full_key = f"{cap_key}{mode_suffix}"
            if full_key in spec:
                lines.append(
                    f"{indent}{prefix}-{cap_key}: {hex_to_css_color(spec[full_key], f'badges.{badge_name}.{full_key}')};"
                )

    # Backwards-compatible aliases for existing PWA stylesheets (styles.css & wireframes)
    lines.append("")
    lines.append(f"{indent}/* Legacy & PWA compatibility aliases */")
    lines.append(f"{indent}--background: var(--sbs-canvas);")
    lines.append(f"{indent}--surface: var(--sbs-surface);")
    lines.append(f"{indent}--text: var(--sbs-ink);")
    lines.append(f"{indent}--ink: var(--sbs-ink);")
    lines.append(f"{indent}--muted: var(--sbs-muted);")
    lines.append(f"{indent}--accent: var(--sbs-primary);")
    lines.append(f"{indent}--line: var(--sbs-border);")
    lines.append(f"{indent}--line-strong: var(--sbs-border-strong);")
    lines.append(f"{indent}--danger: var(--sbs-danger);")
    lines.append(f"{indent}--teal: var(--sbs-primary);")
    lines.append(f"{indent}--teal-dark: var(--sbs-primary-dark);")
    lines.append(f"{indent}--teal-deep: var(--sbs-primary-deep);")
    lines.append(f"{indent}--teal-tint: var(--sbs-primary-soft);")
    return lines


def render_css(data: dict[str, Any]) -> str:
    palette: dict[str, str] = data["palette"]
    light: dict[str, str] = data["themes"]["light"]
    dark: dict[str, str] = data["themes"]["dark"]
    typography: dict[str, Any] = data["typography"]
    spacing: dict[str, int | float] = data["spacing"]
    radii: dict[str, int | float] = data["radii"]
    elevation: dict[str, dict[str, Any]] = data["elevation"]
    motion: dict[str, int | float] = data["motion"]
    badges: dict[str, dict[str, Any]] = data["badges"]
    version = data.get("meta", {}).get("version", "2.0.0")

    lines: list[str] = [
        "/*",
        " * AUTO-GENERATED FILE — DO NOT EDIT DIRECTLY.",
        f" * Sirius.Biotech 2027 Design Tokens v{version}",
        " * Source: shared/design-tokens.json",
        " * Generator: scripts/generate_design_tokens.py",
        " */",
        "",
        ":root {",
        "  /* Raw Brand Palette */",
    ]
    for key, value in palette.items():
        lines.append(f"  --sbs-palette-{to_kebab_case(key)}: {hex_to_css_color(value, f'palette.{key}')};")

    lines.append("")
    lines.append("  /* Semantic Light Theme */")
    lines.extend(render_css_theme_block(light, elevation, badges, is_dark=False, indent="  "))

    lines.append("")
    lines.append("  /* Typography */")
    lines.append(f"  --sbs-font-family: {typography['fallbackStack']};")
    if typography.get("tabularNums", True):
        lines.append("  --sbs-font-variant-numeric: tabular-nums;")
    for wkey, wval in typography["weights"].items():
        lines.append(f"  --sbs-font-weight-{to_kebab_case(wkey)}: {int(wval)};")
    for skey, spec in typography["scale"].items():
        kebab = to_kebab_case(skey)
        lines.append(f"  --sbs-text-{kebab}-size: {spec['sizeSp']}px;")
        lines.append(f"  --sbs-text-{kebab}-line: {spec['lineHeightSp']}px;")
        lines.append(f"  --sbs-text-{kebab}-weight: {int(spec['weight'])};")
        lines.append(f"  --sbs-text-{kebab}-tracking: {spec['letterSpacingSp']}px;")

    lines.append("")
    lines.append("  /* Spacing */")
    for key, val in spacing.items():
        lines.append(f"  --sbs-space-{to_kebab_case(key)}: {val}px;")

    lines.append("")
    lines.append("  /* Radii */")
    for key, val in radii.items():
        lines.append(f"  --sbs-radius-{to_kebab_case(key)}: {val}px;")

    lines.append("")
    lines.append("  /* Motion */")
    for key, val in motion.items():
        kebab = to_kebab_case(key)
        if key.endswith("Ms"):
            lines.append(f"  --sbs-motion-{kebab}: {int(val)}ms;")
        else:
            lines.append(f"  --sbs-motion-{kebab}: {val};")

    lines.append("")
    lines.append("  /* MSS Badge Geometry */")
    for badge_name, spec in badges.items():
        prefix = f"--sbs-badge-{to_kebab_case(badge_name)}"
        for prop, val in spec.items():
            if prop.endswith("Dp"):
                prop_kebab = to_kebab_case(prop[:-2])
                lines.append(f"  {prefix}-{prop_kebab}: {val}px;")
            elif isinstance(val, int) and not isinstance(val, bool):
                lines.append(f"  {prefix}-{to_kebab_case(prop)}: {val};")

    lines.append("}")
    lines.append("")

    # Explicit Dark Mode selector
    lines.append('[data-theme="dark"] {')
    lines.append("  /* Semantic Dark Theme */")
    lines.extend(render_css_theme_block(dark, elevation, badges, is_dark=True, indent="  "))
    lines.append("}")
    lines.append("")

    # Optional system-following dark mode opt-in
    lines.append("@media (prefers-color-scheme: dark) {")
    lines.append('  :root[data-theme="system"] {')
    lines.extend(render_css_theme_block(dark, elevation, badges, is_dark=True, indent="    "))
    lines.append("  }")
    lines.append("}")
    lines.append("")
    return "\n".join(lines)


def write_or_check(path: Path, content: str, check: bool) -> bool:
    if check:
        if not path.exists():
            print(f"[DRIFT] Missing generated file: {path}", file=sys.stderr)
            return False
        existing = path.read_text(encoding="utf-8")
        if existing != content:
            print(f"[DRIFT] Out-of-date generated file: {path}", file=sys.stderr)
            return False
        print(f"[OK] Up to date: {path}")
        return True

    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")
    print(f"[GENERATED] {path} ({len(content.splitlines())} lines)")
    return True


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Generate Compose Kotlin tokens and PWA CSS custom properties from shared/design-tokens.json."
    )
    parser.add_argument("--input", type=Path, default=DEFAULT_INPUT, help="Path to design-tokens.json")
    parser.add_argument("--kotlin-out", type=Path, default=DEFAULT_KOTLIN_OUT, help="Path to GeneratedTokens.kt")
    parser.add_argument("--css-out", type=Path, default=DEFAULT_CSS_OUT, help="Path to tokens.css")
    parser.add_argument(
        "--check",
        action="store_true",
        help="Verify generated files match shared/design-tokens.json without writing.",
    )
    args = parser.parse_args()

    raw = args.input.read_text(encoding="utf-8")
    data = json.loads(raw)
    validate_tokens(data)

    kotlin_src = render_kotlin(data)
    css_src = render_css(data)

    ok_kt = write_or_check(args.kotlin_out, kotlin_src, check=args.check)
    ok_css = write_or_check(args.css_out, css_src, check=args.check)
    return 0 if (ok_kt and ok_css) else 1


if __name__ == "__main__":
    raise SystemExit(main())
