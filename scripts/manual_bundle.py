"""Build a manual-install ZIP from the exact already-verified release payloads."""
import hashlib
import json
import re
import shutil
from pathlib import Path
import zipfile

MODEL = "vosk-model-small-ko-0.22.zip"
MODEL_SHA = "eea36124087fed26c59996a4761519458e3bd185e8ea9d9865ad8760c4a1d989"
REPO = "darkkyoung/Minecraft_Say_it"

def sha(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()

def require(condition, why):
    if not condition:
        raise ValueError(why)

def read_manifest(root):
    manifest = json.loads((root / "manifest.json").read_text(encoding="utf-8"))
    mc, version = manifest["minecraftVersion"], manifest["modVersion"]
    require(re.fullmatch(r"[0-9]+\.[0-9]+(?:\.[0-9]+)?", mc), "exact Minecraft version")
    require(re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+\+" + re.escape(mc), version), "exact stable mod version")
    require(manifest["channel"] == "stable", "stable release required")
    require(re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", manifest["loaderVersion"]), "exact loader version")
    require(manifest["fabricApiVersion"].endswith("+" + mc), "exact Fabric API version")
    return manifest

def selected_payload(root, manifest, role, name):
    matches = [(i, p) for i, p in enumerate(manifest["files"]) if p["role"] == role]
    require(len(matches) == 1, f"one {role} payload required")
    i, payload = matches[0]
    require(payload["name"] == name, f"wrong {role} filename")
    path = root / "validation-cache" / f"payload-{i}.bin"
    require(path.stat().st_size == payload["size"] and sha(path) == payload["sha256"], f"invalid {role} bytes")
    return path, payload

def verify_jar(path, expected_id, expected_version, mc=None):
    with zipfile.ZipFile(path) as jar:
        meta = json.loads(jar.read("fabric.mod.json"))
        require(meta["id"] == expected_id and meta["version"] == expected_version, f"wrong {expected_id} metadata")
        if mc is not None:
            require(meta["depends"]["minecraft"] == "=" + mc, "wrong Say It game dependency")
        require(jar.testzip() is None, "corrupt JAR")

def build(root, out):
    root, out = Path(root), Path(out)
    m = read_manifest(root)
    mc, version = m["minecraftVersion"], m["modVersion"].split("+")[0]
    api, loader = m["fabricApiVersion"], m["loaderVersion"]
    jar_name, api_name = f"sayit-{mc}.jar", f"fabric-api-{api}.jar"
    mod, mod_info = selected_payload(root, m, "sayit", jar_name)
    fabric, api_info = selected_payload(root, m, "fabricApi", api_name)
    model, model_info = selected_payload(root, m, "model", MODEL)
    require(model_info["sha256"] == MODEL_SHA, "unexpected Korean model")
    verify_jar(mod, "sayit", m["modVersion"], mc)
    verify_jar(fabric, "fabric-api", api)
    with zipfile.ZipFile(model) as z:
        require("vosk-model-small-ko-0.22/am/final.mdl" in z.namelist(), "model weights missing")
        require("vosk-model-small-ko-0.22/graph/Gr.fst" in z.namelist(), "model graph missing")
        require(z.testzip() is None, "corrupt model")
    files = {
        f"mods/{jar_name}": mod,
        f"mods/{api_name}": fabric,
        f"config/sayit/{MODEL}": model,
        "release-manifest.json": root / "manifest.json",
        "THIRD_PARTY.md": Path("THIRD_PARTY.md"),
        "licenses/Apache-2.0.txt": Path("VOSK-LICENSE.md"),
    }
    readme = f"""Say It! v{version} / Minecraft Java {mc} 수동 설치
==========================================================

자동 설치를 원하면 공식 릴리스의 SayIt-Setup.exe를 이용하세요.
https://github.com/{REPO}/releases/tag/v{version}

1. 정품 Minecraft Java Edition에서 {mc} 순정 버전을 한 번 실행한 뒤 종료합니다.
2. 공식 Fabric 설치기에서 Minecraft {mc}, Fabric Loader {loader}를 선택해 설치합니다.
   https://fabricmc.net/use/installer/
   Fabric Loader는 mods에 넣는 JAR이 아닙니다.
3. 런처의 해당 Fabric 프로필에서 게임 디렉터리를 확인합니다.
   26.4와 26.4.1은 각각 다른 게임 디렉터리를 권장합니다.
4. 이 ZIP의 mods 폴더와 config 폴더를 해당 게임 디렉터리로 복사합니다.
   같은 종류의 다른 버전 Say It! 또는 Fabric API가 이미 있다면
   기존 JAR을 백업하고 중복 파일을 제거하세요. 다른 모드는 건드리지 마세요.
   config/sayit/{MODEL}은 압축을 풀지 않고 그대로 둡니다.
5. Fabric 프로필을 선택해 시작합니다.
   Vosk 한국어 기본 모델을 동봉했으므로 별도로 받을 필요가 없습니다.
   지원되는 Windows/Linux x64의 Hybrid 보조 모델은 첫 월드에서 인터넷으로 준비됩니다.
6. 새 월드에서 /sayit mic test로 먼저 음성 인식을 확인하세요.
   실제 음성 삭제와 인벤토리 초기화는 영구적입니다. 기존 월드를 백업하세요.

Fabric API: {api}
Say It! 모드: {m["modVersion"]}
소스 커밋: {m["commit"]}
동봉한 Fabric API와 Vosk 한국어 모델은 Apache License 2.0입니다.
원본 JAR 및 모델 ZIP의 고지를 보존했습니다. 자세한 정보는 THIRD_PARTY.md 및 licenses/를 참조하세요.
Fabric API: https://github.com/FabricMC/fabric-api
Vosk 한국어 모델: https://alphacephei.com/vosk/models
Minecraft 본체, Java 런타임, Fabric Loader 설치기 및 Hybrid 가중치는 동봉하지 않습니다.
"""
    out.mkdir(parents=True, exist_ok=True)
    result = out / f"SayIt-{version}-MC{mc}-manual.zip"
    checks = {name: sha(path) for name, path in files.items()}
    checks["README-KO.txt"] = hashlib.sha256(readme.encode("utf-8")).hexdigest()
    checksum_text = "".join(f"{digest}  {name}\n" for name, digest in sorted(checks.items()))
    # JAR and model ZIP are already compressed, so don't waste CPU recompressing them.
    def entry(name):
        info = zipfile.ZipInfo(name)
        info.external_attr = 0o100644 << 16
        return info
    with zipfile.ZipFile(result, "w", compression=zipfile.ZIP_STORED) as archive:
        for name, path in files.items():
            with path.open("rb") as source, archive.open(entry(name), "w") as destination:
                shutil.copyfileobj(source, destination, 1024 * 1024)
        archive.writestr(entry("README-KO.txt"), readme.encode("utf-8"))
        archive.writestr(entry("SHA256SUMS.txt"), checksum_text)
    verify(result, m)
    print(f"{result.name}: {result.stat().st_size} bytes; all contents match SHA-256")
    return result

def verify(path, manifest=None):
    with zipfile.ZipFile(path) as z:
        names = z.namelist()
        require(len(names) == len(set(names)), "duplicate ZIP entry")
        embedded = json.loads(z.read("release-manifest.json"))
        if manifest is not None:
            require(embedded == manifest, "changed embedded manifest")
        listed = dict((name, digest) for digest, name in (line.split("  ", 1) for line in z.read("SHA256SUMS.txt").decode("ascii").splitlines()))
        require(set(listed) == set(names) - {"SHA256SUMS.txt"}, "incomplete checksum list")
        require(all(not name.startswith("/") and ".." not in name.split("/") and "\\" not in name for name in names), "unsafe archive path")
        require(z.testzip() is None, "bad archive CRC")
        for name, digest in listed.items():
            with z.open(name) as stream:
                require(hashlib.file_digest(stream, "sha256").hexdigest() == digest, f"bad ZIP content {name}")
        mc = embedded["minecraftVersion"]
        for role, name in [
            ("sayit", f"mods/sayit-{mc}.jar"),
            ("fabricApi", f"mods/fabric-api-{embedded['fabricApiVersion']}.jar"),
            ("model", f"config/sayit/{MODEL}"),
        ]:
            payload, = (p for p in embedded["files"] if p["role"] == role)
            require(listed[name] == payload["sha256"], f"release checksum mismatch {role}")
    return True

def write_sums(directory, bundles):
    dest = Path(directory) / "MANUAL-SHA256SUMS.txt"
    dest.write_text("".join(f"{sha(path)}  {path.name}\n" for path in sorted(bundles)), encoding="ascii")
    return dest
