package com.darkkyoung.filamenthub;

import com.google.gson.Gson;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.impl.launch.FabricLauncherBase;
import net.minecraft.client.Minecraft;

final class HotReload {
    record Index(int schema,String tag,Map<String,String> versions,Map<String,String> classes,Map<String,String> assets,Map<String,String> startup,String fixed) {}
    record Patch(Index index,Map<String,byte[]> code,Map<String,byte[]> assets) {}
    static volatile Index active;
    // A class can remain defined in Knot even after the current revision no
    // longer contains it. Track the actual bytes to support subsequent edits.
    private static volatile Map<String,String> resident=Map.of();
    private static volatile boolean needRestart;
    private static final int LIMIT=64*1024*1024, EXPANDED=128*1024*1024;
    private static final String REPO="https://github.com/darkkyoung/Minecraft_Say_it/releases/download/";
    private static Class<?> bridge() throws Exception {
        return Class.forName("filament.bridge.FilamentAgent",true,ClassLoader.getSystemClassLoader());
    }
    static boolean ready(){
        try{return !needRestart&&Boolean.TRUE.equals(bridge().getMethod("ready").invoke(null));}
        catch(Exception | LinkageError missing){return false;}
    }
    static boolean enhanced(){
        return java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments().contains("-XX:+AllowEnhancedClassRedefinition");
    }
    static String hash(byte[] bytes) throws Exception{
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
    private static boolean classKey(String key){return key.matches("com/darkkyoung/(sayit|bountyhunter|beddefense)/(?:[A-Za-z0-9_$]+/)*[A-Za-z0-9_$]+[.]class")&&!key.contains("/mixin/");}
    private static boolean assetKey(String key){return key.matches("assets/(sayit|bountyhunter|beddefense)/[a-z0-9_./-]+")&&!key.contains("..")&&!key.contains("//");}
    private static void validate(Index i)throws IOException{
        if(i==null||i.schema!=2||i.tag==null||!i.tag.matches("filament-hub-26[.]4-[a-f0-9]{64}")
                ||i.fixed==null||!i.fixed.matches("[a-f0-9]{64}")||i.versions==null
                ||!i.versions.keySet().equals(Set.of("sayit","bountyhunter","beddefense"))||i.classes==null||i.assets==null||i.startup==null
                ||i.classes.size()>10000||i.assets.size()>20000)throw new IOException("Invalid v2 patch index");
        for(var e:i.classes.entrySet())if(!classKey(e.getKey())||e.getValue()==null||!e.getValue().matches("[a-f0-9]{64}"))throw new IOException("Invalid class");
        for(var e:i.startup.entrySet())if(!i.classes.containsKey(e.getKey())||e.getValue()==null||!e.getValue().matches("[a-f0-9]{64}"))throw new IOException("Invalid startup fingerprint");
        for(var e:i.assets.entrySet())if(!assetKey(e.getKey())||e.getValue()==null||!e.getValue().matches("[a-f0-9]{64}"))throw new IOException("Invalid asset");
    }
    static Index base() throws Exception {
        try(var in=HotReload.class.getResourceAsStream("/filament-index.json")){
            if(in==null)throw new IOException("Missing base index");
            var index=new Gson().fromJson(new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8),Index.class);
            validate(index);
            if(!index.tag.equals(HubUpdates.installedTag()))throw new IOException("Bad base index");
            return index;
        }
    }
    static Patch read(Path file,String tag,String sha) throws Exception {
        if(!Files.isRegularFile(file)||Files.size(file)>LIMIT||!hash(Files.readAllBytes(file)).equals(sha))throw new IOException("Bad patch digest");
        try(var zip=new ZipFile(file.toFile())){
            Index next;
            var indexEntry=zip.getEntry("index.json");
            if(indexEntry==null||indexEntry.getSize()>4*1024*1024)throw new IOException("Missing/large index");
            try(var input=zip.getInputStream(indexEntry)){
                next=new Gson().fromJson(new String(input.readNBytes(4*1024*1024),java.nio.charset.StandardCharsets.UTF_8),Index.class);
            }
            validate(next);
            if(!tag.equals(next.tag))throw new IOException("Wrong release");
            Index installed=base(), old=active==null?installed:active;
            if(!old.fixed.equals(next.fixed))throw new UnsupportedOperationException("Core, mixins, native dependencies or startup data changed");
            // Never pretend a changed static initializer or registration
            // callback ran again. New, uninitialized classes are allowed.
            for(String key:old.classes.keySet())
                if(!Objects.equals(old.startup.get(key),next.startup.get(key)))
                    throw new UnsupportedOperationException("Initialization/registry changed: "+key);
            var actual=new HashSet<String>();
            for(var entry:Collections.list(zip.entries()))if(entry.isDirectory()||!actual.add(entry.getName()))throw new IOException("Unexpected/duplicate patch entry");
            var expected=new HashSet<>(next.classes.keySet());expected.addAll(next.assets.keySet());expected.add("index.json");
            if(!actual.equals(expected))throw new IOException("Patch entry list mismatch");
            var code=new TreeMap<String,byte[]>();
            var assets=new TreeMap<String,byte[]>();
            var known=resident.isEmpty()?installed.classes:resident;
            int remaining=EXPANDED;
            for(var entry:next.classes.entrySet()){
                byte[] bytes=verified(zip,entry.getKey(),entry.getValue(),Math.min(remaining,4*1024*1024));
                remaining-=bytes.length;
                if(!entry.getValue().equals(known.get(entry.getKey())))code.put(entry.getKey(),bytes);
            }
            boolean changedAssets=!old.assets.equals(next.assets);
            for(var entry:next.assets.entrySet()){
                byte[] bytes=verified(zip,entry.getKey(),entry.getValue(),Math.min(remaining,32*1024*1024));
                remaining-=bytes.length;
                if(changedAssets)assets.put(entry.getKey(),bytes);
            }
            return new Patch(next,code,assets);
        }
    }
    private static byte[] verified(ZipFile zip,String name,String sha,int maximum)throws Exception{
        var e=zip.getEntry(name);
        if(e==null||maximum<0||e.getSize()<0||e.getSize()>maximum)throw new IOException("Invalid entry size: "+name);
        try(var input=zip.getInputStream(e)){
            byte[] data=input.readNBytes(maximum+1);
            if(data.length>maximum||!hash(data).equals(sha))throw new IOException("Bad digest: "+name);
            return data;
        }
    }
    private static String name(String key){return key.substring(0,key.length()-6).replace('/','.');}
    /** Called only at the idle hub. Link new types through the real Fabric
     * target loader, then redefine existing types as one JVM transaction. */
    static void apply(Patch patch) throws Exception {
        if(ModeGate.selected()!=null||!ready())throw new IllegalStateException("Not ready for updates");
        var installed=base();
        Index previous=active==null?installed:active;
        if(!previous.fixed.equals(patch.index.fixed))throw new UnsupportedOperationException("Fixed inputs changed");
        var known=new TreeMap<>(resident.isEmpty()?installed.classes:resident);
        var added=new TreeMap<String,byte[]>();
        var changed=new TreeMap<String,byte[]>();
        for(var entry:patch.code.entrySet()){
            if(known.containsKey(entry.getKey()))changed.put(entry.getKey(),entry.getValue());
            else added.put(entry.getKey(),entry.getValue());
        }
        boolean appended=false;
        try{
            if(!added.isEmpty()){
                Path dir=Files.createDirectories(cache().resolve("classes"));
                Path jar=Files.createTempFile(dir,"revision-", ".jar");
                try(var out=new ZipOutputStream(Files.newOutputStream(jar))){
                    for(var entry:added.entrySet()){
                        out.putNextEntry(new ZipEntry(entry.getKey()));out.write(entry.getValue());out.closeEntry();
                    }
                }
                // Only code in the three validated namespaces is added. This
                // is not a new Fabric mod, so no startup entrypoints are run.
                FabricLauncherBase.getLauncher().addToClassPath(jar);
                appended=true;
            }
            var types=new Class<?>[changed.size()];
            int i=0;
            for(var key:changed.keySet())types[i++]=Class.forName(name(key),false,HotReload.class.getClassLoader());
            bridge().getMethod("apply",Class[].class,byte[][].class)
                .invoke(null,types,changed.values().toArray(byte[][]::new));
            known.putAll(patch.index.classes);
            resident=Map.copyOf(known);
            active=patch.index;
            HubClient.LOG.info("Applied {} updated + {} added classes for {}",changed.size(),added.size(),active.tag);
        }catch(Exception | LinkageError e){
            // Appended classes cannot be removed from the Knot classpath. The
            // old revision remains active; require a restart before retrying.
            if(appended)needRestart=true;
            throw e;
        }
    }
    /** Resource reload first; only commit code if the actual pack probe passed.
     * The hub prevents starting another world while this future is pending. */
    static CompletableFuture<Void> applyWithAssets(Minecraft mc,Patch patch){
        try{
            if(!HubClient.isIdle(mc)||ModeGate.selected()!=null)throw new IllegalStateException("World active");
            Index old=active==null?base():active;
            if(old.assets.equals(patch.index.assets)){
                apply(patch);return CompletableFuture.completedFuture(null);
            }
            Path previous=LiveAssets.current();
            Path next=LiveAssets.prepare(base(),patch.index,patch.assets,cache().resolve("resources"));
            return LiveAssets.select(mc,next,patch.index.tag)
                .thenRunAsync(()->{
                    try{apply(patch);}catch(Exception|LinkageError e){throw new CompletionException(e);}
                },mc).exceptionallyComposeAsync(error->{
                    HubClient.LOG.warn("Update rejected; restoring prior resources",error);
                    return LiveAssets.select(mc,previous,old.tag)
                        .handle((v,rollback)->{
                            if(rollback!=null){needRestart=true;HubClient.LOG.error("Resource rollback needs restart",rollback);}
                            throw new CompletionException(error);
                        });
                },mc);
        }catch(Exception|LinkageError e){return CompletableFuture.failedFuture(e);}
    }
    static Path cache(){return FabricLoader.getInstance().getGameDir().resolve(".filament-hot").resolve(HubUpdates.installedTag());}
    static Path download(String tag,String sha) throws Exception {
        if(!tag.matches("filament-hub-26[.]4-[a-f0-9]{64}")||!sha.matches("[a-f0-9]{64}"))
            throw new UnsupportedOperationException("No compatible patch asset");
        Path dir=Files.createDirectories(cache()),out=dir.resolve(sha+".zip");
        if(Files.isRegularFile(out)&&Files.size(out)<=LIMIT&&hash(Files.readAllBytes(out)).equals(sha))return out;
        var request=HttpRequest.newBuilder(URI.create(REPO+tag+"/filament-hot.zip")).timeout(Duration.ofSeconds(90)).build();
        try(var client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NORMAL).build()){
            var response=client.send(request,HttpResponse.BodyHandlers.ofInputStream());
            try(var stream=response.body()){
                if(response.statusCode()!=200)throw new IOException("HTTP "+response.statusCode());
                var bytes=stream.readNBytes(LIMIT+1);
                if(bytes.length>LIMIT||!hash(bytes).equals(sha))throw new IOException("Patch integrity failed");
                Path tmp=Files.createTempFile(dir,"hot-", ".tmp");
                try{Files.write(tmp,bytes);Files.move(tmp,out,StandardCopyOption.REPLACE_EXISTING);}
                finally{Files.deleteIfExists(tmp);}
            }
        }
        return out;
    }
    static void remember(String tag,String sha) throws IOException {
        var tmp=Files.createTempFile(cache(),"selected-", ".tmp");
        try{
            Files.writeString(tmp,tag+" "+sha);
            Files.move(tmp,cache().resolve("active"),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        }finally{Files.deleteIfExists(tmp);}
    }
    static Patch cached() throws Exception{
        if(!ready()||HubUpdates.installedTag().isEmpty())return null;
        Path marker=cache().resolve("active");
        if(!Files.isRegularFile(marker))return null;
        String[] parts=Files.readString(marker).split(" ");
        if(parts.length!=2||!parts[1].matches("[a-f0-9]{64}")||!parts[0].matches("filament-hub-26[.]4-[a-f0-9]{64}"))return null;
        return read(cache().resolve(parts[1]+".zip"),parts[0],parts[1]);
    }
}
