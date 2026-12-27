"""Plan one gated release for all supported Minecraft versions or a scheduled compatibility target."""
import json, os, re
from target import metadata, release, published, properties

BASE = ("26.4", "26.4.1")

def choose_targets(event, requested, latest=None):
    if event == "schedule":
        return [latest]
    if requested:
        if not re.fullmatch(r"[0-9]{2,3}\.[0-9]{1,3}(?:\.[0-9]{1,3})?", requested):
            raise ValueError("Expected an exact stable Minecraft version")
        return [requested]
    return list(BASE)

if __name__ == "__main__":
    event = os.environ["GITHUB_EVENT_NAME"]
    version = properties()["version"]
    if not re.fullmatch(r"\d+\.\d+\.\d+", version):
        raise ValueError("Stable release requires an explicit X.Y.Z Say It version")
    latest = None
    if event == "schedule":
        latest = release(metadata("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"), "")["id"]
    targets = choose_targets(event, os.environ.get("REQUESTED_MC", "").strip(), latest)
    if event == "push" and all(published(mc, version) for mc in BASE):
        # Official mod versions are immutable. Installer-only maintenance has its
        # own gated pipeline and may update the EXE without rebuilding game JARs.
        targets = []
    if event == "schedule" and published(latest, version):
        targets = []
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as out:
        print("targets=" + json.dumps(targets, separators=(",", ":")), file=out)
        print("ready=" + ("true" if targets else "false"), file=out)
        print("version=" + version, file=out)
        print("official=" + ("true" if set(BASE).issubset(targets) else "false"), file=out)
    print("Stable release", version, targets)
