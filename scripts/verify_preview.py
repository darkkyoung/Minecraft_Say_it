"""Produce a single preview JAR only after checking exact Fabric mod metadata."""
from pathlib import Path
import json
import os
import shutil
import zipfile


def main():
    mc = os.environ["MC"]
    props = dict(
        line.split("=", 1)
        for line in Path("gradle.properties").read_text().splitlines()
        if "=" in line and not line.startswith("#")
    )
    assert props["minecraft_version"] == mc
    expected = props["version"] + "+" + mc
    valid = []
    for jar in sorted(Path("build/libs").glob("*.jar")):
        with zipfile.ZipFile(jar) as archive:
            if "fabric.mod.json" not in archive.namelist():
                continue
            try:
                meta = json.loads(archive.read("fabric.mod.json"))
            except ValueError:
                continue
            if (meta.get("id") == "sayit"
                    and meta.get("version") == expected
                    and meta.get("depends", {}).get("minecraft") == "=" + mc
                    and "com/darkkyoung/sayit/ShortLabDecision.class" in archive.namelist()
                    and "com/darkkyoung/sayit/LiveShortDecision.class" in archive.namelist()
                    and "com/darkkyoung/sayit/LiveSpeechPipeline.class" in archive.namelist()
                    and "com/darkkyoung/sayit/AdaptiveSpeechGate.class" in archive.namelist()):
                valid.append(jar)
    if len(valid) != 1:
        raise RuntimeError(f"Expected one exact preview JAR for {expected}; found {valid}")
    dst = Path("build/preview") / f"sayit-{mc}.jar"
    dst.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(valid[0], dst)
    print(f"VERIFIED_PREVIEW {expected} minecraft=={mc} {dst} bytes={dst.stat().st_size}")


if __name__ == "__main__":
    main()
