"""Add manual ZIPs to v1.0.0 using the immutable, previously verified game payloads."""
import json
from pathlib import Path
import subprocess

from manual_bundle import build, read_manifest, require, sha, verify, write_sums

RELEASE = "v1.0.0"
TAGS = {
    "26.4": "stable-mc26.4-49-a62876d2f54b",
    "26.4.1": "stable-mc26.4.1-49-a62876d2f54b",
}
REPO = "darkkyoung/Minecraft_Say_it"

def gh(*args):
    return subprocess.check_output(["gh", *args, "--repo", REPO], text=True)

def public_release(tag):
    r = json.loads(gh("release", "view", tag, "--json", "isDraft,isPrerelease,tagName,assets,body"))
    require(r["tagName"] == tag and not r["isDraft"] and not r["isPrerelease"], f"not a public stable release: {tag}")
    return r

def public_assets(tag):
    # REST release asset digest is the same integrity field used by the installer.
    r = json.loads(subprocess.check_output(["gh", "api", f"repos/{REPO}/releases/tags/{tag}"], text=True))
    require(not r["draft"] and not r["prerelease"], f"not a public stable release: {tag}")
    return {a["name"]: a for a in r["assets"] if a["state"] == "uploaded"}

def main():
    root = Path("release-targets")
    out = Path("manual-assets")
    bundles = []
    for mc, tag in TAGS.items():
        package = root / f"package-{mc}"
        m = read_manifest(package)
        require(m["tag"] == tag and m["modVersion"] == "1.0.0+" + mc, "wrong backfill source")
        releases = public_assets(tag)
        for name in ["manifest.json", f"sayit-{mc}.jar", "fabric-profile.json"]:
            require(releases[name]["digest"] == "sha256:" + sha(package / name), f"public release digest mismatch: {name}")
        bundles.append(build(package, out))
    checksum = write_sums(out, bundles)
    current = public_release(RELEASE)
    new = [*bundles, checksum]
    existing = public_assets(RELEASE)
    # Do not overwrite any existing asset; particularly the official EXE/checksum.
    preserved = {n: existing[n]["digest"] for n in ("SayIt-Setup.exe", "SHA256SUMS.txt")}
    for path in new:
        if path.name in existing:
            require(existing[path.name]["digest"] == "sha256:" + sha(path), f"refusing to overwrite {path.name}")
        else:
            gh("release", "upload", RELEASE, str(path))
    after = public_assets(RELEASE)
    require(all(after[name]["digest"] == digest for name, digest in preserved.items()), "existing installer changed")
    for path in new:
        require(after[path.name]["digest"] == "sha256:" + sha(path), f"upload digest mismatch: {path.name}")
    if "## 수동 설치팩" not in current["body"]:
        notes = out / "notes.md"
        notes.write_text(current["body"] + "\n\n## 수동 설치팩\n\n"
            + "\n".join(f"- [Minecraft {mc} 수동 설치 ZIP](https://github.com/{REPO}/releases/download/{RELEASE}/{path.name})" for mc, path in zip(TAGS, bundles))
            + "\n\nSay It! JAR + Fabric API + Vosk 한국어 기본 모델 + 설치 안내.\n"
            + "Fabric Loader는 공식 설치기에서 해당 Minecraft 버전과 Loader 버전을 선택합니다. "
            + "Hybrid 보조 모델은 첫 월드에서 준비됩니다.\n"
            + "수동 설치 ZIP 무결성: MANUAL-SHA256SUMS.txt.\n", encoding="utf-8")
        gh("release", "edit", RELEASE, "--notes-file", str(notes))
    download = Path("public-manual")
    download.mkdir(exist_ok=True)
    for path in new:
        gh("release", "download", RELEASE, "--pattern", path.name, "--dir", str(download))
        require(sha(download / path.name) == sha(path), f"public download differs: {path.name}")
        if path.suffix == ".zip":
            verify(download / path.name)
    print("PUBLIC MANUAL PACKS VERIFIED; existing EXE and checksum unchanged")

if __name__ == "__main__":
    main()
