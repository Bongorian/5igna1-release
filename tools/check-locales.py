"""Check native translations without requiring Android or third-party packages."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

res = Path(__file__).resolve().parents[1] / "app/src/main/res"
translations = {}
for directory in ("values", "values-ja", "values-zh"):
    entries = ET.parse(res / directory / "strings.xml").getroot()
    strings = {entry.attrib["name"]: entry.text or "" for entry in entries}
    assert len(entries) == len(strings), f"Duplicate keys in {directory}"
    assert all(value.strip('"').strip() for value in strings.values()), directory
    translations[directory] = strings

base = translations["values"]
# These resources use simple Java Formatter conversions, with no space flag.
placeholder = re.compile(r"%(?:\d+\$)?[-#+0,(]*\d*(?:\.\d+)?[a-zA-Z%]")
for directory, strings in translations.items():
    assert strings.keys() == base.keys(), f"Missing or extra keys in {directory}"
    for key, value in strings.items():
        assert placeholder.findall(value) == placeholder.findall(base[key]), (directory, key)

# Check the exact lookup order used by the app, including CLEAN at index zero.
presentation = res.parent / "kotlin/com/bongorian/signa1/FaultPresentation.kt"
descriptions = re.findall(r'R\.string\.(fault_description_\d+)', presentation.read_text())
assert descriptions == [f"fault_description_{i}" for i in range(17)]
assert all(key in base for key in descriptions)
print(f"PASS: {len(base)} translated strings, matching format placeholders and effect descriptions")

# Dynamic fault-control labels must exist in every language.
controls = res.parent / "kotlin/com/bongorian/signa1/Effects.kt"
keys = re.findall(r'c\(\s*"([^"\n]+)"', controls.read_text())
assert keys, "No Kotlin fault controls found"
for key in keys:
    assert "fault_control_" + key in base, key
