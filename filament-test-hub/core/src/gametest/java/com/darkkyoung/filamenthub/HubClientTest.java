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
    private static void verifyReload(){
        try{
            var file=Path.of(System.getProperty("filament.fixture"));
            var bytes=java.nio.file.Files.readAllBytes(file);
            String sha=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
            check(HotReload.ready(),"Agent not loaded");
            var base=HotReload.base();
            check(HotReload.read(file,base.tag(),sha).code().isEmpty(),"Baseline differs");
            try { HotReload.read(file,base.tag(),"0".repeat(64)); throw new AssertionError("Bad digest accepted"); }
            catch(java.io.IOException expected){}
            String name="com.darkkyoung.sayit.Microphone";
            var cls=Class.forName(name);
            var ctor=cls.getDeclaredConstructor();ctor.setAccessible(true);
            Object mic=ctor.newInstance();
            var label=cls.getDeclaredMethod("listeningLabel");label.setAccessible(true);
            String before=(String)label.invoke(mic);
            var changed=java.nio.file.Files.createTempFile("filament-test-", ".zip");
            try(var input=new java.util.zip.ZipFile(file.toFile());
                var output=new java.util.zip.ZipOutputStream(java.nio.file.Files.newOutputStream(changed))){
                var index=base;
                for(var entry:java.util.Collections.list(input.entries())){
                    String key=entry.getName();
                    if(key.equals("index.json"))continue;
                    var code=input.getInputStream(entry).readAllBytes();
                    if(key.equals(name.replace('.','/')+".class")){
                        byte[] from=before.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                        byte[] to="패치 중".getBytes(java.nio.charset.StandardCharsets.UTF_8);
                        check(from.length==to.length,"Fixture label size changed");
                        int offset=java.nio.ByteBuffer.wrap(code).position();
                        for(;offset<=code.length-from.length;offset++)if(java.util.Arrays.equals(code,offset,offset+from.length,from,0,from.length))break;
                        System.arraycopy(to,0,code,offset,to.length);
                        index.classes().put(key,java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(code)));
                    }
                    output.putNextEntry(new java.util.zip.ZipEntry(key));output.write(code);output.closeEntry();
                }
                output.putNextEntry(new java.util.zip.ZipEntry("index.json"));
                output.write(new com.google.gson.Gson().toJson(index).getBytes(java.nio.charset.StandardCharsets.UTF_8));output.closeEntry();
            }
            var hash=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(java.nio.file.Files.readAllBytes(changed)));
            HotReload.apply(HotReload.read(changed,base.tag(),hash));
            check(label.invoke(mic).equals("패치 중"),"Existing object still using stale code");
            HotReload.apply(HotReload.read(file,base.tag(),sha));
            check(label.invoke(mic).equals(before),"Rollback failed");
            java.nio.file.Files.delete(changed);
            System.out.println("FILAMENT same JVM Say It hot reload and rollback passed");
        }catch(Exception e){throw new AssertionError("Hot reload failed",e);}
    }
    @Override public void runTest(ClientGameTestContext c){
        verifyReload();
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
        int visit=0;
        for(var mode:new ModeGate.Mode[]{ModeGate.Mode.BOUNTY,ModeGate.Mode.BED,ModeGate.Mode.SAY,ModeGate.Mode.BOUNTY}){
            c.waitFor(HubClient::isIdle,400);
            c.runOnClient(mc->mc.gui.setScreen(new TitleScreen()));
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
        System.out.println("FILAMENT switch BOUNTY -> BED -> SAY -> BOUNTY passed");
    }
}
