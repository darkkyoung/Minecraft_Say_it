package com.darkkyoung.filamenthub;

import java.util.HashSet;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;

/** One JVM: title -> world -> disconnect -> next world. No hardware microphone required. */
public final class HubClientTest implements FabricClientGameTest {
    private static void check(boolean pass,String failure){if(!pass)throw new AssertionError(failure);}
    private static boolean available(net.minecraft.client.multiplayer.ClientPacketListener connection,String command){
        var result=connection.commandSuggestions().parse(command,connection.getSuggestionsProvider()).parseResults();
        return !result.getReader().canRead() && result.getContext().getCommand()!=null;
    }
    private static void verifyVoiceBootstrap() {
        // Exercise the real installed Say It JAR, not a fake model fixture.
        // No physical audio device is available on CI; drive PCM directly through
        // the production Vosk decoder and the guarded short-syllable decoder.
        try {
            Path config = java.nio.file.Files.createTempDirectory(Path.of("").toAbsolutePath(), "filament-voice-test-");
            try {
                var speech = Class.forName("com.darkkyoung.sayit.KoreanSpeech");
                var ctor = speech.getDeclaredConstructor(Path.class, java.util.Set.class, java.util.Set.class);
                ctor.setAccessible(true);
                try (var decoder = (AutoCloseable)ctor.newInstance(config, java.util.Set.of("돌", "문", "물", "눈", "흙", "철", "금", "잎"), java.util.Set.of())) {
                    var prepare = speech.getDeclaredMethod("prepareShortLab"); prepare.setAccessible(true); prepare.invoke(decoder);
                    var accept = speech.getDeclaredMethod("accept", byte[].class, int.class); accept.setAccessible(true);
                    accept.invoke(decoder, new byte[1280], 1280);
                    var finish = speech.getDeclaredMethod("finish"); finish.setAccessible(true);
                    check(finish.invoke(decoder) instanceof String, "Vosk did not return text JSON");
                    var shortLab = speech.getDeclaredMethod("shortLab", float[].class); shortLab.setAccessible(true);
                    check(shortLab.invoke(decoder, new float[8000]) instanceof String, "Short decoder did not return text JSON");
                }
                check(java.nio.file.Files.isRegularFile(config.resolve("vosk-model-small-ko-0.22/.ready")), "Missing model setup marker");
                check(java.nio.file.Files.isRegularFile(config.resolve("vosk-model-small-ko-0.22.zip")), "Missing verified archive");
                // A second start must work with the already extracted local model.
                try (var decoder = (AutoCloseable)ctor.newInstance(config, java.util.Set.of("돌", "문"), java.util.Set.of())) { }
                System.out.println("FILAMENT fresh profile Vosk model bootstrap and live short decoder passed");
            } finally {
                try(var paths = java.nio.file.Files.walk(config)) {
                    for(var path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) java.nio.file.Files.delete(path);
                }
            }
        } catch(Exception e) { throw new AssertionError("Say It audio engine failed in an empty FILAMENT profile",e); }
    }
    private static void applyFixture(ClientGameTestContext c, HotReload.Patch patch){
        var result=new java.util.concurrent.atomic.AtomicReference<java.util.concurrent.CompletableFuture<Void>>();
        c.runOnClient(mc->result.set(HotReload.applyWithAssets(mc,patch)));
        c.waitFor(mc->result.get()!=null&&result.get().isDone(),1800);
        result.get().join();
    }
    private static void verifyReload(ClientGameTestContext c){
        try{
            var file=Path.of(System.getProperty("filament.fixture"));
            String sha=HotReload.hash(java.nio.file.Files.readAllBytes(file));
            check(HotReload.ready()&&HotReload.enhanced(),"Enhanced agent not loaded");
            var base=HotReload.base();
            check(HotReload.read(file,base.tag(),sha).code().isEmpty(),"Baseline differs");
            try { HotReload.read(file,base.tag(),"0".repeat(64)); throw new AssertionError("Bad digest accepted"); }
            catch(java.io.IOException expected){}
            String name="com.darkkyoung.sayit.HubReloadProbe";
            var cls=Class.forName(name);
            var instance=cls.getConstructor().newInstance();
            check(cls.getMethod("value").invoke(instance).equals("installed"),"Bad initial probe");
            var dir=java.nio.file.Files.createTempDirectory("filament-v2-fixture");
            var source=dir.resolve("HubReloadProbe.java");
            java.nio.file.Files.writeString(source,"""
                package com.darkkyoung.sayit;
                public final class HubReloadProbe {
                    public int extra;
                    public String value(){return HubReloadProbeNew.message();}
                    public int added(){return extra+42;}
                }
                final class HubReloadProbeNew {
                    static String message(){return "hot-structure";}
                }
                """);
            var compiler=javax.tools.ToolProvider.getSystemJavaCompiler();
            check(compiler!=null&&compiler.run(null,null,null,"-d",dir.toString(),source.toString())==0,"Could not compile fixture");
            var changed=dir.resolve("fixture.zip");
            String added="com/darkkyoung/sayit/HubReloadProbeNew.class";
            String replaced="com/darkkyoung/sayit/HubReloadProbe.class";
            String asset="assets/sayit/filament/live_test.txt";
            String texture="assets/beddefense/textures/entity/crawler.png";
            check(base.assets().containsKey(texture),"Expected Bed Defense texture");
            var image=new java.awt.image.BufferedImage(64,64,java.awt.image.BufferedImage.TYPE_INT_ARGB);
            for(int y=0;y<64;y++)for(int x=0;x<64;x++)image.setRGB(x,y,0xff03a5ac);
            var png=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(image,"png",png);
            byte[] textureBytes=png.toByteArray();
            byte[] data="live asset verified".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            var classes=new java.util.TreeMap<>(base.classes());
            var assets=new java.util.TreeMap<>(base.assets());
            classes.put(added,HotReload.hash(java.nio.file.Files.readAllBytes(dir.resolve(added))));
            classes.put(replaced,HotReload.hash(java.nio.file.Files.readAllBytes(dir.resolve(replaced))));
            assets.put(asset,HotReload.hash(data));
            assets.put(texture,HotReload.hash(textureBytes));
            var index=new HotReload.Index(2,HubUpdates.PREFIX+"f".repeat(64),base.versions(),classes,assets,base.startup(),base.fixed());
            try(var input=new java.util.zip.ZipFile(file.toFile());
                var output=new java.util.zip.ZipOutputStream(java.nio.file.Files.newOutputStream(changed))){
                for(var entry:java.util.Collections.list(input.entries())){
                    String key=entry.getName();
                    if(key.equals("index.json")||key.equals(replaced)||key.equals(texture))continue;
                    output.putNextEntry(new java.util.zip.ZipEntry(key));
                    try(var in=input.getInputStream(entry)){in.transferTo(output);}
                    output.closeEntry();
                }
                for(var key:java.util.List.of(added,replaced)){
                    output.putNextEntry(new java.util.zip.ZipEntry(key));
                    output.write(java.nio.file.Files.readAllBytes(dir.resolve(key)));output.closeEntry();
                }
                output.putNextEntry(new java.util.zip.ZipEntry(asset));output.write(data);output.closeEntry();
                output.putNextEntry(new java.util.zip.ZipEntry(texture));output.write(textureBytes);output.closeEntry();
                output.putNextEntry(new java.util.zip.ZipEntry("index.json"));
                output.write(new com.google.gson.Gson().toJson(index).getBytes(java.nio.charset.StandardCharsets.UTF_8));output.closeEntry();
            }
            String hash=HotReload.hash(java.nio.file.Files.readAllBytes(changed));
            c.waitFor(HubClient::isIdle,400);
            c.runOnClient(mc->mc.gui.setScreen(new TitleScreen()));
            c.waitForScreen(TitleScreen.class);
            c.clickScreenButton(HubClient.MENU_LABEL);c.waitForScreen(HubScreen.class);
            applyFixture(c,HotReload.read(changed,index.tag(),hash));
            check(cls.getMethod("value").invoke(instance).equals("hot-structure"),"Added class not linked");
            check((int)cls.getMethod("added").invoke(instance)==42,"New field or method missing");
            cls.getField("extra").setInt(instance,7);
            check((int)cls.getMethod("added").invoke(instance)==49,"New field not usable");
            c.runOnClient(mc->{
                try{
                    var id=net.minecraft.resources.Identifier.fromNamespaceAndPath("sayit","filament/live_test.txt");
                    try(var in=mc.getResourceManager().getResource(id).orElseThrow().open()){
                        check(java.util.Arrays.equals(in.readAllBytes(),data),"Live resource did not replace");
                    }
                    var tid=net.minecraft.resources.Identifier.fromNamespaceAndPath("beddefense","textures/entity/crawler.png");
                    try(var in=mc.getResourceManager().getResource(tid).orElseThrow().open()){
                        check(java.util.Arrays.equals(in.readAllBytes(),textureBytes),"Existing entity texture was not replaced");
                    }
                }catch(Exception e){throw new AssertionError(e);}
            });
            applyFixture(c,HotReload.read(file,base.tag(),sha));
            check(cls.getMethod("value").invoke(instance).equals("installed"),"Code rollback failed");
            c.runOnClient(mc->{
                check(mc.getResourceManager().getResource(net.minecraft.resources.Identifier.fromNamespaceAndPath("sayit","filament/live_test.txt")).isEmpty(),"Asset rollback failed");
                try(var in=mc.getResourceManager().getResource(net.minecraft.resources.Identifier.fromNamespaceAndPath("beddefense","textures/entity/crawler.png")).orElseThrow().open()){
                    check(HotReload.hash(in.readAllBytes()).equals(base.assets().get(texture)),"Texture rollback failed");
                }catch(Exception e){throw new AssertionError(e);}
            });
            System.out.println("FILAMENT v2 same JVM added class, field, method, resource and rollback passed");
        }catch(Exception e){throw new AssertionError("Hot reload v2 failed",e);}
    }
    @Override public void runTest(ClientGameTestContext c){
        verifyReload(c);
        verifyVoiceBootstrap();
        check(HubUpdates.installedTag().matches("filament-hub-26.4-[0-9a-f]{64}"),"Missing immutable hub fingerprint");
        var rows=new com.google.gson.JsonArray();
        for(int i=0;i<3;i++){
            var row=new com.google.gson.JsonObject();
            row.addProperty("tag_name",HubUpdates.PREFIX+String.valueOf((char)('a'+i)).repeat(64));
            row.addProperty("draft",i==2);
            row.addProperty("published_at","2026-01-0"+(i+1)+"T00:00:00Z");
            var assets=new com.google.gson.JsonArray();
            for(String name:new String[]{"filament-manifest.json","filament-test-26.4.zip","FILAMENT-Updater.zip"}){
                var asset=new com.google.gson.JsonObject();
                asset.addProperty("name",name);asset.addProperty("state","uploaded");
                asset.addProperty("digest","sha256:"+"a".repeat(64));asset.addProperty("size",100);
                assets.add(asset);
            }
            row.add("assets",assets);rows.add(row);
        }
        check(HubUpdates.newest(rows).tag().endsWith("b".repeat(64)),"Release selector picked a draft/older build");
        for(var mode:ModeGate.Mode.values()){
            String version=HubClient.displayVersion(mode);
            check(!version.isBlank()&&!version.equals("미설치")&&!version.contains("-hub.1"),"Missing/invalid mode version: "+mode.id);
        }
        System.out.println("FILAMENT release identity, filtering and mode versions passed");
        var folders=new HashSet<Path>();
        var vanilla=new java.util.concurrent.atomic.AtomicReference<net.minecraft.world.level.storage.LevelStorageSource>();
        c.runOnClient(mc->vanilla.set(mc.getLevelSource()));
        int visit=0;
        for(var mode:new ModeGate.Mode[]{ModeGate.Mode.BOUNTY,ModeGate.Mode.BED,ModeGate.Mode.SAY,ModeGate.Mode.BOUNTY}){
            c.waitFor(HubClient::isIdle,400);
            c.runOnClient(mc->mc.gui.setScreen(new TitleScreen()));
            c.waitForScreen(TitleScreen.class);
            c.clickScreenButton(HubClient.MENU_LABEL);
            c.waitForScreen(HubScreen.class);
            check(ModeGate.selected()==null,"Hub did not clear previous active mode");
            visit++;
            c.takeScreenshot("filament-hub-"+visit+"-"+mode.id);
            c.clickScreenButton(mode.title+"  ·  "+mode.korean);
            // An empty vanilla save root jumps straight to the creation screen.
            c.waitFor(mc->mc.gui.screen() instanceof SelectWorldScreen || mc.gui.screen() instanceof CreateWorldScreen,400);
            c.runOnClient(mc->System.out.println("FILAMENT world navigation "+mc.gui.screen().getClass().getName()));
            c.takeScreenshot("filament-world-"+visit+"-"+mode.id);
            check(ModeGate.selected()==mode,"Wrong selected mode");
            check(HubClient.selectedStorage().equals(HubClient.path(mode)),"Wrong storage folder");
            folders.add(HubClient.selectedStorage());
            for(var other:ModeGate.Mode.values())check(ModeGate.active(other.id)==(other==mode),"Multiple active adapters");
            try(var world=c.worldBuilder().create()){
                world.getConnection().waitForChunksRender();
                String screen=switch(mode){case BOUNTY->"LobbyScreen";case BED->"BedDefenseScreen";case SAY->"ChallengeScreen";};
                c.waitFor(mc->mc.gui.screen()!=null&&mc.gui.screen().getClass().getSimpleName().equals(screen),400);
                c.takeScreenshot("filament-play-"+visit+"-"+mode.id);
                world.getServer().runOnServer(server->System.out.println("FILAMENT actual test world "+server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)));
                c.runOnClient(mc->{
                    check(available(mc.player.connection,"bountyhunter")== (mode==ModeGate.Mode.BOUNTY),"Bounty command leaked or missing");
                    check(available(mc.player.connection,"beddefense")== (mode==ModeGate.Mode.BED),"Bed command leaked or missing");
                });
                c.waitTicks(10);
                c.runOnClient(mc->check(mc.gui.screen()!=null && mc.gui.screen().getClass().getSimpleName().equals(screen),"Inactive popup stole focus"));
            }
        }
        check(folders.size()==3,"Mode save roots are not isolated");
        c.waitFor(HubClient::isIdle,400);
        c.runOnClient(mc->mc.gui.setScreen(new TitleScreen()));
        c.waitForScreen(TitleScreen.class);
        c.waitFor(mc->ModeGate.selected()==null&&mc.getLevelSource()==vanilla.get(),100);
        c.runOnClient(mc->{
            var widgets=net.fabricmc.fabric.api.client.screen.v1.Screens.getWidgets(mc.gui.screen());
            var switcher=widgets.stream().filter(b->b.getMessage().getString().equals(HubClient.MENU_LABEL)).findFirst().orElseThrow();
            check(switcher.getX()+switcher.getWidth()/2==mc.gui.screen().width/2,"Mode switch not centered");
            for(var b:widgets){
                if(b==switcher||b.getY()>=mc.gui.screen().height-12)continue;
                if(b.getX()<switcher.getX()+switcher.getWidth()&&b.getX()+b.getWidth()>switcher.getX())
                    check(b.getY()+b.getHeight()<=switcher.getY(),"Mode switch is not below vanilla menu");
            }
        });
        c.takeScreenshot("filament-vanilla-main-menu");
        try(var world=c.worldBuilder().create()){
            world.getConnection().waitForChunksRender();c.waitTicks(15);
            c.runOnClient(mc->{
                check(ModeGate.selected()==null,"Vanilla mode activated a challenge");
                check(!available(mc.player.connection,"bountyhunter")&&!available(mc.player.connection,"beddefense"),"Mode command leaked into vanilla");
                check(mc.gui.screen()==null||!java.util.Set.of("LobbyScreen","BedDefenseScreen","ChallengeScreen").contains(mc.gui.screen().getClass().getSimpleName()),"Challenge popup in vanilla");
            });
        }
        System.out.println("FILAMENT vanilla title, storage and world passed");
        System.out.println("FILAMENT switch BOUNTY -> BED -> SAY -> BOUNTY passed");
    }
}
