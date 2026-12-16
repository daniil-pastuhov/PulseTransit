#!/usr/bin/env python3
"""Generates the Compose icon set from Material Symbols Rounded (Apache License 2.0).

The Fjord design uses one icon family, Material Symbols Rounded at weight 400 (SF Symbols on iOS).
Only the icons listed in ICONS are bundled: this downloads each one's SVG from
github.com/google/material-design-icons and writes
ui/src/commonMain/kotlin/com/example/pulsetransit/theme/PulseIcons.kt, with one ImageVector per
icon built from the SVG path, and the home-screen widgets' few as Android vector drawables
(app/src/main/res/drawable/ic_widget_*.xml), since a widget draws through RemoteViews. Add a name to
ICONS (and WIDGET_ICONS for a widget), rerun, and commit the result.

    scripts/gen-icons.py
"""

import re
import sys
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUTPUT = ROOT / "ui/src/commonMain/kotlin/com/example/pulsetransit/theme/PulseIcons.kt"
URL = "https://raw.githubusercontent.com/google/material-design-icons/master/symbols/web/{name}/materialsymbolsrounded/{name}{fill}_24px.svg"

# Material Symbols name -> whether to bundle the filled variant too.
ICONS = {
    # Transport modes and legs
    "directions_bus": False, "tram": False, "train": False, "subway": False, "directions_boat": False,
    "flight": False, "directions_walk": False, "hail": False, "departure_board": False, "route": False,
    # Weather (MET symbols, see weatherIcon in WeatherIcon.kt)
    "clear_day": False, "clear_night": False, "partly_cloudy_day": False, "partly_cloudy_night": False,
    "cloud": False, "foggy": False, "rainy": False, "rainy_light": False, "rainy_heavy": False,
    "rainy_snow": False, "weather_snowy": False, "snowing_heavy": False, "thunderstorm": False,
    # Actions and navigation
    "search": False, "settings": False, "refresh": False, "close": False, "arrow_back": False,
    "arrow_forward": False, "arrow_upward": False, "arrow_downward": False, "chevron_left": False,
    "chevron_right": False, "expand_more": False, "expand_less": False, "arrow_drop_down": False,
    "unfold_more": False, "more_vert": False, "add": False, "delete": False, "drag_indicator": False,
    "check": False, "logout": False, "tune": False, "filter_alt": False, "open_in_new": False, "history": False,
    "keyboard_arrow_up": False, "keyboard_arrow_down": False, "bookmark_add": False,
    "bookmark_added": True, "edit_location_alt": False, "add_location_alt": False,
    # Places and location
    "map": False, "location_on": False, "location_off": False, "my_location": False,
    "near_me": False, "near_me_disabled": False, "wrong_location": False, "where_to_vote": False,
    "home": False, "work": False, "school": False, "apartment": False, "church": False,
    "sports_score": False, "flag": True, "directions": False, "navigation": False,
    # Time
    "schedule": False, "event": False, "event_busy": False, "hourglass_top": False,
    # Status
    "info": False, "error": False, "cancel": False, "check_circle": True, "wifi_off": False,
    "cloud_off": False, "search_off": False, "running_with_errors": False, "system_update": False,
    "do_not_disturb_on": False, "check_box": True, "indeterminate_check_box": True, "lock": False,
    "visibility_off": False, "shield": False,
    # Notifications and devices
    "notifications": True, "notifications_active": False, "notifications_off": False,
    "photo_camera": False, "videocam_off": False, "sensors": False, "light_mode": False, "tv": False,
    "dashboard": False, "touch_app": False, "mail": False,
}

# The ones the home-screen widgets draw, written as vector drawables too.
WIDGET_ICONS = {
    "clear_day", "clear_night", "partly_cloudy_day", "partly_cloudy_night", "cloud", "foggy", "rainy",
    "rainy_light", "rainy_heavy", "rainy_snow", "weather_snowy", "snowing_heavy", "thunderstorm",
    "cloud_off", "add_location_alt", "schedule", "route", "location_off", "where_to_vote",
    "directions_walk", "chevron_right", "refresh", "location_on", "check",
}
DRAWABLES = ROOT / "app/src/main/res/drawable"

# Icons that point along the reading direction, so they flip in right-to-left layouts.
AUTO_MIRRORED = {"arrow_back", "arrow_forward", "chevron_left", "chevron_right", "directions_walk", "open_in_new"}


def kotlin_name(name, filled):
    return "".join(part.capitalize() for part in name.split("_")) + ("Filled" if filled else "")


def fetch(job):
    name, filled = job
    with urllib.request.urlopen(URL.format(name=name, fill="_fill1" if filled else "")) as response:
        svg = response.read().decode()
    if 'viewBox="0 -960 960 960"' not in svg:
        sys.exit(f"{name}: unexpected viewBox")
    paths = re.findall(r'<path d="([^"]+)"', svg)
    if not paths:
        sys.exit(f"{name}: no path")
    return name, filled, paths


def main():
    jobs = [(name, False) for name in ICONS] + [(name, True) for name, filled in ICONS.items() if filled]
    with ThreadPoolExecutor(max_workers=16) as pool:
        icons = sorted(pool.map(fetch, jobs), key=lambda icon: kotlin_name(icon[0], icon[1]))
    lines = [
        "// Generated by scripts/gen-icons.py from Material Symbols Rounded (Apache License 2.0).",
        "// Do not edit; add the icon to the script and rerun it.",
        "@file:Suppress(\"ktlint\", \"MaxLineLength\", \"LargeClass\")",
        "",
        "package com.example.pulsetransit.theme",
        "",
        "import androidx.compose.ui.graphics.vector.ImageVector",
        "",
        "/** The app's icons: Material Symbols Rounded, weight 400, outlined unless the name ends in Filled. */",
        "object PulseIcons {",
    ]
    for name, filled, paths in icons:
        mirrored = "true" if name in AUTO_MIRRORED else "false"
        joined = ", ".join(f'"{path}"' for path in paths)
        lines.append(f'    val {kotlin_name(name, filled)}: ImageVector by lazy {{ symbol("{kotlin_name(name, filled)}", {mirrored}, {joined}) }}')
    lines += ["}", ""]
    OUTPUT.write_text("\n".join(lines))
    print(f"Wrote {len(icons)} icons to {OUTPUT.relative_to(ROOT)}")
    widget_icons = [icon for icon in icons if icon[0] in WIDGET_ICONS and not icon[1]]
    for name, _, paths in widget_icons:
        mirrored = ' android:autoMirrored="true"' if name in AUTO_MIRRORED else ""
        body = "\n".join(f'        <path android:fillColor="#FF000000" android:pathData="{path}" />' for path in paths)
        (DRAWABLES / f"ic_widget_{name}.xml").write_text(
            "<!-- Generated by scripts/gen-icons.py from Material Symbols Rounded (Apache License 2.0). -->\n"
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="24dp"\n    android:height="24dp"\n'
            f'    android:viewportWidth="960"\n    android:viewportHeight="960"{mirrored}>\n'
            '    <group android:translateY="960">\n'
            f"{body}\n"
            "    </group>\n</vector>\n"
        )
    print(f"Wrote {len(widget_icons)} widget drawables to {DRAWABLES.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
