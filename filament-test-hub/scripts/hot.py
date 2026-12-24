"""Build a small code-only update from the actual staged JARs. All other
entries (including mixins, resources and libraries) form the compatibility key."""
import hashlib, json, zipfile, io
from pathlib import Path

def digest(data):
    return hashlib.sha256(data).hexdigest()

def build(root,mods):
    lock=json.loads((root/"sources.json").read_text())
    meta=dict(tag="filament-hub-26.4-"+lock["fingerprint"],versions={},classes={},fixed={})
    with zipfile.ZipFile(root/"filament-hot.zip","w",zipfile.ZIP_DEFLATED) as patch:
        for mode in ("sayit","bountyhunter","beddefense"):
            with zipfile.ZipFile(next(mods.glob(mode+"-*.jar"))) as jar:
                for name in sorted(jar.namelist()):
                    if name.endswith("/"):continue
                    data=jar.read(name)
                    if name.endswith(".jar"):
                        with zipfile.ZipFile(io.BytesIO(data)) as nested:
                            data=json.dumps({k:digest(nested.read(k)) for k in nested.namelist() if not k.endswith("/")},sort_keys=True).encode()
                    if name=="fabric.mod.json":
                        parsed=json.loads(data)
                        meta["versions"][mode]=parsed.pop("version").replace("-hub.1+26.4","+26.4")
                        data=json.dumps(parsed,sort_keys=True).encode()
                    if name.startswith("com/darkkyoung/"+mode+"/") and name.endswith(".class") and "/mixin/" not in name:
                        patch.writestr(name,data)
                        meta["classes"][name]=digest(data)
                    else:
                        meta["fixed"][mode+"/"+name]=digest(data)
        meta["fixed"]["hub"]=lock["hubCommit"]
        meta["fixed"]["api"]=digest(next(mods.glob("fabric-api-*.jar")).read_bytes())
        meta["fixed"]=digest(json.dumps(meta["fixed"],sort_keys=True).encode())
        index=json.dumps(meta,sort_keys=True).encode()
        patch.writestr("index.json",index)
    with zipfile.ZipFile(next(mods.glob("filamenthub-*.jar")),"a",zipfile.ZIP_DEFLATED) as jar:
        jar.writestr("filament-index.json",index)
    (root/"core/src/main/resources/filament-index.json").write_bytes(index)
    print("Hot reload index:",len(meta["classes"]),meta["versions"])
