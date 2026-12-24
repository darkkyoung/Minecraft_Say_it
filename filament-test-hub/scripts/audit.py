"""Reject unexpected new integration surfaces until reviewed for mode isolation."""
import json,re
from pathlib import Path
from collections import Counter

HOOK=re.compile(r"\b(?:\w*(?:Events|Callback)\.[\w.]+\.register|\w+Events\.[\w.]+\.register|(?:Server|Client)PlayNetworking\.registerGlobalReceiver|HudElementRegistry\.(?:add\w*|attach\w*)|KeyMappingHelper\.registerKeyMapping)\s*\(")
INJECT=re.compile(r"@(?:Inject|Redirect|Modify\w+|Wrap\w+|Overwrite)\b")

def inventory(root):
    inv={}
    for p in sorted((root/"src").rglob("*.java")):
        found=Counter(re.sub(r"\s*\($","",m.group()) for m in HOOK.finditer(p.read_text()))
        if "/mixin/" in p.as_posix():
            found.update(INJECT.findall(p.read_text()))
        if found:inv[p.relative_to(root).as_posix()]=dict(found)
    for p in sorted((root/"src").rglob("*.mixins.json")):
        inv[p.relative_to(root).as_posix()]=json.loads(p.read_text())
    for p in sorted((root/"src").rglob("fabric.mod.json")):
        d=json.loads(p.read_text())
        inv[p.relative_to(root).as_posix()]={k:d.get(k) for k in ("entrypoints","mixins")}
    return inv

def verify(key,root):
    expected=json.loads(Path(__file__).with_name("hook-baseline.json").read_text())[key]
    current=inventory(root)
    if current!=expected:
        paths=sorted(p for p in expected.keys()|current.keys() if expected.get(p)!=current.get(p))
        raise RuntimeError(f"{key}: new/changed integration surface needs adapter review: {paths}")

if __name__=="__main__":
    import sys
    root=Path(sys.argv[1])
    print(json.dumps({k:inventory(root/k) for k in ("bh","bd","si")},indent=2,sort_keys=True))
