from pathlib import Path
import hashlib, json, shutil, urllib.request, zipfile

root=Path("filament-test-hub")
dist=root/"dist"; mods=dist/"mods"
runtime=root/"core/runtime-mods"
mods.mkdir(parents=True,exist_ok=True);runtime.mkdir(parents=True,exist_ok=True)
expected=json.loads((root/"expected.json").read_text())
expected["filamenthub"]=(str(root/"core"),"2.0.0+26.4")
assert set(expected)=={"bountyhunter","beddefense","sayit","filamenthub"}
for mod,(project,version) in expected.items():
    found=[]
    for jar in (Path(project)/"build/libs").glob("*.jar"):
        with zipfile.ZipFile(jar) as archive:
            if "fabric.mod.json" not in archive.namelist():continue
            data=json.loads(archive.read("fabric.mod.json"))
            if data["id"]!=mod or data["version"]!=version:continue
            assert data["depends"]["minecraft"].lstrip("=")=="26.4"
            if mod!="filamenthub":assert data["depends"]["filamenthub"]=="=2.0.0+26.4"
            else:
                fingerprint=json.loads((root/"sources.json").read_text())["fingerprint"]
                assert archive.read("filament-build.properties").decode().strip()=="fingerprint="+fingerprint
                assert archive.read("filamenthub/Update-Filament.ps1")==(root/"updater/Update-Filament.ps1").read_bytes()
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
    api=json.loads(z.read("fabric.mod.json"))
    assert api["id"]=="fabric-api" and api["version"]=="0.169.3+26.4"
from hot import build
build(root,mods)
shutil.copyfile(root/"README.md",dist/"README.md")
(dist/"SHA256SUMS.txt").write_text("".join(hashlib.sha256(p.read_bytes()).hexdigest()+"  mods/"+p.name+"\n" for p in sorted(mods.glob("*.jar"))))
