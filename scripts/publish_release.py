"""Publish only complete, tested release assets; never overwrite a public release."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess

from release_plan import BASE
from manual_bundle import build as manual_bundle, write_sums as manual_sums
from target import MC, VERSION, REPO

def gh(*args, check=True):
    return subprocess.run(["gh", *args, "--repo", REPO], check=check,
                          text=True, capture_output=True)

def sha(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

def sums(root, names):
    result = root / "SHA256SUMS.txt"
    result.write_text("".join(f"{sha(root / name)}  {name}\n" for name in names), encoding="ascii")
    return result

def view(tag):
    result = gh("release", "view", tag, "--json", "tagName,isDraft,isPrerelease,assets,targetCommitish", check=False)
    if result.returncode:
        if "release not found" in result.stderr.lower():
            return None
        raise RuntimeError(result.stderr)
    return json.loads(result.stdout)

def stage(tag, title, notes, files, commit):
    if view(tag):
        raise RuntimeError(f"{tag} already exists; refusing to replace existing release")
    result = gh("release", "create", tag, "--draft", "--target", commit,
                "--title", title, "--notes-file", str(notes), *map(str, files))
    print(result.stdout, flush=True)
    info = view(tag)
    assert info and info["isDraft"] and not info["isPrerelease"] and info["tagName"] == tag
    assert {a["name"]: a["size"] for a in info["assets"] if a.get("state") == "uploaded"} == {
        p.name: p.stat().st_size for p in files
    }, f"Incomplete draft upload: {tag}"

def promote(tag, latest):
    result = gh("release", "edit", tag, "--draft=false", "--prerelease=false",
                "--latest=" + ("true" if latest else "false"))
    print(result.stdout, flush=True)
    info = view(tag)
    assert info and not info["isDraft"] and not info["isPrerelease"], tag

def main():
    version = os.environ["VERSION"]
    commit = os.environ["GITHUB_SHA"]
    build = int(os.environ["GITHUB_RUN_NUMBER"])
    targets = json.loads(os.environ["TARGETS"])
    official = os.environ["OFFICIAL"] == "true"
    assert re.fullmatch(VERSION, version) and re.fullmatch(r"[a-f0-9]{40}", commit)
    assert targets and len(set(targets)) == len(targets) and all(re.fullmatch(MC, mc) for mc in targets)
    assert official == set(BASE).issubset(targets)
    primary = f"v{version}"
    existing = view(primary)
    if official and existing:
        raise RuntimeError(f"{primary} already exists; release versions are immutable. Bump the version for a new official build.")
    if not official and (not existing or existing["isDraft"] or existing["isPrerelease"]):
        raise RuntimeError("Publish the complete official version before adding compatibility targets.")
    packages = []
    manuals = []
    for mc in targets:
        root = Path("release-targets") / f"package-{mc}"
        manifest = json.loads((root / "manifest.json").read_text(encoding="utf-8"))
        tag = f"stable-mc{mc}-{build}-{commit[:12]}"
        assert manifest["channel"] == "stable" and manifest["tag"] == tag
        assert manifest["modVersion"] == version + "+" + mc and manifest["minecraftVersion"] == mc
        assert manifest["commit"] == commit and manifest["buildNumber"] == build
        names = [f"sayit-{mc}.jar", "fabric-profile.json", "manifest.json"]
        for role, name in zip(("sayit", "fabricProfile"), names):
            payload, = [p for p in manifest["files"] if p["role"] == role]
            p = root / name
            assert payload["name"] == name and payload["size"] == p.stat().st_size
            assert payload["sha256"] == sha(p), f"Artifact hash mismatch: {name}"
        for index, payload in enumerate(manifest["files"]):
            p = root / "validation-cache" / f"payload-{index}.bin"
            assert p.stat().st_size == payload["size"] and sha(p) == payload["sha256"], payload["name"]
        assert (root / "tag.txt").read_text().strip() == tag
        files = [root / n for n in names] + [sums(root, names)]
        if official:
            manuals.append(manual_bundle(root, Path("installer")))
        else:
            bundle = manual_bundle(root, root)
            files += [bundle, manual_sums(root, [bundle])]
        packages.append((tag, f"Say It! {version} · Minecraft {mc}", root / "release-notes.md", files))
    if official:
        root = Path("installer")
        exe = root / "SayIt-Setup.exe"
        assert exe.stat().st_size > 1_000_000 and exe.open("rb").read(2) == b"MZ"
        files = [exe, sums(root, [exe.name]), *manuals, manual_sums(root, manuals)]
        links = "\n".join(f"- Minecraft Java {mc}: [모드 및 검증 정보](https://github.com/{REPO}/releases/tag/{pkg[0]})" for mc, pkg in zip(targets, packages))
        manual_links = "\n".join(f"- [Minecraft {mc} 수동 설치 ZIP](https://github.com/{REPO}/releases/download/{primary}/{bundle.name})" for mc, bundle in zip(targets, manuals))
        notes = root / "notes.md"
        notes.write_text(f"""# Say It! v{version} — 정식 출시

**Windows x64: SayIt-Setup.exe 하나로 26.4 및 26.4.1 설치 가능.**

1. 정품 Minecraft Java Edition 공식 런처에서 원하는 버전을 최소 한 번 실행한 뒤 게임과 런처를 종료합니다.
2. 아래 Assets의 SayIt-Setup.exe를 내려받아 원하는 Minecraft 버전을 선택하고 설치합니다.
3. 공식 런처의 Say It! 프로필을 선택하여 플레이합니다. 처음 설치와 모델 다운로드에는 인터넷이 필요합니다.
4. 두 버전 모두 필요하면 설치기에서 다른 버전도 선택해 설치합니다.

음성 인식은 로컬에서 처리합니다. V 마이크, U HUD 편집, /sayit 시작 설정 및 /sayit mic test를 지원합니다.
기존 개발용 EXE는 정식 채널용 새 EXE로 교체하세요. 설치기 관리 월드는 그대로 유지됩니다.
**음성 삭제는 영구적입니다. 새 월드에서 먼저 테스트하세요.** 멀티플레이는 서버와 클라이언트에 동일한 모드를 설치해야 합니다.

## 수동 설치팩
{manual_links}

각 ZIP에는 Say It! JAR, Fabric API, Vosk 한국어 기본 모델, 설치 안내가 들어 있습니다. Fabric Loader는 [공식 설치기](https://fabricmc.net/use/installer/)에서 설치합니다.
수동 설치 ZIP 무결성: MANUAL-SHA256SUMS.txt.

## 게임 버전별 배포
{links}

SHA256SUMS.txt로 설치기 무결성을 확인할 수 있습니다.
소스 커밋: {commit}
""", encoding="utf-8")
        primary_package = (primary, f"Say It! v{version}", notes, files)
    for pkg in packages:
        stage(*pkg, commit)
    if official:
        stage(*primary_package, commit)
    for tag, *_ in packages:
        promote(tag, False)
    if official:
        promote(primary, True)

if __name__ == "__main__":
    main()
