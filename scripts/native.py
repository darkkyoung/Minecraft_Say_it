"""Test the actual nested voice dependency against the selected Minecraft runtime libraries."""
from pathlib import Path
import json,hashlib,os,subprocess,zipfile,shutil,sys
from target import fetch,metadata,release
folder=Path(sys.argv[1] if len(sys.argv)>1 else "release")
m=json.loads((folder/"manifest.json").read_text(encoding="utf-8"))
mc=m["minecraftVersion"]
profile=release(metadata("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"),mc)
version=metadata(profile["url"])
work=Path("build/native")
work.mkdir(parents=True,exist_ok=True)
jar=folder/f"sayit-{mc}.jar"
paths=[str(jar.absolute()),str(work.absolute())]
with zipfile.ZipFile(jar) as z:
    vosk=next(s for s in z.namelist() if s.startswith("META-INF/jars/vosk-"))
    (work/"vosk.jar").write_bytes(z.read(vosk))
    paths.append(str((work/"vosk.jar").absolute()))
for library in version["libraries"]:
    if library["name"].startswith(("net.java.dev.jna:jna:","com.google.code.gson:gson:")):
        a=library["downloads"]["artifact"]
        data=fetch(a["url"])
        assert hashlib.sha1(data).hexdigest()==a["sha1"]
        file=work/Path(a["path"]).name
        file.write_bytes(data)
        paths.append(str(file.absolute()))
idx=next(i for i,p in enumerate(m["files"]) if p["role"]=="model")
(work/"voice").mkdir(exist_ok=True)
shutil.copyfile(folder/"validation-cache"/f"payload-{idx}.bin",work/"voice"/m["files"][idx]["name"])
cp=os.pathsep.join(paths)
subprocess.run(["javac","-proc:none","-encoding","UTF-8","-cp",cp,"-d",str(work),"scripts/NativeSmoke.java"],check=True)
subprocess.run(["java","--enable-native-access=ALL-UNNAMED","-cp",cp,"com.darkkyoung.sayit.NativeSmoke"],cwd=work,check=True)
