"""Verify each demo is named, populated and reachable exactly once in the category browser."""
import re
from pathlib import Path
from xml.etree import ElementTree

root = Path("app/src/main")
src = root / "java/dev/island"
enum = (src / "Samples.java").read_text().split("enum Kind {")[1].split("}")[0]
kinds = re.findall(r"\b[A-Z_]+\b", enum)
catalogue = (src / "SettingsActivity.java").read_text().split("Samples.Kind[][] pages = {")[1].split("};")[0]
assert sorted(re.findall(r"Samples.Kind\.([A-Z_]+)", catalogue)) == sorted(kinds)
arrays = ElementTree.parse(root / "res/values/samples.xml")
for name in ("preview_names", "sample_titles", "sample_bodies"):
    items = arrays.findall(f"string-array[@name='{name}']/item")
    assert len(items) == len(kinds), name
    if name != "sample_bodies":
        assert all(item.text for item in items)
assert catalogue.count("{") == len(arrays.findall("string-array[@name='studio_groups']/item"))
print(len(kinds), "simulated activities indexed")
