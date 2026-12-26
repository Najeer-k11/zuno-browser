#!/usr/bin/env python3
"""Generates Zuno's app icon set from SVG path data (the design source of truth).

Style: 24x24 grid, 1.9px round-cap/round-join strokes — the same language as the
workspace icons in ZunoIcons.kt. Emits tools/icons/*.svg (design sources) and
app/src/main/java/com/zuno/browser/ui/AppIcons.kt (generated; do not edit by hand).
Directional glyphs are generated with autoMirror=true so Compose flips them in RTL,
matching Material's AutoMirrored variants.
Run: python3 tools/gen_app_icons.py
"""
import json
import math
import os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SVG_DIR = os.path.join(ROOT, "tools", "icons")
KT_PATH = os.path.join(ROOT, "app/src/main/java/com/zuno/browser/ui/AppIcons.kt")


def circle(cx, cy, r):
    return f"M{cx-r:g} {cy:g}A{r:g} {r:g} 0 1 0 {cx+r:g} {cy:g}A{r:g} {r:g} 0 1 0 {cx-r:g} {cy:g}Z"


def rr(x, y, w, h, r):
    return (
        f"M{x+r:g} {y:g}H{x+w-r:g}A{r:g} {r:g} 0 0 1 {x+w:g} {y+r:g}"
        f"V{y+h-r:g}A{r:g} {r:g} 0 0 1 {x+w-r:g} {y+h:g}H{x+r:g}"
        f"A{r:g} {r:g} 0 0 1 {x:g} {y+h-r:g}V{y+r:g}A{r:g} {r:g} 0 0 1 {x+r:g} {y:g}Z"
    )


def gear(cx, cy, ro, ri, teeth=8):
    """Gear outline: `teeth` flat-topped, slightly tapered teeth between radii ri and ro."""
    step = 2 * math.pi / teeth
    pts = []
    for i in range(teeth):
        a = i * step - math.pi / 2
        for frac, r in ((-0.26, ri), (-0.15, ro), (0.15, ro), (0.26, ri)):
            pts.append((cx + r * math.cos(a + frac * step), cy + r * math.sin(a + frac * step)))
    return "M" + "L".join(f"{x:.2f} {y:.2f}" for x, y in pts) + "Z"


def arc_globe(cx, cy, r, a0, a1):
    """Circle arc from angle a0 to a1 (degrees, clockwise, y-down), the long way round."""
    x0, y0 = cx + r * math.cos(math.radians(a0)), cy + r * math.sin(math.radians(a0))
    x1, y1 = cx + r * math.cos(math.radians(a1)), cy + r * math.sin(math.radians(a1))
    return f"M{x0:.2f} {y0:.2f}A{r:g} {r:g} 0 1 1 {x1:.2f} {y1:.2f}"


def dot(x, y):
    return f"M{x:g} {y:g}H{x+0.1:g}"


SHIELD = "M12 3L20 5.5V11C20 16.5 16.8 19.8 12 21C7.2 19.8 4 16.5 4 11V5.5Z"
DOC = "M7 3H13.5L17 6.5V20A1 1 0 0 1 16 21H7A1 1 0 0 1 6 20V4A1 1 0 0 1 7 3Z M13.5 3V6.5H17"
GLOBE = circle(12, 12, 8.5) + " M3.5 12H20.5 M12 3.5C14.5 6.2 14.5 17.8 12 20.5C9.5 17.8 9.5 6.2 12 3.5"
STAR = "M12 3L14.6 9L21 9.5L16 13.8L17.6 20.5L12 17L6.4 20.5L8 13.8L3 9.5L9.4 9Z"
EYE = "M2.5 12C5 7.5 8.5 5.5 12 5.5S19 7.5 21.5 12C19 16.5 15.5 18.5 12 18.5S5 16.5 2.5 12Z"

BADGE_GLOBE = (arc_globe(10.5, 10.5, 7.5, 80, 10) + " M3 10.5H17.5"
               " M10.5 3C12.7 5.4 12.7 15.6 10.5 18C8.3 15.6 8.3 5.4 10.5 3")
BADGE_LOCK = rr(14.6, 16, 6.4, 5, 1.2)

# Directional glyphs: generated with autoMirror=true (flipped by Compose in RTL).
AUTO_MIRRORED = {
    "ArrowBack", "ArrowForward", "Undo", "OpenInNew", "ChevronRight",
    "NorthWest", "DriveFileMove", "InsertDriveFile", "HelpOutline",
}

# name -> SVG path data (stroke style, 24x24 grid)
ICONS = {
    "Add": "M12 5V19 M5 12H19",
    "Android": rr(7, 8, 10, 11, 2) + " M9.5 8V4.8 M14.5 8V4.8 " + dot(10, 13) + " " + dot(14, 13)
        + " M4.5 11.5V15.5 M19.5 11.5V15.5 M10 19V21 M14 19V21",
    "ArrowBack": "M20 12H4.5 M10 6L4.2 12L10 18",
    "ArrowForward": "M4 12H19.5 M14 6L19.8 12L14 18",
    "Audiotrack": "M9 18.5V6L19 4V16.5 M9 18.5A3 3 0 1 1 3.2 18.5A3 3 0 1 1 9 18.5Z M19 16.5A3 3 0 1 1 13.2 16.5A3 3 0 1 1 19 16.5Z",
    "Badge": rr(3, 6, 18, 12, 2) + " " + circle(8, 11.5, 1.9) + " M5.6 17.2C6.4 15.8 7.1 15.1 8 15.1C8.9 15.1 9.6 15.8 10.4 17.2 M13.2 10.2H18.2 M13.2 13.4H17.2",
    "Block": circle(12, 12, 8.5) + " M6.2 6.2L17.8 17.8",
    "Bookmark": "M7 3.5H17V20L12 16.2L7 20Z",
    "BrightnessAuto": circle(8.5, 9.5, 2.6) + " M8.5 3.5V4.6 M8.5 14.4V15.5 M2.5 9.5H3.6 M13.4 9.5H14.5 M4.3 5.3L5 6 M12 13L12.7 13.7 M12.7 5.3L12 6 M5 13L4.3 13.7"
        + " M14.5 20.5L17.75 12L21 20.5 M15.7 17.4H19.8",
    "CalendarMonth": rr(4, 6, 16, 14.5, 2) + " M4 10.5H20 M8.5 4V7.5 M15.5 4V7.5 "
        + dot(8, 14) + " " + dot(12, 14) + " " + dot(16, 14) + " " + dot(8, 17.5) + " " + dot(12, 17.5),
    "Check": "M4.5 12.5L9.8 17.5L19.5 6.5",
    "ChevronRight": "M9 4.5L16 12L9 19.5",
    "Close": "M6 6L18 18 M18 6L6 18",
    "Code": "M8 7L3 12L8 17 M16 7L21 12L16 17 M14 4L10 20",
    "ContentCopy": rr(3.5, 7.5, 12.5, 13, 2) + " M9 7.5V6A2 2 0 0 1 11 4H18.5A2 2 0 0 1 20.5 6V16.5A2 2 0 0 1 18.5 18.5H16",
    "Contrast": circle(12, 12, 8.5) + " M12 3.5A8.5 8.5 0 0 1 12 20.5Z",
    "Cookie": "M20.5 12A8.5 8.5 0 1 1 12 3.5A5.2 5.2 0 0 0 17.2 8.7A5.2 5.2 0 0 0 20.5 12Z "
        + dot(8.5, 10) + " " + dot(13, 14.5) + " " + dot(8, 16),
    "DarkMode": "M20 14.5A8 8 0 1 1 9.5 4A6.5 6.5 0 0 0 20 14.5Z",
    "DateRange": rr(4, 6, 16, 14.5, 2) + " M4 10.5H20 M8.5 4V7.5 M15.5 4V7.5 M9.3 16L11.2 17.9L14.8 14.2",
    "Delete": "M4.5 6.5H19.5 M9.5 6.5V5A1.5 1.5 0 0 1 11 3.5H13A1.5 1.5 0 0 1 14.5 5V6.5 M6.8 6.5L7.6 19.5A1.5 1.5 0 0 0 9.1 21H14.9A1.5 1.5 0 0 0 16.4 19.5L17.2 6.5 M10 10.5V16 M14 10.5V16",
    "DeleteSweep": "M3.5 6.5H13 M6 6.5V5A1.3 1.3 0 0 1 7.3 3.7H9.7A1.3 1.3 0 0 1 11 5V6.5 M5 6.5L5.8 19.5A1.3 1.3 0 0 0 7.1 20.8H9.9A1.3 1.3 0 0 0 11.2 19.5L12 6.5 M15.5 7.5H20.5 M16 12H21 M15.5 16.5H20",
    "Description": DOC + " M9 12H14.5 M9 15.5H14.5 M9 8.5H11.5",
    "DesktopWindows": rr(3, 4.5, 18, 12.5, 1.8) + " M9 20.5H15 M12 17V20.5",
    "Download": "M12 3.5V14.5 M7 10L12 15L17 10 M4.5 15V18.5A1.8 1.8 0 0 0 6.3 20.3H17.7A1.8 1.8 0 0 0 19.5 18.5V15",
    "DriveFileMove": "M3.5 7A1.5 1.5 0 0 1 5 5.5H10L12 8H19A1.5 1.5 0 0 1 20.5 9.5V18A1.5 1.5 0 0 1 19 19.5H5A1.5 1.5 0 0 1 3.5 18Z M13.8 12.8H18.8 M16.3 10.3L18.8 12.8L16.3 15.3",
    "Edit": "M4.5 19.5L5.3 15L16.3 4A2.2 2.2 0 0 1 19.4 7.1L8.4 18.1Z M14.3 6L18 9.7",
    "EditNote": "M4 6H14 M4 10H14 M4 14H9 M12.5 20.5L13.1 17.4L18.6 11.9A1.6 1.6 0 0 1 20.9 14.2L15.4 19.7Z",
    "ErrorOutline": circle(12, 12, 8.5) + " M12 7.8V13.5 " + dot(12, 16.6),
    "ExpandLess": "M5 15.5L12 8.5L19 15.5",
    "ExpandMore": "M5 8.5L12 15.5L19 8.5",
    "Extension": "M5.5 4H9.7A2.35 2.35 0 1 1 14.3 4H18.5A1.8 1.8 0 0 1 20.3 5.8V9.8A2.35 2.35 0 0 0 20.3 14.5V18.2A1.8 1.8 0 0 1 18.5 20H5.5A1.8 1.8 0 0 1 3.7 18.2V5.8A1.8 1.8 0 0 1 5.5 4Z",
    "FileCopy": "M10.5 3.5H16L19 6.5V17 M6 7H12L15 10V20A1.5 1.5 0 0 1 13.5 21.5H6A1.5 1.5 0 0 1 4.5 20V8.5A1.5 1.5 0 0 1 6 7Z M12 7V10H15",
    "FindInPage": DOC + " " + circle(15, 16, 3.2) + " M17.3 18.3L19.8 20.8",
    "Fingerprint": "M5.6 13V11A6.4 6.4 0 0 1 17.2 7.2 M18.3 10.4C18.4 11.2 18.4 12.3 18.4 13.5 M5.8 16.2C6.1 17.6 6.6 18.8 7.3 19.8"
        " M9.6 19.9C8.9 18.2 8.6 16.3 8.6 14V11A3.4 3.4 0 0 1 15.4 11V14 M15.3 17C15.1 18.2 14.8 19.3 14.4 20.3"
        " M12 11V14.3C12 16.8 12.5 18.8 13.1 20.4",
    "FolderOpen": "M3.5 17.5V6.5A1.5 1.5 0 0 1 5 5H9.3L11.3 7.5H17.5A1.5 1.5 0 0 1 19 9V10.5"
        " M3.5 17.5L6.1 11.5A1.6 1.6 0 0 1 7.6 10.5H20.2A1 1 0 0 1 21.1 11.9L18.7 18.4A1.6 1.6 0 0 1 17.2 19.5H5.1A1.6 1.6 0 0 1 3.5 17.5Z",
    "FolderZip": "M3.5 7A1.5 1.5 0 0 1 5 5.5H10L12 8H19A1.5 1.5 0 0 1 20.5 9.5V18A1.5 1.5 0 0 1 19 19.5H5A1.5 1.5 0 0 1 3.5 18Z " + rr(11, 9, 2, 3, 0.8) + " M12 12V19 M11 13.8H13 M11 16.2H13 M11 18.4H13",
    "Headphones": "M4.6 16V11.5A7.4 7.4 0 0 1 19.4 11.5V16 " + rr(2.8, 13.5, 4.6, 6.8, 1.8) + " " + rr(16.6, 13.5, 4.6, 6.8, 1.8),
    "HelpOutline": circle(12, 12, 8.5) + " M9.7 9.4A2.4 2.4 0 1 1 12 14.3V15.2 " + dot(12, 17.3),
    "History": "M3.5 12A8.5 8.5 0 1 0 12 3.5A9.2 9.2 0 0 0 5.6 6.2L3.5 8.3 M3.5 3.8V8.3H8 M12 7.8V12.2L15 13.9",
    "Home": "M3.5 11L12 3.5L20.5 11 M5.5 9.5V19.5A1 1 0 0 0 6.5 20.5H17.5A1 1 0 0 0 18.5 19.5V9.5 M10 20.5V14H14V20.5",
    "Http": BADGE_GLOBE + " " + BADGE_LOCK + " M15.4 16V13.4A1.5 1.5 0 0 1 18.4 13.4",
    "Https": BADGE_GLOBE + " " + BADGE_LOCK + " M16.3 16V14.6A1.5 1.5 0 0 1 19.3 14.6V16",
    "Image": rr(3.5, 5, 17, 14, 1.8) + " M3.8 16.5L9 11L13 15L15.8 12.2L20.2 16.5 " + dot(8, 9),
    "ImageSearch": rr(3.5, 5, 13.5, 12, 1.8) + " M3.8 14.8L8.2 10.3L11.5 13.6L13.8 11.3 " + circle(17, 17, 3.2) + " M19.3 19.3L21.3 21.3",
    "Info": circle(12, 12, 8.5) + " M12 11.3V16.5 " + dot(12, 8),
    "InsertDriveFile": DOC,
    "Language": GLOBE,
    "Layers": "M12 3.5L21 8L12 12.5L3 8Z M3 12.8L12 17.3L21 12.8 M3 17.3L12 21.8L21 17.3",
    "Lightbulb": "M9 18H15 M10 21H14 M12 3A6 6 0 0 0 8 13.5C9 14.5 9 15.5 9 16H15C15 15.5 15 14.5 16 13.5A6 6 0 0 0 12 3Z",
    "LightMode": circle(12, 12, 4) + " M12 2.8V5.2 M12 18.8V21.2 M2.8 12H5.2 M18.8 12H21.2 M5.4 5.4L7.1 7.1 M16.9 16.9L18.6 18.6 M18.6 5.4L16.9 7.1 M7.1 16.9L5.4 18.6",
    "LocationOn": "M12 21S5.8 14.9 5.8 10.4A6.2 6.2 0 0 1 12 4.2A6.2 6.2 0 0 1 18.2 10.4C18.2 14.9 12 21 12 21Z " + circle(12, 10.4, 2.3),
    "Lock": rr(5.5, 10.5, 13, 9.5, 1.8) + " M9 10.5V8A3 3 0 0 1 15 8V10.5 M12 14V17",
    "LockOpen": rr(5.5, 10.5, 13, 9.5, 1.8) + " M9 10.5V8A3 3 0 0 1 15 8 M12 14V17",
    "MenuBook": "M4 5C7 4 10 4 12 6C14 4 17 4 20 5V19C17 18 14 18 12 20C10 18 7 18 4 19Z M12 6V20",
    "Mic": rr(9.3, 3.5, 5.4, 10, 2.7) + " M5.5 10.8A6.5 6.5 0 0 0 18.5 10.8 M12 17.3V20.8 M8.5 20.8H15.5",
    "MoreHoriz": circle(5.5, 12, 1.05) + " " + circle(12, 12, 1.05) + " " + circle(18.5, 12, 1.05),
    "Movie": "M3.5 5H20.5V19H3.5Z M7.5 5V19 M16.5 5V19 M3.5 9.5H7.5 M3.5 14.5H7.5 M16.5 9.5H20.5 M16.5 14.5H20.5",
    "MusicNote": "M9 18.5V6L19 4V16.5 M9 18.5A3 3 0 1 1 3.2 18.5A3 3 0 1 1 9 18.5Z M19 16.5A3 3 0 1 1 13.2 16.5A3 3 0 1 1 19 16.5Z",
    "NorthWest": "M17.5 17.5L6.5 6.5 M6.5 15.5V6.5H15.5",
    "Notifications": "M12 3.5A5.5 5.5 0 0 1 17.5 9C17.5 12 18.8 13.4 19.5 14.5H4.5C5.2 13.4 6.5 12 6.5 9A5.5 5.5 0 0 1 12 3.5Z M4.5 14.5H19.5 M10 18.2A2.1 2.1 0 0 0 14 18.2",
    "OpenInNew": "M13.5 4H19.5V10 M19.5 4L10.5 13 M18.5 13.5V18.5A1.5 1.5 0 0 1 17 20H5.5A1.5 1.5 0 0 1 4 18.5V6.5A1.5 1.5 0 0 1 5.5 5H10.5",
    "Palette": "M12 3A9 9 0 1 0 12 21C13.5 21 14 20 14 19C14 17.5 15 17 16.5 17H18A3 3 0 0 0 21 14C21 8 17 3 12 3Z " + circle(7.6, 11, 1) + " " + circle(11.5, 7.5, 1) + " " + circle(16, 10, 1),
    "Password": circle(7.8, 12, 3.6) + " M11.2 12H20.5 M16.8 12V15.2 M20.5 12V14.6",
    "Pause": "M8.5 5V19 M15.5 5V19",
    "PhotoCamera": rr(3.5, 8, 17, 11.5, 2) + " M8.8 8L10.2 5.3H13.8L15.2 8 " + circle(12, 13.8, 3.4) + " " + dot(17.3, 10.8),
    "PictureAsPdf": DOC + " M10 18.5V11.5H12.6A2.1 2.1 0 0 1 12.6 15.7H10",
    "Print": "M7 3.5H17V9H7Z M5.5 9H18.5A1.5 1.5 0 0 1 20 10.5V16.5H4V10.5A1.5 1.5 0 0 1 5.5 9Z M7.5 14H16.5V20.5H7.5Z " + dot(17.4, 11.8),
    "PrivacyTip": SHIELD + " M12 11.2V15.5 " + dot(12, 8.3),
    "PushPin": "M8.5 3.5H15.5 M10 3.5V9L7 13H17L14 9V3.5 M12 13V20.5",
    "QrCodeScanner": "M3.5 8V5.5A2 2 0 0 1 5.5 3.5H8 M16 3.5H18.5A2 2 0 0 1 20.5 5.5V8 M20.5 16V18.5A2 2 0 0 1 18.5 20.5H16 M8 20.5H5.5A2 2 0 0 1 3.5 18.5V16 "
        + rr(7.5, 7.5, 3.4, 3.4, 0.8) + " " + rr(13.1, 7.5, 3.4, 3.4, 0.8) + " " + rr(7.5, 13.1, 3.4, 3.4, 0.8) + " " + dot(14.8, 14.8),
    "Refresh": "M20.5 12A8.5 8.5 0 1 1 12 3.5A9.2 9.2 0 0 1 18.4 6.2L20.5 8.3 M20.5 3.8V8.3H16",
    "Replay": "M3.5 12A8.5 8.5 0 1 0 12 3.5A9.2 9.2 0 0 0 5.6 6.2L3.5 8.3 M3.5 3.8V8.3H8",
    "ReportProblem": "M12 4L21.3 19.5H2.7Z M12 9.8V14.3 " + dot(12, 17.1),
    "Search": circle(10.8, 10.8, 6.2) + " M15.4 15.4L20.2 20.2",
    "Settings": gear(12, 12, 9, 6.6) + " " + circle(12, 12, 2.8),
    "Share": circle(17.8, 5.2, 2.5) + " " + circle(6.2, 12, 2.5) + " " + circle(17.8, 18.8, 2.5) + " M8.4 10.9L15.7 6.4 M8.4 13.1L15.7 17.6",
    "Shield": SHIELD,
    "ShieldCheck": SHIELD + " M8.7 11.7L11 14L15.6 9.2",
    "ShieldKey": SHIELD + " " + circle(12, 11.3, 2) + " M12 13.3V15.6",
    "Splitscreen": rr(3.5, 4.5, 17, 15, 1.8) + " M12 4.5V19.5",
    "Star": STAR,
    "Stop": rr(6, 6, 12, 12, 2),
    "Storage": "M12 3.8A7.5 2.3 0 1 0 12 8.4A7.5 2.3 0 1 0 12 3.8Z M4.5 6.1V17.9A7.5 2.3 0 0 0 19.5 17.9V6.1 M4.5 12A7.5 2.3 0 0 0 19.5 12",
    "Swipe": "M4 8.5H17 M13.5 5L17 8.5L13.5 12 M20 15.5H7 M10.5 12L7 15.5L10.5 19",
    "TextFields": "M4 5.5H14.5 M9.2 5.5V19 M16.8 10H20.5 M18.6 10V17.8",
    "Translate": "M3.5 5.5H12.5 M8 3.5V5.5 M5.5 5.5C6.5 9 8.5 11.5 11.5 13 M10.5 5.5C9.8 9 7.8 11.8 4.5 13.8"
        " M12.5 20.5L16.5 11L20.5 20.5 M14 17H19",
    "UnfoldLess": "M7.5 4.5L12 9L16.5 4.5 M7.5 19.5L12 15L16.5 19.5",
    "Undo": "M9 6.8L4 11.8L9 16.8 M4 11.8H13.5A5.5 5.5 0 0 1 19 17.3V19.5",
    "Upload": "M12 14.5V3.5 M7 8L12 3.5L17 8 M4.5 15V18.5A1.8 1.8 0 0 0 6.3 20.3H17.7A1.8 1.8 0 0 0 19.5 18.5V15",
    "Visibility": EYE + " " + circle(12, 12, 3),
    "VisibilityOff": EYE + " M4 4L20 20",
    "Warning": "M12 4L21.3 19.5H2.7Z M12 9.8V14.3 " + dot(12, 17.1),
}

# name -> (filled path data, fill rule) for solid-state variants
FILLED = {
    "StarFilled": (STAR, "NonZero"),
    "SplitscreenFilled": ("M3.5 6.3A1.8 1.8 0 0 1 5.3 4.5H18.7A1.8 1.8 0 0 1 20.5 6.3V17.7A1.8 1.8 0 0 1 18.7 19.5H5.3A1.8 1.8 0 0 1 3.5 17.7Z M11.1 4.5H12.9V19.5H11.1Z", "EvenOdd"),
}


def kebab(name):
    out = []
    for i, ch in enumerate(name):
        if ch.isupper() and i:
            out.append("-")
        out.append(ch.lower())
    return "".join(out)


def main():
    os.makedirs(SVG_DIR, exist_ok=True)
    for name, d in sorted(ICONS.items()):
        svg = (
            '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" '
            'stroke="currentColor" stroke-width="1.9" stroke-linecap="round" '
            f'stroke-linejoin="round"><path d="{d}"/></svg>\n'
        )
        with open(os.path.join(SVG_DIR, kebab(name) + ".svg"), "w") as f:
            f.write(svg)
    for name, (d, rule) in sorted(FILLED.items()):
        svg = (
            '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="currentColor">'
            f'<path fill-rule="{rule.lower()}" d="{d}"/></svg>\n'
        )
        with open(os.path.join(SVG_DIR, kebab(name) + ".svg"), "w") as f:
            f.write(svg)

    lines = [
        "package com.zuno.browser.ui",
        "",
        "import androidx.compose.ui.graphics.Color",
        "import androidx.compose.ui.graphics.PathFillType",
        "import androidx.compose.ui.graphics.SolidColor",
        "import androidx.compose.ui.graphics.StrokeCap",
        "import androidx.compose.ui.graphics.StrokeJoin",
        "import androidx.compose.ui.graphics.vector.ImageVector",
        "import androidx.compose.ui.graphics.vector.addPathNodes",
        "import androidx.compose.ui.unit.dp",
        "",
        "/**",
        " * Zuno's app icon set: hand-authored SVG path data on a 24dp grid (the SVG files in",
        " * tools/icons are the design sources), drawn as round-capped 1.9dp strokes to match the workspace icons",
        " * in [ZunoIcons]. Directional glyphs use autoMirror so they flip in RTL like Material's",
        " * AutoMirrored variants. Generated by tools/gen_app_icons.py — edit paths there and re-run.",
        " */",
        "object AppIcons {",
        "    private fun stroke(name: String, d: String, mirror: Boolean = false): ImageVector =",
        "        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = mirror).apply {",
        "            addPath(",
        "                pathData = addPathNodes(d),",
        "                fill = null,",
        "                stroke = SolidColor(Color.Black),",
        "                strokeLineWidth = 1.9f,",
        "                strokeLineCap = StrokeCap.Round,",
        "                strokeLineJoin = StrokeJoin.Round,",
        "            )",
        "        }.build()",
        "",
        "    private fun filled(name: String, d: String, evenOdd: Boolean = false): ImageVector =",
        "        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {",
        "            addPath(",
        "                pathData = addPathNodes(d),",
        "                fill = SolidColor(Color.Black),",
        "                pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,",
        "            )",
        "        }.build()",
        "",
    ]
    for name, d in sorted(ICONS.items()):
        mirror = ", true" if name in AUTO_MIRRORED else ""
        lines.append(f'    val {name}: ImageVector by lazy {{ stroke("{name}", {json.dumps(d)}{mirror}) }}')
    for name, (d, rule) in sorted(FILLED.items()):
        eo = "true" if rule == "EvenOdd" else "false"
        lines.append(f'    val {name}: ImageVector by lazy {{ filled("{name}", {json.dumps(d)}, {eo}) }}')
    lines.append("}")
    with open(KT_PATH, "w") as f:
        f.write("\n".join(lines) + "\n")
    print(f"icons: {len(ICONS)} stroke + {len(FILLED)} filled -> {KT_PATH}")


if __name__ == "__main__":
    main()