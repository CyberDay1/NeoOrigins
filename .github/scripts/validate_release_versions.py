"""Check what is about to be published against the expanded dependency ranges in each JAR."""

from pathlib import Path
import re
import sys
import tomllib
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[2]
LANES = {"26.1", "1.21.1", "26.2", "26.3", "26.4"}


def versions(workflow):
    """Read the five publish actions, failing closed if their input layout changes."""
    result = {}
    for step in re.split(r"(?m)^      - name: ", workflow):
        file = re.search(r"(?m)^ +files: \$\{\{ steps\.jars\.outputs\.jar_([0-9_]+) \}\}\s*$", step)
        if not file:
            continue
        lane = file[1].replace("_", ".")
        block = re.search(r"(?m)^          game-versions: \|\n((?:            [^\n]+\n)+)", step)
        if not block or lane in result:
            raise ValueError(f"Missing or duplicate version declaration for {lane}")
        result[lane] = block[1].split()
    if set(result) != LANES or result["26.1"] != ["26.1.2"]:
        raise ValueError(f"Expected all five JARs, with only Minecraft 26.1.2 on master. Found {result}")
    return result


def number(value):
    if not re.fullmatch(r"\d+\.\d+(?:\.\d+)?", value):
        raise ValueError(f"Expected a literal Minecraft version, got {value!r}")
    return tuple(map(int, value.split("."))) + ((0,) if value.count(".") == 1 else ())


def check_ranges(advertised, minecraft, neoforge):
    game = re.fullmatch(r"\[([\d.]+),([\d.]+)\)", minecraft)
    loader = re.fullmatch(r"\[(\d+)\.(\d+)\.(\d+)(?:\.\d+)?(?:-[\w.]+)?,\)", neoforge)
    if not game or not loader:
        raise ValueError(f"Unrecognized Minecraft or NeoForge range {minecraft} / {neoforge}")
    lower, upper = number(game[1]), number(game[2])
    major, minor, patch = map(int, loader.groups())
    # 21.1.<build> is for MC 1.21.1. Newer releases use <major>.<minor>.<patch>.<build>.
    floor = (1, major, minor) if major == 21 else (major, minor, patch)
    if lower < floor or lower[:2] != floor[:2]:
        raise ValueError(f"Game range {minecraft} starts outside the loader stream {neoforge}")
    for version in advertised:
        if not lower <= number(version) < upper:
            raise ValueError(f"Advertised Minecraft {version} is outside {minecraft}")


def verify(jar, advertised):
    with ZipFile(jar) as archive:
        metadata = tomllib.loads(archive.read("META-INF/neoforge.mods.toml").decode())
    required = {dep["modId"]: dep["versionRange"] for dep in metadata["dependencies"]["neoorigins"]
                if dep["type"] == "required"}
    check_ranges(advertised, required["minecraft"], required["neoforge"])
    print(jar.name, advertised, required["minecraft"], required["neoforge"])


if __name__ == "__main__":
    listings = versions((ROOT / ".github/workflows/release.yml").read_text(encoding="utf8"))
    for lane, advertised in listings.items():
        # Exactly one release binary per download. Ambiguous files must not be published.
        jar, = Path(sys.argv[1], lane).glob("neoorigins-*.jar")
        if not jar.name.endswith(f"+{lane}.jar"):
            raise ValueError(f"Wrong artifact in {lane}: {jar.name}")
        verify(jar, advertised)
