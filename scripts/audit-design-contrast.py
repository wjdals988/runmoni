"""Validate the opaque semantic roles used in native Runmoni screens."""
import json
from pathlib import Path
import re
from xml.etree import ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
THEME = (ROOT / "app/src/main/java/com/runmoni/app/ui/RunmoniTheme.kt").read_text()
RES = ROOT / "app/src/main/res"


def palette(name, constructor):
    return re.search(rf"private val {name} = {constructor}\((.*?)\n\)", THEME, re.S)[1]


def colors(source, accent=None):
    values = dict(re.findall(r"(\w+)\s*=\s*Color\(0xFF([\dA-Fa-f]{6})\)", source))
    values.update((name, "FFFFFF") for name in re.findall(r"(\w+)\s*=\s*Color\.White", source))
    if accent:
        values.update((name, accent[ref]) for name, ref in re.findall(r"(\w+)\s*=\s*(?:Day|Night)Accents\.(\w+)", source))
    return values


def luminance(value):
    def linear(channel):
        return channel / 12.92 if channel <= .04045 else ((channel + .055) / 1.055) ** 2.4
    values = [linear(int(value[i:i+2], 16)/255) for i in (0, 2, 4)]
    return sum(channel * weight for channel, weight in zip(values, (.2126, .7152, .0722)))


results = []


def check(group, values, foreground, background, minimum=4.5):
    lo, hi = sorted(luminance(values[name]) for name in (foreground, background))
    ratio = (hi+.05)/(lo+.05)
    results.append({"group":group, "foreground":foreground, "background":background,
        "contrast": round(ratio, 3), "minimum": minimum, "passed":ratio>=minimum})


for mode, constructor in (("Day", "lightColorScheme"), ("Night", "darkColorScheme")):
    accent = colors(palette(mode + "Accents", "RunmoniAccents"))
    value = colors(palette(mode + "Colors", constructor), accent)
    for ink, surface in (
        ("onBackground","background"), ("onSurface","surface"), ("onSurfaceVariant","surface"),
        ("onSurfaceVariant","background"), ("onSurfaceVariant","tertiaryContainer"), ("primary","surface"), ("onPrimary","primary"), ("onPrimaryContainer","primaryContainer"),
        ("onSecondaryContainer","secondaryContainer"), ("tertiary","tertiaryContainer"),
        ("onTertiaryContainer","tertiaryContainer"), ("onErrorContainer","errorContainer"),
    ):
        check(mode, value, ink, surface)
    check(mode, value, "outline", "surface", 3.0)
    check(mode, value, "outline", "background", 3.0)
    for role in ("primary", "onBackground", "onSurfaceVariant"):
        check(mode, {**value, **accent}, role, "mintWash", 3.0 if role == "primary" else 4.5)
    for role in ("good", "caution", "poor"):
        check(mode, accent, role, role+"Wash")

track = colors(re.search(r"internal object RunmoniTrack \{(.*?)\n}", THEME, re.S)[1])
for ink in ("OnBoard","Detail","Highlight","Recovery","Attention"):
    check("Running board", track, ink, "Board")
for mode, folder in (("Day", "values"), ("Night", "values-night")):
    widget = {element.attrib["name"].removeprefix("run_widget_"):element.text.removeprefix("#")
        for element in ET.parse(RES / folder / "run_widget_colors.xml").getroot()}
    for ink, surface in (
        ("text","surface"), ("muted","surface"), ("on_primary","primary"), ("on_primary","primary_pressed"),
        ("text","secondary"), ("text","secondary_pressed"),
    ):
        check(mode+" widget", widget, ink, surface)
    check(mode+" widget", widget, "live", "surface", 3.0)
print(json.dumps({"passed":sum(row["passed"] for row in results), "total":len(results), "checks": results}, indent=2))
raise SystemExit(0 if all(row["passed"] for row in results) else 1)
