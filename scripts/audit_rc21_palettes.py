#!/usr/bin/env python3
"""Audit the three RC21 fixed palettes; not an on-device accessibility certification."""
import json
import re
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(__file__).resolve().parents[1]
names = {"ThemeOverlay.Kotatsu.Rc21" + name for name in ("Washi", "Matcha", "Ink")}
pairs = [
    ("colorSurface", "colorOnSurface"),
    ("colorPrimary", "colorOnPrimary"),
    ("colorPrimaryContainer", "colorOnPrimaryContainer"),
    ("colorSecondary", "colorOnSecondary"),
    ("colorSecondaryContainer", "colorOnSecondaryContainer"),
    ("colorTertiary", "colorOnTertiary"),
    ("colorTertiaryContainer", "colorOnTertiaryContainer"),
    ("colorSurfaceVariant", "colorOnSurfaceVariant"),
    ("colorSurfaceInverse", "colorOnSurfaceInverse"),
    ("colorSurface", "colorOnSurfaceVariant"),
    ("colorSurface", "colorPrimary"),
    ("colorSurface", "colorSecondary"),
    ("colorSurface", "colorTertiary"),
] + [(name, "colorOnSurface") for name in (
    "colorSurfaceDim", "colorSurfaceBright", "colorSurfaceContainerLowest",
    "colorSurfaceContainerLow", "colorSurfaceContainer", "colorSurfaceContainerHigh",
    "colorSurfaceContainerHighest")]
def luminance(value):
    assert re.fullmatch(r"#[0-9a-fA-F]{6}", value), value
    rgb = [int(value[i:i+2],16)/255 for i in (1,3,5)]
    rgb = [c/12.92 if c <= 0.04045 else ((c+0.055)/1.055)**2.4 for c in rgb]
    return sum(a*b for a,b in zip(rgb,(0.2126,0.7152,0.0722)))
report = []
for mode in ("values", "values-night"):
    styles = ET.parse(root/"app/src/main/res"/mode/"rc21_theme_palettes.xml").getroot()
    assert {s.attrib["name"] for s in styles} == names
    assert len(styles) == 3
    for style in styles:
        assert style.attrib.get("parent") == "ThemeOverlay.Kotatsu"
        roles = {item.attrib["name"]: item.text for item in style}
        assert len(roles) == len(style)
        assert roles["android:colorBackground"] == roles["colorSurface"]
        assert roles["android:windowBackground"] == roles["colorSurface"]
        assert roles["colorOnBackground"] == roles["colorOnSurface"]
        ratios = []
        for a,b in pairs:
            x,y = sorted((luminance(roles[a]),luminance(roles[b])))
            ratio = (y+0.05)/(x+0.05)
            assert ratio >= 4.5, (mode, style.attrib["name"], a, b, ratio)
            ratios.append(ratio)
        report.append({"mode":mode,"palette":style.attrib["name"],"pairs":len(ratios),"minimum_contrast":min(ratios)})
out = root/"build/rc21-palette-audit.json"
out.parent.mkdir(parents=True,exist_ok=True)
out.write_text(json.dumps({"palettes":report,"device_verified":False},indent=2)+"\n")
print(json.dumps(report,indent=2))
print("PASS: 120 opaque color-role pairs; does not evaluate wallpapers, states, or device rendering")
