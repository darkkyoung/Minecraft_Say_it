"""Resolve exactly one compatible development head per component; never mutate upstream."""
import base64, hashlib, json, os, re, subprocess
from pathlib import Path

STREAMS = {
    "bh": ("darkkyoung/Minecraft_BountyHunter", "main", "bountyhunter"),
    "bd": ("darkkyoung/Minecraft_BedDefense", "mc/26.4", "beddefense"),
    "si": ("darkkyoung/Minecraft_Say_it", "voice-kws-real", "sayit"),
}
SHA = re.compile(r"[0-9a-f]{40}")
PREFIX = "filament-hub-26.4-"
ASSETS = {"filament-manifest.json", "filament-test-26.4.zip", "FILAMENT-Updater.zip"}

def command(*args):
    return subprocess.check_output(args, text=True).strip()

def head(repo, ref):
    name = "refs/heads/" + ref
    value = command("git", "ls-remote", "--exit-code", "https://github.com/" + repo + ".git", name)
    sha, actual = value.split()
    if actual != name or not SHA.fullmatch(sha):
        raise RuntimeError("Unexpected branch response: " + repo)
    return sha

def properties(repo, sha):
    payload=json.loads(command("gh","api",f"repos/{repo}/contents/gradle.properties?ref={sha}"))
    data=base64.b64decode(payload["content"]).decode()
    return dict(line.split("=",1) for line in data.splitlines() if "=" in line and not line.startswith("#"))

def version(props):
    value=props["version"].split("+")[0]
    match=re.fullmatch(r"(\d+)\.(\d+)\.(\d+)(?:-(.+))?",value)
    if not match:raise RuntimeError("Unexpected version: "+value)
    return tuple(map(int,match.groups()[:3])),match[4] is None

def main():
    sources = {key: dict(repo=repo, branch=branch, slug=slug, sha=head(repo, branch))
               for key, (repo, branch, slug) in STREAMS.items()}
    # Follow live KWS until the standalone main has caught up or superseded it.
    # Main's older stable build must never silently replace the live preview.
    preview=sources["si"]
    stable_sha=head(preview["repo"],"main")
    main_props=properties(preview["repo"],stable_sha)
    preview_props=properties(preview["repo"],preview["sha"])
    if main_props.get("minecraft_version")=="26.4" and version(main_props)>version(preview_props):
        sources["si"]={**preview,"branch":"main","sha":stable_sha}
    lock = {"schema": 1, "minecraft": "26.4", "hubCommit": command("git", "rev-parse", "HEAD"), "sources": sources}
    fingerprint = hashlib.sha256(json.dumps(lock,sort_keys=True,separators=(",",":")).encode()).hexdigest()
    lock["fingerprint"] = fingerprint
    Path("filament-test-hub/core/src/main/resources/filament-build.properties").write_text("fingerprint="+fingerprint+"\n")
    tag = PREFIX + fingerprint
    Path("filament-test-hub/sources.json").write_text(json.dumps(lock,indent=2)+"\n")
    # List published releases, not tags: drafts/incomplete releases never count as successful.
    releases = json.loads(command("gh", "api", "--paginate", "--slurp", f"repos/{os.environ['GITHUB_REPOSITORY']}/releases?per_page=100"))
    skip = any(r["tag_name"] == tag and not r["draft"] and
               ASSETS <= {a["name"] for a in r["assets"] if a["state"] == "uploaded"}
               for page in releases for r in page)
    with open(os.environ["GITHUB_OUTPUT"],"a") as fp:
        print("skip="+str(skip).lower(),file=fp)
        print("tag="+tag,file=fp)
        for key, src in sources.items():
            print(key+"="+src["sha"],file=fp)
    print(json.dumps(lock,indent=2))
    print("Already verified; no rebuild" if skip else "New candidate")
if __name__=="__main__":
    main()
