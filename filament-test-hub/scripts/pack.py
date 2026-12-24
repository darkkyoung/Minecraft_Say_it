from pathlib import Path
import hashlib, json, shutil, urllib.request, zipfile

root=Path("filament-test-hub")
dist=root/"dist"; mods=dist/"mods"
runtime=root/"core/runtime-mods"
mods.mkdir(parents=True,exist_ok=True);runtime.mkdir(parents=True,exist_ok=True)
expected={
    "bountyhunter":("hub-sources/bh","0.1.0-alpha.26-hub.1+26.4"),
    "beddefense":("hub-sources/bd","0.2.0-alpha.28-hub.1+26.4"),
    "sayit":("hub-sources/si","0.6.8-voice-lab.3-hub.1+26.4"),
    "filamenthub":(str(root/"core"),"0.1.0+26.4"),
}
for mod,(project,version) in expected.items():
    found=[]
    for jar in (Path(project)/"build/libs").glob("*.jar"):
        with zipfile.ZipFile(jar) as archive:
            if "fabric.mod.json" not in archive.namelist():continue
            data=json.loads(archive.read("fabric.mod.json"))
            if data["id"]!=mod or data["version"]!=version:continue
            assert data["depends"]["minecraft"].lstrip("=")=="26.4"
            if mod!="filamenthub":assert data["depends"]["filamenthub"]=="=0.1.0+26.4"
            found.append(jar)
    if len(found)!=1:raise RuntimeError((mod,version,found))
    out=mods/(mod+"-"+version+".jar")
    shutil.copyfile(found[0],out)
    if mod!="filamenthub":shutil.copyfile(out,runtime/out.name)
    print("VERIFIED",mod,version,out.stat().st_size)
fabric="fabric-api-0.169.3+26.4.jar"
url="https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/0.169.3+26.4/"+fabric
with urllib.request.urlopen(url,timeout=60) as response, (mods/fabric).open("wb") as file:shutil.copyfileobj(response,file)
with zipfile.ZipFile(mods/fabric) as z:
    assert json.loads(z.read("fabric.mod.json"))["id"]=="fabric-api"
shutil.copyfile(root/"README.md",dist/"README.md")
(dist/"SHA256SUMS.txt").write_text("".join(hashlib.sha256(p.read_bytes()).hexdigest()+"  mods/"+p.name+"\n" for p in sorted(mods.glob("*.jar"))))
