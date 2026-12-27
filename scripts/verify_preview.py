"""Produce a single preview JAR only after checking exact Fabric mod metadata."""
from pathlib import Path
import json
import os
import shutil
import hashlib
import subprocess
import tempfile
import zipfile


def verify_hot_compat(jar):
    """This particular preview must update the previously deployed .3 JVM.
    Standalone builds still use their own unmodified Fabric entrypoints."""
    guard = json.loads(Path("scripts/hot_compat_schema.json").read_text())
    with zipfile.ZipFile(jar) as archive, tempfile.TemporaryDirectory() as tmp:
        eligible = sorted(n for n in archive.namelist()
                          if n.startswith("com/darkkyoung/sayit/") and n.endswith(".class") and "/mixin/" not in n)
        if eligible != guard["classes"]:
            raise RuntimeError("FILAMENT .3-compatible preview changed its class list")
        for name, expected in guard["schema"].items():
            file = Path(archive.extract(name, tmp))
            output = subprocess.check_output(["javap", "-p", "-s", str(file)], text=True)
            canon = "\n".join(line.strip() for line in output.splitlines()
                              if line.strip() and not line.startswith("Compiled from"))
            if hashlib.sha256(canon.encode()).hexdigest() != expected:
                raise RuntimeError(f"FILAMENT .3-compatible preview changed JVM members: {name}")
    print("VERIFIED_HOT_COMPAT", guard["baseline"])


def main():
    mc = os.environ["MC"]
    props = dict(
        line.split("=", 1)
        for line in Path("gradle.properties").read_text().splitlines()
        if "=" in line and not line.startswith("#")
    )
    assert props["minecraft_version"] == mc
    expected = props["version"] + "+" + mc
    # The schema lock is only for the old .3 -> .5 HotSwap transition.
    # FILAMENT 2.0 does not require future standalone previews to freeze their types.
    legacy_hot = props["version"] == "0.6.8-voice-lab.5"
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
                    and "com/darkkyoung/sayit/Microphone.class" in archive.namelist()
                    and (not legacy_hot or "com/darkkyoung/sayit/Microphone$1.class" in archive.namelist())):
                valid.append(jar)
    if len(valid) != 1:
        raise RuntimeError(f"Expected one exact preview JAR for {expected}; found {valid}")
    if legacy_hot:
        verify_hot_compat(valid[0])
    dst = Path("build/preview") / f"sayit-{mc}.jar"
    dst.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(valid[0], dst)
    print(f"VERIFIED_PREVIEW {expected} minecraft=={mc} {dst} bytes={dst.stat().st_size}")


if __name__ == "__main__":
    main()
