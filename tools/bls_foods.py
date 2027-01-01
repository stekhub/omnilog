"""Builds app/src/main/assets/foods/bls_4_0.tsv from the official BLS 4.0 spreadsheet.

Source: Max Rubner-Institut (2025): Bundeslebensmittelschluessel (BLS), Version 4.0, CC BY 4.0, https://blsdb.de/download
Usage:  python tools/bls_foods.py BLS_4_0_Daten_2025_DE.xlsx
"""
import re
import sys
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

NS = "{http://schemas.openxmlformats.org/spreadsheetml/2006/main}"
TARGET = Path(__file__).parent.parent / "app/src/main/assets/foods/bls_4_0.tsv"
COLUMNS = ["BLS Code", "Lebensmittelbezeichnung", "Food name", "ENERCC ", "PROT625 ", "CHO ", "FAT "]


def rows(path):
    with zipfile.ZipFile(path) as book:
        strings = [
            "".join(t.text or "" for t in item.iter(NS + "t"))
            for item in ET.fromstring(book.read("xl/sharedStrings.xml")).iter(NS + "si")
        ]
        for _, element in ET.iterparse(book.open("xl/worksheets/sheet1.xml")):
            if element.tag != NS + "row":
                continue
            row = {}
            for cell in element:
                value = cell.find(NS + "v")
                if value is not None:
                    column = re.match("[A-Z]+", cell.get("r"))[0]
                    row[column] = strings[int(value.text)] if cell.get("t") == "s" else value.text
            element.clear()
            yield row


def number(text):
    """Traces and values below the detection limit count as 0. None if there is no value, which is not the same as 0."""
    if text is None or text == "-":
        return None
    if text == "TR" or text.startswith("<LO"):
        return "0"
    return f"{float(text):.2f}".rstrip("0").rstrip(".")


table = rows(sys.argv[1])
header = next(table)
# The first match is the value. The columns after it hold where the value comes from.
keys = [next(key for key, title in header.items() if title.startswith(name)) for name in COLUMNS]
lines, skipped = [], []
for row in table:
    code, german, english = (" ".join(row[key].split()) for key in keys[:3])
    values = [number(row.get(key)) for key in keys[3:]]
    if None in values:
        skipped.append(german)
    else:
        lines.append("\t".join([code, german, english, *values]))
TARGET.write_text(
    "# Max Rubner-Institut (2025): Bundeslebensmittelschlüssel (BLS), Version 4.0. https://blsdb.de\n"
    "# Licence: CC BY 4.0, https://creativecommons.org/licenses/by/4.0/. Changed: reduced to names, kcal, protein,\n"
    "# carbohydrates and fat per 100 g, rounded to two decimals. Built with tools/bls_foods.py.\n" + "\n".join(lines) + "\n",
    encoding="utf-8", newline="\n",
)
print(len(lines), "foods written, skipped for missing values:", skipped)
