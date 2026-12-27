"""Resolve a stable target in a temporary Actions checkout. Never edit the default branch."""
import hashlib
import json
import os
from pathlib import Path
import re
import time
import urllib.request
import xml.etree.ElementTree as ET

REPO = "darkkyoung/Minecraft_Say_it"
MC = r"[0-9]{2,3}\.[0-9]{1,3}(?:\.[0-9]{1,3})?"
VERSION = r"[0-9]+\.[0-9]+\.[0-9]+"

def fetch(url):
    for n in range(3):
        try:
            req = urllib.request.Request(url, headers={"User-Agent":"SayIt-Build/1"})
            with urllib.request.urlopen(req, timeout=90) as r:
                if not r.url.startswith("https://"):
                    raise ValueError("Expected HTTPS")
                return r.read()
        except OSError:
            if n==2:
                raise
            time.sleep(2**n)

def metadata(url):
    return json.loads(fetch(url))

def properties():
    return dict(line.split("=",1) for line in Path("gradle.properties").read_text().splitlines()
                if "=" in line and not line.startswith("#"))

def release(index, requested):
    mc=requested or index["latest"]["release"]
    if not re.fullmatch(MC,mc):
        raise ValueError("Not a stable Java release")
    for v in index["versions"]:
        if v["id"]==mc and v["type"]=="release":
            return v
    raise ValueError("Unknown Minecraft release")

def number(v):
    return tuple(map(int,v.split("+")[0].split(".")))

def choose(mc,loaders,apis):
    ls=[v["loader"]["version"] for v in loaders if v["loader"]["stable"]
        and re.fullmatch(VERSION,v["loader"]["version"])]
    matches=[v for v in apis if re.fullmatch(VERSION+r"\+"+re.escape(mc),v)]
    if not matches or not ls:
        raise ValueError("No matching Fabric Loader/API yet. Will retry on the next scheduled run.")
    return max(ls,key=number),max(matches,key=number)

def published(mc, mod_version=None):
    for page in range(1,11):
        items=metadata(f"https://api.github.com/repos/{REPO}/releases?per_page=100&page={page}")
        for r in items:
            if r["draft"] or r["prerelease"] or not r["tag_name"].startswith("stable-mc"+mc+"-"):
                continue
            if mod_version and r.get("name") != f"Say It! {mod_version} · Minecraft {mc}":
                continue
            files={a["name"] for a in r["assets"] if a["state"]=="uploaded"}
            if {"manifest.json",f"sayit-{mc}.jar","fabric-profile.json","SHA256SUMS.txt"} <= files:
                return True
        if len(items)<100:
            break
    return False

def main():
    props=properties()
    mode=os.environ.get("GITHUB_EVENT_NAME","local")
    requested=os.environ.get("MC","").strip()
    if mode in ("push","pull_request"):
        requested=props["minecraft_version"]
    v=release(metadata("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"),requested)
    mc=v["id"]
    with open(os.environ["GITHUB_OUTPUT"],"a") as fp:
        print("mc="+mc,file=fp)
        if mode=="schedule" and published(mc, props["version"]):
            print("skip=true",file=fp)
            print("Already delivered",mc)
            return
        raw=fetch(v["url"])
        if hashlib.sha1(raw).hexdigest()!=v["sha1"]:
            raise ValueError("Invalid Mojang version metadata")
        java=int(json.loads(raw)["javaVersion"]["majorVersion"])
        if not 25<=java<=35:
            raise ValueError("Review Java toolchain for "+mc)
        loader,api=props["loader_version"],props["fabric_api_version"]
        if mc!=props["minecraft_version"]:
            loaders=metadata("https://meta.fabricmc.net/v2/versions/loader/"+mc)
            versions=ET.fromstring(fetch("https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/maven-metadata.xml"))
            loader,api=choose(mc,loaders,[node.text for node in versions.findall("./versioning/versions/version")])
        values=dict(minecraft_version=mc,loader_version=loader,fabric_api_version=api,java_version=str(java))
        path=Path("gradle.properties")
        source=path.read_text()
        for key,value in values.items():
            source,changed=re.subn("^"+key+"=.*$",key+"="+value,source,flags=re.M)
            if changed!=1:
                raise ValueError("Missing or duplicate "+key)
        path.write_text(source)
        print("java="+str(java),file=fp)
        print("skip=false",file=fp)
        print(values)

if __name__=="__main__":
    main()
