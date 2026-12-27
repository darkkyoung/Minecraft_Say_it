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
channel="stable" if re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+",props["version"]) else "dev"
tag=f"{channel}-mc{mc}-{build}-{sha[:12]}"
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
notes=f"""## Say It! {props['version']} · Minecraft Java {mc}

[**Windows x64 통합 설치기**](https://github.com/{REPO}/releases/tag/v{props['version']})

공식 런처에서 Minecraft Java {mc}을 한 번 실행한 후 게임과 런처를 종료하세요.
통합 설치기에서 원하는 버전을 선택하고 설치한 뒤 공식 런처의 **Say It! {mc}** 프로필을 실행하세요. 처음에는 인터넷 연결이 필요합니다.
**블록 및 시작 시 인벤토리 삭제는 영구적입니다. 새 월드에서 먼저 테스트하세요.**
음성 인식은 로컬에서 처리하며 지원되는 x64 플랫폼에서는 Hybrid 모델을 첫 월드 입장 시 준비합니다. /sayit mic test 로 삭제 없이 시험하고 V로 마이크를, U로 HUD를 제어하세요.
멀티플레이는 서버와 클라이언트에 동일 버전의 모드가 필요하고 관리자 권한 제한이 적용됩니다.
음성 드랍은 동일 틱의 인접 위치·같은 종류/데이터끼리 스택으로 모이며 300틱 후 만료됩니다. 일반 드랍에는 영향이 없습니다.

Fabric Loader {loader} · Fabric API {api} · 빌드 {build} · {sha}
"""
manifest=dict(schemaVersion=1,channel=channel,minecraftVersion=mc,javaVersion=int(props["java_version"]),
    loaderVersion=loader,fabricApiVersion=api,modVersion=mod,commit=sha,buildNumber=build,tag=tag,notes=notes,files=files)
(out/"manifest.json").write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
(out/"release-notes.md").write_text(notes,encoding="utf-8")
(out/"tag.txt").write_text(tag)
for file in cache.iterdir():
    if file.suffix!=".bin":
        file.unlink()
print(tag,len(files),"verified files")
