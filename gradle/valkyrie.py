"""Build an optional Mythic Origins Valkyrie override from a local addon jar."""
import argparse
import json
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parents[1]
SLAM = "data/mythic/origins/powers/valkyrie_slam.json"
WINGS = "data/mythic/origins/powers/winged_flight.json"


def build(jar: Path, fixtures: bool) -> Path:
    with ZipFile(jar) as archive:
        original = archive.read(SLAM)
        wings = archive.read(WINGS)
    slam = json.loads(original)
    if (slam.get("type") != "neoorigins:active_ability"
            or slam.get("key") != "key.jump"
            or slam.get("condition") != {"type": "neoorigins:on_ground", "inverted": True}
            or json.loads(wings).get("type") != "neoorigins:flight"):
        raise ValueError("Unrecognized Valkyrie powers. Check the addon's own flight requirements.")
    slam["condition"] = {
        "type": "neoorigins:and",
        "conditions": [
            slam["condition"],
            {"type": "neoorigins:power_active", "power": "mythic:winged_flight"},
        ],
    }
    guarded = json.dumps(slam, indent=2).encode()
    meta = json.loads((ROOT / "src/main/resources/pack.mcmeta").read_bytes())
    meta["pack"]["description"] = "Require Divine Wings for Valkyrie's Wrath"
    output = ROOT / "build/compat/mythic-valkyrie-wings.zip"
    output.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(output, "w", ZIP_DEFLATED) as pack:
        pack.writestr("pack.mcmeta", json.dumps(meta))
        pack.writestr(SLAM, guarded)
    if fixtures:
        # Load both versions into the disposable test world under distinct IDs.
        for name, content in [(SLAM, original), (WINGS, wings),
                              ("data/api_smoke/origins/powers/guarded_slam.json", guarded)]:
            path = ROOT / "build/mythic-checks" / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(content)
    return output


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path, help="Local Mythic Origins addon (tested with 1.1.3)")
    parser.add_argument("--fixtures", action="store_true", help="Also prepare the optional server checks")
    args = parser.parse_args()
    print(build(args.jar, args.fixtures))
