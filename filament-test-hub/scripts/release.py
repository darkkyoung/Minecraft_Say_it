"""Make a verified pack and manifest only after client test succeeds."""
import hashlib,json,os,zipfile
from pathlib import Path
root=Path("filament-test-hub")
dist=root/"dist"
publish=root/"publish"
publish.mkdir(exist_ok=True)
lock=json.loads((root/"sources.json").read_text())
tag="filament-hub-26.4-"+lock["fingerprint"]
assert tag == os.environ["TAG"]
mods=sorted((dist/"mods").glob("*.jar"))
assert len(mods)==5
hashfile=lambda path: hashlib.sha256(path.read_bytes()).hexdigest()
files=[{"name":p.name,"sha256":hashfile(p),"size":p.stat().st_size} for p in mods]
archive=publish/"filament-test-26.4.zip"
with zipfile.ZipFile(archive,"w",zipfile.ZIP_DEFLATED) as z:
    for p in mods:
        z.write(p,"mods/"+p.name)
    for p in [dist/"README.md",dist/"SHA256SUMS.txt"]:
        z.write(p,p.name)
manifest={**lock,"tag":tag,"runId":int(os.environ["GITHUB_RUN_ID"]),"files":files,
          "archive":{"name":archive.name,"sha256":hashfile(archive),"size":archive.stat().st_size}}
(publish/"filament-manifest.json").write_text(json.dumps(manifest,indent=2)+"\n")
with zipfile.ZipFile(publish/"FILAMENT-Updater.zip","w",zipfile.ZIP_DEFLATED) as z:
    for p in (root/"updater").iterdir():
        if p.name in {"FILAMENT-Update.cmd","Update-Filament.ps1","README.txt"}:z.write(p,p.name)
import shutil
shutil.copyfile(root/"filament-hot.zip",publish/"filament-hot.zip")
