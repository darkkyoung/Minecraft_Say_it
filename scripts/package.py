"""Package only our mod, loader profile and verified download instructions."""
from target import properties, fetch, metadata, REPO
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
import hashlib, os, re, json, shutil, subprocess, zipfile

props=properties()
mc, loader, api=[props[k] for k in ("minecraft_version","loader_version","fabric_api_version")]
mod=props["version"]+"+"+mc
sha=subprocess.check_output(["git","rev-parse","HEAD"],text=True).strip()
build=int(os.environ.get("GITHUB_RUN_NUMBER","1"))
tag=f"dev-mc{mc}-{build}-{sha[:12]}"
base=f"https://github.com/{REPO}/releases/download/{tag}/"
out=Path("release")
cache=out/"validation-cache"
cache.mkdir(exist_ok=True,parents=True)
files=[]

def payload(role,path,url,relative=None):
    data=path.read_bytes()
    info=dict(role=role,name=path.name,url=url,size=len(data),sha256=hashlib.sha256(data).hexdigest())
    if relative:
        info["libraryPath"]=relative
    dest=cache/f"payload-{len(files)}.bin"
    if dest!=path:
        shutil.copyfile(path,dest)
    files.append(info)

def verify_mod(path,name,version):
    with zipfile.ZipFile(path) as z:
        info=json.loads(z.read("fabric.mod.json"))
        assert info["id"]==name and info["version"]==version,info
        if name=="sayit":
            assert info["depends"]["minecraft"]=="="+mc
            assert any("vosk-" in j["file"] and j["file"] in z.namelist() for j in info["jars"])
            for entry in ("com/k2fsa/sherpa/onnx/OfflineRecognizer.class",
                          "sherpa-onnx/native/win-x64/sherpa-onnx-jni.dll",
                          "sherpa-onnx/native/win-x64/onnxruntime.dll",
                          "sherpa-onnx/native/linux-x64/libsherpa-onnx-jni.so",
                          "sherpa-onnx/native/linux-x64/libonnxruntime.so"):
                assert entry in z.namelist(), entry
        assert z.testzip() is None

def maven(relative):
    url="https://maven.fabricmc.net/"+relative
    data=fetch(url)
    assert hashlib.sha1(data).hexdigest()==fetch(url+".sha1").decode().split()[0]
    path=cache/relative.split("/")[-1]
    path.write_bytes(data)
    assert zipfile.is_zipfile(path)
    return path,url

jar=out/f"sayit-{mc}.jar"
shutil.copyfile(Path("build/libs")/f"sayit-{mod}.jar",jar)
verify_mod(jar,"sayit",mod)
payload("sayit",jar,base+jar.name)
profile=metadata(f"https://meta.fabricmc.net/v2/versions/loader/{mc}/{loader}/profile/json")
assert profile["inheritsFrom"]==mc and profile["mainClass"]=="net.fabricmc.loader.impl.launch.knot.KnotClient"
profile["id"]=f"sayit-fabric-{loader}-{mc}"
prof=out/"fabric-profile.json"
prof.write_text(json.dumps(profile,indent=2)+"\n")
payload("fabricProfile",prof,base+prof.name)
libs=[]
for item in profile["libraries"]:
    assert item["url"]=="https://maven.fabricmc.net/"
    group,art,v=item["name"].split(":")
    assert group in ("org.ow2.asm","net.fabricmc")
    assert all(re.fullmatch(r"[a-zA-Z0-9_+.\-]+",s) and ".." not in s for s in (art,v))
    libs.append(f"{group.replace('.','/')}/{art}/{v}/{art}-{v}.jar")
assert f"net.fabricmc:fabric-loader:{loader}" in [item["name"] for item in profile["libraries"]]
with ThreadPoolExecutor(max_workers=5) as executor:
    for relative,(path,url) in zip(libs,executor.map(maven,libs)):
        payload("library",path,url,relative)
path,url=maven(f"net/fabricmc/fabric-api/fabric-api/{api}/fabric-api-{api}.jar")
verify_mod(path,"fabric-api",api)
payload("fabricApi",path,url)

model="vosk-model-small-ko-0.22.zip"
url="https://alphacephei.com/vosk/models/"+model
path=cache/model
if not path.exists():
    path.write_bytes(fetch(url))
assert hashlib.sha256(path.read_bytes()).hexdigest()=="eea36124087fed26c59996a4761519458e3bd185e8ea9d9865ad8760c4a1d989"
payload("model",path,url)
notes=f"""## Say It! · Minecraft Java {mc}

[**Windows x64 설치 런처 다운로드**]({base}SayIt-Setup.exe)

설치 런처 0.2.0은 플레이 콘셉트 이미지와 라이트·다크 모드를 지원합니다. 이전 EXE를 쓰고 있다면 화면을 바꾸기 위해 위 EXE를 한 번 받아 교체하세요. 같은 게임 버전에서 업데이트 또는 확인 및 복구를 누르면 기존 월드를 유지하며 공식 런처 프로필 아이콘도 갱신합니다.

공식 런처에서 Java Edition {mc}을 한 번 실행한 뒤 게임과 런처를 닫으세요.
설치 후 전용 프로필 **Say It! {mc}**에서 새 월드를 여세요.
접속 팝업에서 [게임 시작] → 모드 소개 → 모드 설정으로 이동하세요. 블록, 아이템, 블록+아이템 중 선택할 수 있습니다. 삭제 범위는 플레이어 중심 정육면체입니다 (기본 16×16×16; 기본 대상 블록+아이템).
**게임 시작을 확정하면 3초 뒤 초기화 ON이면 모든 소지품과 장비가 삭제되며 마이크가 켜집니다. 초기화 OFF는 소지품을 유지합니다.** 아이템을 포함하면 개인 인벤토리를 열어도 인식합니다. 삭제는 영구적입니다.
삭제 결과는 음량 게이지 위 한 줄 HUD에만 실제 삭제된 블록·아이템 이름으로 표시합니다. “심층암”과 “심층”은 심층암 광석을 남깁니다. “블록”과 “아몬드”는 단독 삭제 키워드에서 제외합니다.
드롭 OFF에서 연쇄 드롭을 줄이고, 물을 지울 때 물에 잠긴 계단 등은 보존하며 해초와 다시마도 처리합니다.
Windows·Linux x64에서는 Hybrid 음성 모델이 기본입니다. 첫 마이크 실행에 약 239 MB 모델을 받으며 기존 모델이 있으면 재사용합니다. 시작 전에 `/sayit mic test`로 인식을 시험할 수 있습니다. Windows x64에서 `/sayit mic model hybrid`를 입력하면 SenseVoice의 단독 '흙' 보조 인식을 삭제 없이 테스트합니다. 첫 실행에 약 239 MB가 내려받아집니다. `/sayit mic model vosk`로 돌아갈 수 있습니다. V로 마이크를 음소거하거나 해제하고, 게임 중 U로 UI 편집을 바로 열고 리모컨에서 표시 설정을 바꿀 수 있습니다. `/sayit`으로 게임 메뉴를 다시 엽니다. 저장한 중요한 월드는 백업하세요.

Fabric Loader {loader} · Fabric API {api} · 빌드 {build} · {sha}
"""
manifest=dict(schemaVersion=1,channel="dev",minecraftVersion=mc,javaVersion=int(props["java_version"]),
    loaderVersion=loader,fabricApiVersion=api,modVersion=mod,commit=sha,buildNumber=build,tag=tag,notes=notes,files=files)
(out/"manifest.json").write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
(out/"release-notes.md").write_text(notes,encoding="utf-8")
(out/"tag.txt").write_text(tag)
for file in cache.iterdir():
    if file.suffix!=".bin":
        file.unlink()
print(tag,len(files),"verified files")
