"""Apply isolated, fail-closed adapters to exact resolved source snapshots, never upstream."""
from pathlib import Path
import argparse, json, re, subprocess
from resolve import STREAMS, SHA
from audit import verify

HUB="com.darkkyoung.filamenthub.ModeGate"
KEYS="com.darkkyoung.filamenthub.HubKeys"
class Stage:
    def __init__(self, root, slug, sha):
        self.root=root
        self.slug=slug
        if subprocess.check_output(["git","rev-parse","HEAD"],cwd=root,text=True).strip()!=sha:
            raise RuntimeError("Mismatched pinned SHA: "+str(root))
        self.src=root/"src/main/java/com/darkkyoung"/slug
        self.guard=f'if(!{HUB}.active("{slug}"))'
    def file(self,path):
        return self.src/path
    def replace(self,path,old,new,count=1):
        p=self.file(path); s=p.read_text()
        if s.count(old)!=count: raise RuntimeError(f"{p}: expected {count} occurrences of {old!r}, got {s.count(old)}")
        p.write_text(s.replace(old,new))
    def after(self,path,anchor,replacement="return;"):
        self.replace(path,anchor,anchor+"\n            "+self.guard+" "+replacement)
    def lambdas(self,path,pattern,count,neutral="return;"):
        p=self.file(path); s=p.read_text()
        s,n=re.subn(pattern,lambda m:m.group(0)+" "+self.guard+" "+neutral+" ",s)
        if n!=count: raise RuntimeError(f"{p}: pattern {pattern}: expected {count}, got {n}")
        p.write_text(s)
    def ref(self,path,old,new):
        self.replace(path,old,new)
    def hud(self,path,ref):
        self.replace(path,ref,f"g->{{if({HUB}.active(\"{self.slug}\")) {ref.replace('::','.')}(g);}}")
    def keys(self,path,bindings):
        p=self.file(path); s=p.read_text()
        for name,code in bindings.items():
            pattern=r'KeyMappingHelper\.registerKeyMapping\(new KeyMapping\("'+re.escape(name)+r'",\s*InputConstants\.KEY_'+code+r',\s*[^)]+\)\)'
            s,n=re.subn(pattern,KEYS+"."+code.lower()+"()",s)
            if n!=1: raise RuntimeError(f"key {name}: {n}")
        p.write_text(s)
    def mixins(self):
        # Gate all injections. Accessor/invoker-only mixins do not change gameplay.
        counts=0
        for p in sorted((self.src/"mixin").glob("*.java")):
            s=p.read_text()
            pattern=r'(private void (?:'+self.slug+r'\$)\w+\s*\([^{}]*?\)\s*\{)'
            def gate(m):
                nonlocal counts
                counts+=1
                if "Operation<Void> original" in m.group(0):
                    return m.group(0)+" "+self.guard+" { original.call(graphics); return; } "
                return m.group(0)+" "+self.guard+" return; "
            # SayIt uses a different handler naming convention; handle separately below.
            s=re.sub(pattern,gate,s)
            p.write_text(s)
        return counts
    def finish(self,core):
        for changed in subprocess.check_output(["git","diff","--name-only","-z"],cwd=self.root).decode().split("\0"):
            if changed.endswith(".java"):
                path=self.root/changed
                path.write_text("\n".join(line.rstrip() for line in path.read_text().splitlines())+"\n")
        props=self.root/"gradle.properties"
        s=props.read_text()
        settings=dict(line.split("=",1) for line in s.splitlines() if "=" in line and not line.startswith("#"))
        for key, value in {"minecraft_version":"26.4","loader_version":"0.20.1","fabric_api_version":"0.169.3+26.4"}.items():
            if settings.get(key)!=value: raise RuntimeError(f"{self.slug}: incompatible {key}: {settings.get(key)}")
        original=settings["version"]
        if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+(?:-[A-Za-z0-9.-]+)?(?:\+26\.4)?",original) or "-hub." in original:
            raise RuntimeError("Unexpected upstream version: "+original)
        version=original.removesuffix("+26.4")+"-hub.1+26.4"
        s,n=re.subn(r"^version=(.*)$",lambda m:"version="+m[1].replace("+26.4","")+"-hub.1"+("" if self.slug=="sayit" else "+26.4"),s,flags=re.M)
        assert n==1
        props.write_text(s)
        self.version=version
        m=self.root/"src/main/resources/fabric.mod.json"
        # Unexpanded template values remain strings; preserve the project metadata.
        data=json.loads(m.read_text())
        data["name"]+=" (FILAMENT test)"
        data["depends"]["filamenthub"]="=2.0.0+26.4"
        m.write_text(json.dumps(data,ensure_ascii=False,indent=2)+"\n")
        with (self.root/"build.gradle").open("a") as f:
            f.write("\n// Test hub adapter only\ndependencies { compileOnly files("+json.dumps(str(core.resolve()))+") }\n")

def bounty(t):
    p="fabric/BountyServer.java"
    t.after(p,"ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity,source,amount)->{","return true;")
    t.lambdas(p,r'ServerPlayNetworking\.registerGlobalReceiver\([^\n]+,\s*\(packet, context\) -> \{',2)
    for method in ["load","tickLobby","tickCountdown","tickGame","tickTracking","tickTravel","tickLucky","cancelCountdown"]:
        t.ref(p,"BountyServer::"+method,f"server->{{if({HUB}.active(\"bountyhunter\")) {method}(server);}}")
    for method in ["purchase","applyTiers"]:
        t.ref(p,f"(packet, context) -> {method}(context.player(), packet)",f"(packet, context)->{{if({HUB}.active(\"bountyhunter\")) {method}(context.player(), packet);}}")
    t.lambdas(p,r'ServerLifecycleEvents\.(?:BEFORE_SAVE|AFTER_SAVE|SERVER_STOPPING)\.register\([^\n]*?->\s*\{',4)
    t.after(p,"ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {")
    # disconnect/stop handlers always clean old active sessions; inactive mode has no state.
    t.after("fabric/BountyCommands.java","CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {")
    p="client/BountyClient.java"
    t.keys(p,{"key.bountyhunter.guide":"B","key.bountyhunter.editor":"U","key.bountyhunter.shop":"N"})
    t.after(p,"ClientTickEvents.END_CLIENT_TICK.register(client -> {")
    t.hud(p,"BountyHud::render")
    # Suppress cross-mode direct interactions and vanilla boss overlay shifts.
    assert t.mixins()==2

def bed(t):
    p="BedDefense.java"
    t.after(p,"ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {")
    t.ref(p,"(previous,converted,context)->RaidManager.onConversion(previous,converted)",
          f"(previous,converted,context)->{{if({HUB}.active(\"beddefense\")) RaidManager.onConversion(previous,converted);}}")
    for c in ["RaidManager","SpawnBedGlow"]:
        t.ref(p,c+"::onLoad",f"(entity,level)->{{if({HUB}.active(\"beddefense\")) {c}.onLoad(entity,level);}}")
    t.after(p,"ServerEntityEvents.ENTITY_UNLOAD.register((entity,level)->{")
    t.after(p,"CommandRegistrationCallback.EVENT.register((dispatcher, context, selection) -> {")
    t.after(p,"ServerTickEvents.START_SERVER_TICK.register(server->{")
    t.after(p,"ServerTickEvents.END_SERVER_TICK.register(server -> {")
    t.after("ChallengeMenu.java","server.execute(() -> {")
    t.after("ChallengeLifecycle.java","ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer,newPlayer,alive)->{")
    t.after("SpawnBedPrototype.java","PlayerBlockBreakEvents.BEFORE.register((world,player,pos,state,entity)->{","return true;")
    t.after("SpawnBedPrototype.java","public static InteractionResult onUse(net.minecraft.world.entity.player.Player player,Level world,InteractionHand hand,BlockHitResult hit){","return InteractionResult.PASS;")
    p="client/BedDefenseClient.java"
    t.hud(p,"BedDefenseHud::render"); t.hud(p,"HorrorCues::render")
    # While disconnected, always let vanilla client cleanup run.
    t.after(p,"ClientTickEvents.END_CLIENT_TICK.register(client -> {","{if(client.level!=null) return;}")
    assert t.mixins()==18
    t.after("mixin/HardcoreHeartsMixin.java","private boolean beddefense$hardcore(boolean vanilla){","return vanilla;")
    t.after("mixin/BossBarLayoutMixin.java","private int beddefense$reserveTop(int vanilla){","return vanilla;")

def say(t):
    # The standalone launcher installs Vosk separately; an isolated hub profile
    # has no such model. Old updater clients must also be able to repair it.
    t.replace("ModelFiles.java", 'if (!Files.isRegularFile(zip)) throw new IOException("런처에서 음성 모델을 설치해 주세요.");',
              'if (!Files.isRegularFile(zip)) HubVoiceModel.install(root,zip);')
    adapter=Path(__file__).resolve().parent.parent/"adapters/HubVoiceModel.java"
    destination=t.file("HubVoiceModel.java")
    if destination.exists(): raise RuntimeError("Existing HubVoiceModel adapter")
    destination.write_text(adapter.read_text())
    probe=t.file("HubReloadProbe.java")
    if probe.exists():raise RuntimeError("Existing reload probe")
    probe.write_text(adapter.with_name("HubReloadProbe.java").read_text())
    # The live short-syllable decoder is part of Vosk. Do not implicitly
    # download the optional 239 MB hybrid model on a new test profile.
    t.replace("VoicePreference.java", "catch(IOException ex) { return true; }", "catch(IOException ex) { return false; }")
    t.replace("Microphone.java", 'error="마이크 오류"; errorAt=System.nanoTime();',
              'error=ex instanceof java.io.IOException ? "음성 모델 오류" : "마이크 오류"; errorAt=System.nanoTime();')
    p="SayIt.java"
    t.after(p,"ServerPlayNetworking.registerGlobalReceiver(Request.TYPE,(request,ctx)->{")
    t.ref(p,"(request,ctx)->submitVoice(ctx.player(),request.matches())",
          f"(request,ctx)->{{if({HUB}.active(\"sayit\"))submitVoice(ctx.player(),request.matches());}}")
    t.after(p,"ServerPlayConnectionEvents.JOIN.register((handler,sender,server)->server.execute(()->{")
    t.ref(p,"this::tick",f"server->{{if({HUB}.active(\"sayit\"))tick(server);}}")
    p="SayItClient.java"
    t.keys(p,{"key.sayit.mic":"V","key.sayit.push":"B","key.sayit.editor":"U"})
    t.hud(p,"voiceHud::render");t.hud(p,"infoHud::render")
    t.replace(p,"ClientCommandRegistrationCallback.EVENT.register((dispatcher,context)->\n            dispatcher.register", "ClientCommandRegistrationCallback.EVENT.register((dispatcher,context)->{"+t.guard+" return;\n            dispatcher.register")
    t.replace(p,'.executes(c->erase(StringArgument.getString(c,"block")))))));','.executes(c->erase(StringArgument.getString(c,"block"))))));});')
    t.after(p,"ClientTickEvents.END_CLIENT_TICK.register(game->{")
    # DropScope is only armed by the active server's Sweep. Still gate both injected handlers.
    p=t.file("mixin/CascadeDrops.java")
    s=p.read_text()
    s,n=re.subn(r'(private (?:static )?void [\w$]+\([^{}]*?\)\s*\{)',lambda m:m[0]+" "+t.guard+" return; ",s)
    if n!=2: raise RuntimeError("SayIt injection count "+str(n))
    p.write_text(s)

def main():
    ap=argparse.ArgumentParser();ap.add_argument("--sources",type=Path,required=True);ap.add_argument("--core",type=Path,required=True)
    ap.add_argument("--lock",type=Path,required=True)
    args=ap.parse_args()
    lock=json.loads(args.lock.read_text())
    if lock["minecraft"]!="26.4" or set(lock["sources"])!=set(STREAMS): raise RuntimeError("Invalid source lock")
    expected={}
    for directory,(repo,branch,slug) in STREAMS.items():
        source=lock["sources"][directory]
        sha=source["sha"]
        if source["repo"]!=repo or source["slug"]!=slug or source["branch"] not in ({branch,"main"} if directory=="si" else {branch}) or not SHA.fullmatch(sha):
            raise RuntimeError("Invalid source: "+directory)
        t=Stage(args.sources/directory,slug,sha)
        verify(directory,args.sources/directory)
        {"bh":bounty,"bd":bed,"si":say}[directory](t)
        t.finish(args.core)
        expected[slug]=[str(args.sources/directory),t.version]
        print("STAGED",slug,sha,t.version)
    args.lock.with_name("expected.json").write_text(json.dumps(expected,indent=2)+"\n")
if __name__=="__main__":main()
