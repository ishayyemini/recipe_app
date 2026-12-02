"""Builds app/src/main/assets/usda_foods.tsv from USDA FoodData Central (public domain, CC0).

Uses two downloads from https://fdc.nal.usda.gov/download-datasets (CSV), unzipped:
  - SR Legacy (April 2018): generic foods, mostly raw ingredients
  - FNDDS / "Survey" (October 2024): foods as eaten, including mixed dishes

    python3 tools/build_usda_foods.py <SR Legacy folder> <FNDDS folder> app/src/main/assets/usda_foods.tsv

Output, one food per line, tab-separated:
    fdc_id, source (SR|FNDDS), five_a_day (F fruit/veg, D dried fruit, J juice, P pulses, N none),
    kcal/100 g, protein/100 g, fat/100 g, carbs/100 g, description, portions
where portions is "description=grams|description=grams" (e.g. "1 large=50|1 cup, chopped=243").
Plain text on purpose: the Android build silently un-gzips ".gz" assets and renames them, and the
APK compresses it anyway.

5 A Day follows the NHS rules (see FiveADay.kt): potatoes, yams, cassava and plantain don't count;
juice and pulses are their own kinds because they're capped at one portion a day.
"""
import csv
import sys
from collections import defaultdict
from pathlib import Path

NUTRIENTS = {"1008": "kcal", "1003": "protein", "1004": "fat", "1005": "carbs"}
# FNDDS's food_nutrient.csv uses the old nutrient numbers instead.
FNDDS_NUTRIENTS = {"208": "kcal", "203": "protein", "204": "fat", "205": "carbs"}
MAX_PORTIONS = 6
NOT_COUNTED_STARTS = ("potato", "yam", "cassava", "plantain", "french fries", "hash brown", "tater")

# SR Legacy food groups.
SR_SKIPPED = {"3", "21", "24", "25", "26", "27"}  # baby, fast food, regional, restaurant, branded, QC
SR_FRUITS, SR_VEGETABLES, SR_LEGUMES = "9", "11", "16"
PULSE_STARTS = ("beans", "chickpeas", "lentils", "peas", "hummus", "soybeans, mature", "lima beans", "cowpeas", "split peas")

# FNDDS (WWEIA) categories, by description.
FNDDS_SKIPPED_WORDS = ("baby food", "infant formula", "human milk")
FNDDS_FRUIT = {"Apples", "Bananas", "Grapes", "Peaches and nectarines", "Strawberries", "Blueberries and other berries",
               "Citrus fruits", "Melons", "Other fruits and fruit salads", "Pears", "Pineapple", "Mango and papaya"}
FNDDS_VEG = {"Tomatoes", "Carrots", "Other red and orange vegetables", "Broccoli", "Spinach", "Lettuce and lettuce salads",
             "Other dark green vegetables", "String beans", "Cabbage", "Onions", "Corn", "Other starchy vegetables",
             "Other vegetables and combinations", "Fried vegetables", "Coleslaw, non-lettuce salads", "Vegetable dishes"}
FNDDS_DRIED = {"Dried fruits"}
FNDDS_JUICE = {"Citrus juice", "Apple juice", "Other fruit juice", "Vegetable juice"}
FNDDS_PULSES = {"Beans, peas, legumes", "Bean, pea, legume dishes"}


def sr_kind(category: str, description: str) -> str:
    d = description.lower()
    if category == SR_FRUITS:
        if "juice" in d or "nectar" in d:
            return "J"
        if d.startswith("plantain") or "syrup" in d:  # tinned in syrup doesn't count
            return "N"
        if "dried" in d or d.startswith(("raisins", "prunes", "dates")):
            return "D"
        return "F"
    if category == SR_VEGETABLES:
        if "juice" in d:
            return "J"
        if d.startswith(NOT_COUNTED_STARTS) and not d.startswith("sweet potato"):
            return "N"
        return "F"
    if category == SR_LEGUMES:
        return "P" if d.startswith(PULSE_STARTS) else "N"  # not tofu, peanuts, soy milk, miso...
    return "N"


def fndds_kind(category: str, description: str) -> str:
    d = description.lower()
    if d.startswith("hummus"):
        return "P"
    if category in FNDDS_JUICE:
        return "J"
    if category in FNDDS_DRIED:
        return "D"
    if category in FNDDS_PULSES:
        return "P"
    if category in FNDDS_FRUIT:
        return "N" if "syrup" in d else "F"
    if category in FNDDS_VEG:
        return "N" if d.startswith(NOT_COUNTED_STARTS) and not d.startswith("sweet potato") else "F"
    return "N"


def read(folder: Path, name: str):
    with open(folder / name, newline="", encoding="utf-8") as f:
        yield from csv.DictReader(f)


def nutrients(folder: Path, ids, codes: dict) -> dict:
    values = defaultdict(dict)
    for row in read(folder, "food_nutrient.csv"):
        name = codes.get(row["nutrient_id"])
        if name and row["fdc_id"] in ids:
            values[row["fdc_id"]][name] = float(row["amount"] or 0)
    return values


def portions(folder: Path, ids, fndds: bool) -> dict:
    units = {row["id"]: row["name"] for row in read(folder, "measure_unit.csv")}
    result = defaultdict(list)
    for row in read(folder, "food_portion.csv"):
        fdc_id = row["fdc_id"]
        grams = float(row["gram_weight"] or 0)
        if fdc_id not in ids or grams <= 0 or len(result[fdc_id]) >= MAX_PORTIONS:
            continue
        if fndds:
            label = row["portion_description"].strip()
            if not label or "not specified" in label.lower():
                continue
        else:
            unit = units.get(row["measure_unit_id"], "")
            amount = row["amount"]
            parts = [amount.rstrip("0").rstrip(".") if "." in amount else amount]
            if unit and unit != "undetermined":
                parts.append(unit)
            if row["modifier"]:
                parts.append(row["modifier"])
            label = " ".join(p for p in parts if p)
        label = label.replace("=", "-").replace("|", "/").replace("\t", " ")
        result[fdc_id].append(f"{label}={grams:g}")
    return result


def sr_foods(folder: Path) -> list:
    foods = {}
    for row in read(folder, "food.csv"):
        if row["food_category_id"] not in SR_SKIPPED:
            foods[row["fdc_id"]] = (row["description"].strip(), sr_kind(row["food_category_id"], row["description"]))
    return rows(folder, foods, "SR", fndds=False)


def fndds_foods(folder: Path) -> list:
    categories = {row["wweia_food_category"]: row["wweia_food_category_description"]
                  for row in read(folder, "wweia_food_category.csv")}
    foods = {}
    for row in read(folder, "food.csv"):
        description = row["description"].strip()
        if any(w in description.lower() for w in FNDDS_SKIPPED_WORDS):
            continue
        category = categories.get(row["food_category_id"], "")
        foods[row["fdc_id"]] = (description, fndds_kind(category, description))
    return rows(folder, foods, "FNDDS", fndds=True)


def rows(folder: Path, foods: dict, source: str, fndds: bool) -> list:
    ids = set(foods)
    values = nutrients(folder, ids, FNDDS_NUTRIENTS if fndds else NUTRIENTS)
    sizes = portions(folder, ids, fndds)
    out = []
    for fdc_id, (description, kind) in foods.items():
        v = values.get(fdc_id, {})
        if "kcal" not in v:
            continue  # no energy value: can't be used for planning
        out.append([
            fdc_id, source, kind,
            f"{v.get('kcal', 0):g}", f"{v.get('protein', 0):g}", f"{v.get('fat', 0):g}", f"{v.get('carbs', 0):g}",
            description.replace("\t", " "),
            "|".join(sizes.get(fdc_id, [])),
        ])
    return out


def main(sr: Path, fndds: Path, out: Path) -> None:
    all_rows = sr_foods(sr) + fndds_foods(fndds)
    all_rows.sort(key=lambda r: (r[7].lower(), r[1]))
    with open(out, "w", encoding="utf-8") as f:
        for r in all_rows:
            f.write("\t".join(r) + "\n")
    by_source = defaultdict(int)
    for r in all_rows:
        by_source[r[1]] += 1
    print(f"Wrote {len(all_rows)} foods ({dict(by_source)}) to {out}, {out.stat().st_size // 1024} KB")


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3]))
