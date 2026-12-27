package com.darkkyoung.sayit;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.resources.Identifier;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.GameType;

public final class PerfGameTest implements FabricClientGameTest {
    static volatile Sample sample;
    static long tickAt;
    static Sample tickSample;
    static class Sample {
        final String name;
        final long begin=System.nanoTime();
        long lastFrame;
        final List<Double> frames=new ArrayList<>(), ticks=new ArrayList<>(), rss=new ArrayList<>(), heap=new ArrayList<>();
        final AtomicInteger guides=new AtomicInteger();
        final AtomicLong firstGuide=new AtomicLong();
        int sent, removed;
        Sample(String name){this.name=name;}
        synchronized void frame(){
            long now=System.nanoTime();if(lastFrame!=0)frames.add((now-lastFrame)/1e6);lastFrame=now;
        }
        synchronized void tick(long elapsed){ticks.add(elapsed/1e6);}
        void memory(){
            try{
                for(String line:Files.readAllLines(Path.of("/proc/self/status")))if(line.startsWith("VmRSS:"))
                    rss.add(Double.parseDouble(line.trim().split("\\s+")[1])/1024);
            }catch(Exception ex){throw new RuntimeException(ex);}
            var r=Runtime.getRuntime();heap.add((r.totalMemory()-r.freeMemory())/1048576.0);
        }
        static double mean(List<Double> a){return a.stream().mapToDouble(x->x).average().orElse(0);}
        static double p95(List<Double> a){return a.stream().sorted().skip(Math.max(0,(long)Math.ceil(a.size()*.95)-1)).findFirst().orElse(0.0);}
        synchronized void report(){
            var m=new LinkedHashMap<String,Object>();
            m.put("phase",name);m.put("frames",frames.size());m.put("ticks",ticks.size());
            m.put("fps",mean(frames)==0?0:1000/mean(frames));m.put("p95_frame_ms",p95(frames));
            m.put("mean_mspt",mean(ticks));m.put("p95_mspt",p95(ticks));m.put("max_mspt",ticks.stream().mapToDouble(x->x).max().orElse(0));
            m.put("rss_avg_mib",mean(rss));m.put("rss_peak_mib",rss.stream().mapToDouble(x->x).max().orElse(0));
            m.put("heap_avg_mib",mean(heap));m.put("sent",sent);m.put("guides",guides.get());m.put("removed",removed);
            m.put("first_guide_ms",firstGuide.get()==0?-1:(firstGuide.get()-begin)/1e6);
            System.out.println("PERF_JSON "+new com.google.gson.Gson().toJson(m));
        }
    }
    static void profile(String name,boolean collect)throws Exception{
        var jcmd=Path.of(System.getProperty("java.home"),"bin","jcmd").toString();
        var pid=Long.toString(ProcessHandle.current().pid());
        if(collect){
            var gc=new ProcessBuilder(jcmd,pid,"GC.run").redirectErrorStream(true).start();
            String out=new String(gc.getInputStream().readAllBytes());
            if(gc.waitFor()!=0)throw new IllegalStateException(out);
        }
        var heap=java.lang.management.ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        var m=new LinkedHashMap<String,Object>();
        m.put("phase",name);m.put("heap_used_mib",heap.getUsed()/1048576.0);
        m.put("heap_committed_mib",heap.getCommitted()/1048576.0);
        for(String line:Files.readAllLines(Path.of("/proc/self/smaps_rollup"))){
            String[] a=line.strip().split("\\s+");
            if(a.length>=2&&Set.of("Rss:","Pss:","Private_Dirty:","Anonymous:").contains(a[0]))
                m.put(a[0].replace(":","").toLowerCase()+"_mib",Long.parseLong(a[1])/1024.0);
        }
        System.out.println("MEMORY_JSON "+new com.google.gson.Gson().toJson(m));
        var proc=new ProcessBuilder(jcmd,pid,"VM.native_memory","summary","scale=KB").redirectErrorStream(true).start();
        String out=new String(proc.getInputStream().readAllBytes());
        if(proc.waitFor()!=0 || !out.contains("Total:"))throw new IllegalStateException(out);
        System.out.println("NMT_BEGIN "+name+"\n"+out+"NMT_END "+name);
    }
    static final AtomicBoolean tracking=new AtomicBoolean();
    static final AtomicInteger total=new AtomicInteger(), entities=new AtomicInteger(), live=new AtomicInteger(), peak=new AtomicInteger(), lastSpawn=new AtomicInteger(), invalidAge=new AtomicInteger();
    static void send(Names.Match match){ClientPlayNetworking.send(new VoiceRequest(List.of(match)));}
    static Microphone microphone()throws Exception{
        var entry=FabricLoader.getInstance().getEntrypoints("client",ClientModInitializer.class).stream()
            .filter(e->e instanceof SayItClient).findFirst().orElseThrow();
        var f=SayItClient.class.getDeclaredField("mic");f.setAccessible(true);return (Microphone)f.get(entry);
    }
    static boolean hybrid(Microphone mic)throws Exception{
        var f=Microphone.class.getDeclaredField("assisted");f.setAccessible(true);return f.getBoolean(mic);
    }
    static Sample start(String name){var s=new Sample(name);sample=s;s.memory();return s;}
    static void rest(ClientGameTestContext ctx, Sample s,int n){for(int i=0;i<n;i+=10){ctx.waitTicks(Math.min(10,n-i));s.memory();}}
    static void stop(){sample=null;}
    public void runTest(ClientGameTestContext ctx){
        try{
            var path=FabricLoader.getInstance().getConfigDir().resolve("sayit");
            Files.createDirectories(path);
            try(var stream=Files.list(Path.of(System.getenv("BENCH_ROOT"),"models"))){
                for(var p:stream.toList())if(!Files.exists(path.resolve(p.getFileName())))Files.createSymbolicLink(path.resolve(p.getFileName()),p.toAbsolutePath());
            }
            PerfCapture.configure();
            var mic=microphone();
            HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("sayit-gametest","perf"),(g)->{var s=sample;if(s!=null)s.frame();});
            ServerTickEvents.START_SERVER_TICK.register(server->{tickSample=sample;tickAt=System.nanoTime();});
            ServerTickEvents.END_SERVER_TICK.register(server->{if(tickSample!=null&&tickSample==sample)tickSample.tick(System.nanoTime()-tickAt);});
            ServerEntityEvents.ENTITY_LOAD.register((e,w)->{
                if(tracking.get() && e instanceof ItemEntity item && DropScope.isVoiceDrop(item) && item.getItem().is(Items.GOLD_BLOCK)){
                    total.addAndGet(item.getItem().getCount());entities.incrementAndGet();
                    peak.accumulateAndGet(live.incrementAndGet(),Math::max);
                    lastSpawn.set(w.getServer().getTickCount());
                    int age=((com.darkkyoung.sayit.mixin.VoiceDropAge)item).sayit$getAge();
                    if(age<DropScope.VOICE_DROP_AGE||age>DropScope.VOICE_DROP_AGE+2)invalidAge.incrementAndGet();
                }
            });
            ServerEntityEvents.ENTITY_UNLOAD.register((e,w)->{
                if(tracking.get() && e instanceof ItemEntity item && DropScope.isVoiceDrop(item) && item.getItem().is(Items.GOLD_BLOCK))live.decrementAndGet();
            });
            SayItClient.guideObserver=result->{var s=sample;if(s!=null){s.guides.incrementAndGet();s.firstGuide.compareAndSet(0,System.nanoTime());}};
            ctx.runOnClient(mc->{mc.options.enableVsync().set(false);mc.options.framerateLimit().set(260);
                mc.options.renderDistance().set(6);mc.options.simulationDistance().set(5);});
            profile("before_world",true);
            try(var world=ctx.worldBuilder().create()){
                world.getConnection().waitForChunksRender();
                ctx.waitForScreen(ChallengeScreen.class);
                for(int i=0;i<240&&!mic.prepared()&&!mic.preparationFailed();i++)ctx.waitTicks(10);
                System.out.println("PERF_PREFLIGHT prepared="+mic.prepared()+" hybrid="+hybrid(mic)+" error="+mic.error());
                if(!mic.prepared())throw new AssertionError("Voice preflight failed: "+mic.error());
                ctx.runOnClient(mc->{for(String key:List.of("setup","64","both","drops-on","clear-off","time-off","confirm"))
                    ClientPlayNetworking.send(new Request("!"+key));
                });
                ctx.waitTicks(100);
                ctx.waitFor(mc->mc.gui.screen()==null);
                System.out.println("PERF_MIC ready="+mic.ready()+" hybrid="+hybrid(mic)+" mode="+mic.mode()+" error="+mic.error()+" capture_reads="+PerfCapture.reads.get());
                world.getServer().runOnServer(server->{
                    var p=server.getPlayerList().getPlayers().getFirst();p.getAbilities().invulnerable=true;
                    if(p.gameMode.getGameModeForPlayer()!=GameType.SURVIVAL)throw new AssertionError("Game did not start");
                });
                ctx.waitTicks(60);
                var idle=start("idle");rest(ctx,idle,100);stop();idle.report();
                profile("idle_raw",false);profile("idle_gc",true);
                AtomicReference<BlockPos> pos=new AtomicReference<>();
                AtomicReference<ItemEntity> ordinary=new AtomicReference<>();
                AtomicInteger startedTick=new AtomicInteger(), finishTick=new AtomicInteger(), voiceRemaining=new AtomicInteger();
                world.getServer().runOnServer(server->{
                    var p=server.getPlayerList().getPlayers().getFirst();
                    var base=p.blockPosition().offset(-16,6,-16);pos.set(base);
                    for(int x=0;x<32;x++)for(int y=0;y<8;y++)for(int z=0;z<32;z++)
                        p.level().setBlock(base.offset(x,y,z),Blocks.GOLD_BLOCK.defaultBlockState(),2);
                    // Separate ordinary drop, immune to player pickup. Its normal age must remain.
                    var item=new ItemEntity(p.level(),base.getX()+2,base.getY()+10,base.getZ()+2,new ItemStack(Items.DIAMOND));
                    item.setPickUpDelay(32767);item.setNoGravity(true);item.setDeltaMovement(0,0,0);
                    p.level().addFreshEntity(item);ordinary.set(item);
                });
                ctx.waitTicks(60);world.getConnection().waitForChunksRender();
                tracking.set(true);
                world.getServer().runOnServer(server->startedTick.set(server.getTickCount()));
                var dense=start("drops_on");dense.sent=1;
                ctx.runOnClient(mc->send(new Names.Match("금 블록",List.of("minecraft:gold_block"))));
                // Fixed window with identical workload, independent of completion speed.
                rest(ctx,dense,360);stop();
                world.getServer().runOnServer(server->{
                    var p=server.getPlayerList().getPlayers().getFirst();var base=pos.get();
                    for(int x=0;x<32;x++)for(int y=0;y<8;y++)for(int z=0;z<32;z++)
                        if(p.level().getBlockState(base.offset(x,y,z)).isAir())dense.removed++;
                    finishTick.set(server.getTickCount());
                });
                dense.report();
                var result=new LinkedHashMap<String,Object>();
                result.put("removed",dense.removed);result.put("drop_units",total.get());result.put("spawned_entities",entities.get());
                result.put("peak_live_entities",peak.get());result.put("last_drop_tick",lastSpawn.get()-startedTick.get());
                result.put("age_errors",invalidAge.get());result.put("sample_ticks",finishTick.get()-startedTick.get());
                System.out.println("DROPS_JSON "+new com.google.gson.Gson().toJson(result));
                if(dense.removed!=8192||total.get()!=8192||invalidAge.get()!=0||dense.guides.get()!=1)
                    throw new AssertionError("Incomplete dense drop fixture or incorrect loot/age: "+result);
                profile("after_drops",false);
                // Wait a full 300 server ticks beyond the last spawn, not 15 wall-clock seconds.
                for(int i=0;i<40;i++){
                    AtomicBoolean done=new AtomicBoolean();
                    world.getServer().runOnServer(server->done.set(server.getTickCount()-lastSpawn.get()>=320));
                    if(done.get())break;
                    ctx.waitTicks(10);
                }
                world.getServer().runOnServer(server->{
                    var p=server.getPlayerList().getPlayers().getFirst();
                    var bb=new net.minecraft.world.phys.AABB(pos.get()).inflate(64);
                    voiceRemaining.set(p.level().getEntities((net.minecraft.world.entity.Entity)null,bb,
                        e->e instanceof ItemEntity item&&DropScope.isVoiceDrop(item)).size());
                    if(ordinary.get().isRemoved()||DropScope.isVoiceDrop(ordinary.get()))throw new AssertionError("Ordinary drop expired or tagged");
                    if(server.getTickCount()-lastSpawn.get()<300)throw new AssertionError("Expiration window too short");
                });
                System.out.println("EXPIRY_JSON "+new com.google.gson.Gson().toJson(Map.of("voice_remaining",voiceRemaining.get(),"ordinary_alive",!ordinary.get().isRemoved())));
                if(voiceRemaining.get()!=0)throw new AssertionError("Voice drops persisted: "+voiceRemaining.get());
                profile("expired_raw",false);profile("expired_gc",true);
                System.out.println("PERF_COMPLETE");
            }
        }catch(Exception e){throw new RuntimeException(e);}
    }
}
