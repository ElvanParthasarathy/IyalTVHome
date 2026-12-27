import pathlib
import re
import sys
import unittest
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parent.parent
JAVA_DIR = ROOT / "launcher/app/src/main/java/com/iyal/tv/launcher"
EN_XML = ROOT / "launcher/app/src/main/res/values/strings.xml"
TA_XML = ROOT / "launcher/app/src/main/res/values-ta/strings.xml"
TA_LATN_XML = ROOT / "launcher/app/src/main/res/values-b+ta+Latn/strings.xml"
LOCALES_CFG = ROOT / "launcher/app/src/main/res/xml/locales_config.xml"

TAMIL_RE = re.compile(r"[\u0B80-\u0BFF]")
GRANTHA_RE = re.compile(r"[ஜஷஸஹஶ]")
FORMAT_RE = re.compile(r"%(?:\d+\$)?(?:\.\d+)?[sdf]")
COMMENT_BLOCK_RE = re.compile(r"/\*.*?\*/", re.S)

# Proper nouns explicitly permitted to contain Grantha letters.
GRANTHA_ALLOWLIST = {"festival_dussehra_greeting"}

# Keys rendered in narrow pills, nav tooltips, or 104dp avatar captions.
SHORT_KEY_LIMITS = {
    "profile_add": 16,
    "manage_accounts": 18,
    "nav_home": 12,
    "nav_more_apps": 16,
    "nav_recent": 16,
    "nav_network": 14,
    "nav_bluetooth": 14,
    "settings_special_access": 18,
    "options_header": 16,
    "tile_open": 10,
    "tile_move": 12,
    "tile_uninstall": 12,
}


def load_strings(path: pathlib.Path) -> dict[str, str]:
    root = ET.parse(path).getroot()
    out: dict[str, str] = {}
    for child in root:
        if child.tag == "string":
            out[child.attrib["name"]] = child.text or ""
    return out


class TamilLocalizationTest(unittest.TestCase):
    def test_no_hardcoded_tamil_in_java(self):
        offenders: list[str] = []
        for path in sorted(JAVA_DIR.glob("*.java")):
            text = COMMENT_BLOCK_RE.sub("", path.read_text(encoding="utf-8"))
            for idx, line in enumerate(text.splitlines(), 1):
                code = line.split("//", 1)[0]
                if TAMIL_RE.search(code):
                    offenders.append(f"{path.name}:{idx}: {code.strip()}")
        self.assertEqual(offenders, [], "Hardcoded Tamil found in Java:\n" + "\n".join(offenders))

    def test_values_ta_grantha_allowlist_only(self):
        ta = load_strings(TA_XML)
        bad = [f"{k}={v}" for k, v in ta.items() if k not in GRANTHA_ALLOWLIST and GRANTHA_RE.search(v)]
        self.assertEqual(bad, [], "Disallowed Grantha letters in values-ta/strings.xml:\n" + "\n".join(bad))

    def test_placeholders_match_across_en_ta_and_ta_latn(self):
        en = load_strings(EN_XML)
        ta = load_strings(TA_XML)
        latn = load_strings(TA_LATN_XML)
        for key, ta_val in ta.items():
            self.assertIn(key, en, f"Extra key in values-ta not in values: {key}")
            self.assertIn(key, latn, f"Missing key in values-b+ta+Latn: {key}")
            self.assertEqual(
                sorted(FORMAT_RE.findall(en[key])),
                sorted(FORMAT_RE.findall(ta_val)),
                f"Placeholder mismatch in values-ta for {key}",
            )
            self.assertEqual(
                sorted(FORMAT_RE.findall(ta_val)),
                sorted(FORMAT_RE.findall(latn[key])),
                f"Placeholder mismatch in values-b+ta+Latn for {key}",
            )

    def test_short_ui_keys_stay_concise(self):
        ta = load_strings(TA_XML)
        too_long = [
            f"{k} ({len(ta[k])} > {limit}): {ta[k]}"
            for k, limit in SHORT_KEY_LIMITS.items()
            if k in ta and len(ta[k]) > limit
        ]
        self.assertEqual(too_long, [], "UI-tight Tamil keys too long:\n" + "\n".join(too_long))

    def test_ta_latn_is_in_sync_and_pure_latin(self):
        sys.path.insert(0, str(ROOT / "tools"))
        import gen_ta_latn

        expected = gen_ta_latn.render_xml(TA_XML)
        actual = TA_LATN_XML.read_text(encoding="utf-8")
        self.assertEqual(actual, expected, "values-b+ta+Latn/strings.xml drifted; re-run tools/gen_ta_latn.py")
        self.assertIsNone(TAMIL_RE.search(actual), "Tamil script leaked into values-b+ta+Latn/strings.xml")

    def test_locales_config_declares_ta_latn(self):
        cfg = LOCALES_CFG.read_text(encoding="utf-8")
        self.assertIn('android:name="ta"', cfg)
        self.assertIn('android:name="ta-Latn"', cfg)


if __name__ == "__main__":
    unittest.main()
