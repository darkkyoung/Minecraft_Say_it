package com.darkkyoung.filamenthub;

import com.google.gson.Gson;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.zip.ZipFile;
import net.fabricmc.loader.api.FabricLoader;

final class HotReload {
    record Index(String tag, Map<String,String> versions, Map<String,String> classes, String fixed) {}
    record Patch(Index index, Map<String,byte[]> code) {}
    static volatile Index active;
    private static final int LIMIT=16*1024*1024;
    private static final String REPO="https://github.com/darkkyoung/Minecraft_Say_it/releases/download/";
    private static Class<?> bridge() throws Exception {
        return Class.forName("filament.bridge.FilamentAgent",true,ClassLoader.getSystemClassLoader());
    }
    static boolean ready(){
        try{return Boolean.TRUE.equals(bridge().getMethod("ready").invoke(null));}
        catch(Exception | LinkageError missing){return false;}
    }
    private static String hash(byte[] bytes) throws Exception{
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
    static Index base() throws Exception {
        try(var in=HotReload.class.getResourceAsStream("/filament-index.json")){
            var index=new Gson().fromJson(new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8),Index.class);
            if(!index.tag.equals(HubUpdates.installedTag()))throw new IOException("Bad base index");
            return index;
        }
    }
    static Patch read(Path file,String tag,String sha) throws Exception {
        if(Files.size(file)>LIMIT || !hash(Files.readAllBytes(file)).equals(sha))throw new IOException("Bad patch digest");
        try(var zip=new ZipFile(file.toFile())){
            Index next;
            try(var input=zip.getInputStream(zip.getEntry("index.json"))){
                next=new Gson().fromJson(new String(input.readNBytes(1024*1024),java.nio.charset.StandardCharsets.UTF_8),Index.class);
            }
            if(!tag.equals(next.tag))throw new IOException("Wrong release");
            Index old=active==null?base():active;
            if(!old.fixed.equals(next.fixed)||!old.classes.keySet().equals(next.classes.keySet())
                    ||!old.versions.keySet().equals(next.versions.keySet()))
                throw new UnsupportedOperationException("Resources, hooks or class list changed");
            var code=new TreeMap<String,byte[]>();
            int remaining=LIMIT*2;
            for(var entry:next.classes.entrySet()){
                var key=entry.getKey();
                if(old.classes.get(key).equals(entry.getValue()))continue;
                try(var input=zip.getInputStream(zip.getEntry(key))){
                    byte[] data=input.readNBytes(Math.min(remaining,4194304));
                    if(input.read()!=-1||!hash(data).equals(entry.getValue()))throw new IOException("Bad class "+key);
                    remaining-=data.length;
                    code.put(key.substring(0,key.length()-6).replace('/','.'),data);
                }
            }
            return new Patch(next,code);
        }
    }
    static void apply(Patch patch) throws Exception {
        if(ModeGate.selected()!=null)throw new IllegalStateException("Active mode");
        var types=new Class<?>[patch.code.size()];
        int i=0;
        for(var name:patch.code.keySet())types[i++]=Class.forName(name,false,HotReload.class.getClassLoader());
        // One JVM transaction. Any unsupported schema aborts the complete batch.
        bridge().getMethod("apply",Class[].class,byte[][].class)
            .invoke(null,types,patch.code.values().toArray(byte[][]::new));
        active=patch.index;
        HubClient.LOG.info("Applied {} classes for {}",types.length,active.tag);
    }
    static Path cache(){
        return FabricLoader.getInstance().getGameDir().resolve(".filament-hot").resolve(HubUpdates.installedTag());
    }
    static Path download(String tag,String sha) throws Exception {
        if(!tag.matches("filament-hub-26[.]4-[a-f0-9]{64}")||!sha.matches("[a-f0-9]{64}"))
            throw new UnsupportedOperationException("No compatible patch asset");
        Path dir=Files.createDirectories(cache());
        Path out=dir.resolve(sha+".zip");
        if(Files.isRegularFile(out)&&Files.size(out)<=LIMIT&&hash(Files.readAllBytes(out)).equals(sha))return out;
        var request=HttpRequest.newBuilder(URI.create(REPO+tag+"/filament-hot.zip")).timeout(Duration.ofSeconds(45)).build();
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
    static void restore(){
        if(!ready()||HubUpdates.installedTag().isEmpty())return;
        try{
            Path marker=cache().resolve("active");
            if(!Files.isRegularFile(marker))return;
            String[] parts=Files.readString(marker).split(" ");
            if(parts.length!=2||!parts[1].matches("[a-f0-9]{64}")||!parts[0].matches("filament-hub-26[.]4-[a-f0-9]{64}"))return;
            apply(read(cache().resolve(parts[1]+".zip"),parts[0],parts[1]));
        } catch(Exception | LinkageError e){HubClient.LOG.warn("Cached patch unavailable, keeping installed build",e);}
    }
}
