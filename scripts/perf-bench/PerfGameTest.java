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
            SayItClient.guideObserver=result->{var s=sample;if(s!=null){s.guides.incrementAndGet();s.firstGuide.compareAndSet(0,System.nanoTime());}};
            ctx.runOnClient(mc->{mc.options.enableVsync().set(false);mc.options.framerateLimit().set(260);
                mc.options.renderDistance().set(6);mc.options.simulationDistance().set(5);});
            try(var world=ctx.worldBuilder().create()){
                world.getConnection().waitForChunksRender();
                ctx.waitForScreen(ChallengeScreen.class);
                for(int i=0;i<240&&!mic.prepared()&&!mic.preparationFailed();i++)ctx.waitTicks(10);
                System.out.println("PERF_PREFLIGHT prepared="+mic.prepared()+" hybrid="+hybrid(mic)+" error="+mic.error());
                if(!mic.prepared())throw new AssertionError("Voice preflight failed: "+mic.error());
                ctx.runOnClient(mc->{for(String key:List.of("setup","64","both","drops-off","clear-off","time-off","confirm"))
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
                var idle=start("idle");rest(ctx,idle,200);stop();idle.report();
                AtomicReference<BlockPos> pos=new AtomicReference<>();
                world.getServer().runOnServer(server->{
                    var p=server.getPlayerList().getPlayers().getFirst();
                    var base=p.blockPosition().offset(-24,6,-24);pos.set(base);
                    for(int x=0;x<48;x++)for(int y=0;y<16;y++)for(int z=0;z<48;z++)
                        p.level().setBlock(base.offset(x,y,z),Blocks.GOLD_BLOCK.defaultBlockState(),2);
                });
                ctx.waitTicks(60);world.getConnection().waitForChunksRender();
                var dense=start("dense");dense.sent=1;ctx.runOnClient(mc->send(new Names.Match("금 블록",List.of("minecraft:gold_block"))));
                rest(ctx,dense,200);stop();
                world.getServer().runOnServer(server->{
                    var p=server.getPlayerList().getPlayers().getFirst();var base=pos.get();
                    for(int x=0;x<48;x++)for(int y=0;y<16;y++)for(int z=0;z<48;z++)
                        if(p.level().getBlockState(base.offset(x,y,z)).isAir())dense.removed++;
                });
                dense.report();
                if(dense.removed!=36864)throw new AssertionError("Dense fixture not fully removed: "+dense.removed);
                ctx.waitTicks(60);
                var items=new Names.Match("철",List.of(Names.ITEM+"minecraft:iron_ingot"));
                var normal=start("normal");
                for(int i=0;i<20;i++){ctx.runOnClient(mc->send(items));normal.sent++;rest(ctx,normal,10);}
                stop();normal.report();ctx.waitTicks(60);
                var burst=start("burst");
                for(int i=0;i<10;i++){
                    ctx.runOnClient(mc->{for(int j=0;j<24;j++)send(items);});burst.sent+=24;rest(ctx,burst,10);
                }
                rest(ctx,burst,100);stop();burst.report();
                System.out.println("PERF_COMPLETE");
            }
        }catch(Exception e){throw new RuntimeException(e);}
    }
}
