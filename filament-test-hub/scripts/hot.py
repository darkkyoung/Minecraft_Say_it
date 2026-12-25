"""Build an authenticated v2 code/asset snapshot from the actual staged JARs.

Keep core, dependencies, mixins, non-client resources and metadata immutable in
an update session. Client resources are versioned separately from code.
"""
import hashlib, json, zipfile, io, subprocess, re
from pathlib import Path

def digest(data):
    return hashlib.sha256(data).hexdigest()

def startup_signatures(jar, classes):
    """Fingerprint initialization (not event callback bodies). Existing static
    initializers and registry/event wiring cannot be replayed by HotSwap."""
    names=[name[:-6].replace("/",".") for name in classes]
    lines=subprocess.check_output(["javap","-p","-c","-classpath",str(jar),*names],text=True).splitlines()
    result={}
    cls=None; header=None; body=[]
    def finish():
        if not cls or not header:return
        content="\n".join(body)
        if header=="static {};" or re.search(r"\bonInitialize(?:Client|Server)?\(",header) or re.search(
                r"(?:net/fabricmc/[^\s.]*|net/minecraft/core/Registry)\.[^\s:]*register",content):
            # Ignore constant pool slot renumbering, retain resolved targets,
            # literal values and bytecode/control-flow offsets.
            normalized=re.sub(r"#\d+", "#", content)
            result.setdefault(cls,[]).append(header+"\n"+normalized)
    for line in lines:
        if line.startswith("Compiled from") or line=="}":
            finish();header=None;body=[]
            if line=="}":cls=None
            continue
        match=re.search(r"\b(?:class|interface|enum) (com\.darkkyoung\.[^\s<{]+)",line) if not line.startswith(" ") else None
        if match:cls=match.group(1).replace(".","/")+".class";header=None;body=[];continue
        if cls and line.startswith("  ") and not line.startswith("   ") and line.endswith(";"):
            finish();header=line.strip();body=[]
        elif header:body.append(line)
    finish()
    return {k:digest("\n".join(v).encode()) for k,v in result.items()}


def build(root,mods):
    lock=json.loads((root/"sources.json").read_text())
    meta=dict(schema=2,tag="filament-hub-26.4-"+lock["fingerprint"],versions={},classes={},assets={},startup={},fixed={})
    with zipfile.ZipFile(root/"filament-hot.zip","w",zipfile.ZIP_DEFLATED) as patch:
        for mode in ("sayit","bountyhunter","beddefense"):
            jar_path=next(mods.glob(mode+"-*.jar"))
            own=[]
            with zipfile.ZipFile(jar_path) as jar:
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
                        own.append(name)
                    elif name.startswith("assets/"+mode+"/"):
                        if name in meta["assets"]:raise RuntimeError("Duplicate asset: "+name)
                        patch.writestr(name,data)
                        meta["assets"][name]=digest(data)
                    else:
                        meta["fixed"][mode+"/"+name]=digest(data)
            meta["startup"].update(startup_signatures(jar_path,own))
        meta["fixed"]["hub"]=lock["hubCommit"]
        meta["fixed"]["api"]=digest(next(mods.glob("fabric-api-*.jar")).read_bytes())
        meta["fixed"]=digest(json.dumps(meta["fixed"],sort_keys=True).encode())
        index=json.dumps(meta,sort_keys=True).encode()
        patch.writestr("index.json",index)
    with zipfile.ZipFile(next(mods.glob("filamenthub-*.jar")),"a",zipfile.ZIP_DEFLATED) as jar:
        jar.writestr("filament-index.json",index)
    (root/"core/src/main/resources/filament-index.json").write_bytes(index)
    print("Hot reload v2 index:",len(meta["classes"]),"classes,",len(meta["assets"]),"assets",meta["versions"])
