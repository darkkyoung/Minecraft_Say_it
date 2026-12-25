package com.darkkyoung.filamenthub;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import java.util.zip.*;
import com.google.gson.*;
import com.darkkyoung.filamenthub.mixin.PackRepositoryAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.*;
import net.minecraft.server.packs.repository.*;

/** A private overlay above the immutable installed mod assets. Never edits
 * the player's resourcepacks directory or overwrites any original JAR. */
final class LiveAssets {
    private static final String ID="filament_live_assets";
    private static Path current;
    private static boolean registered;
    private LiveAssets(){}
    static Path current(){return current;}

    static Path prepare(HotReload.Index base,HotReload.Index target,Map<String,byte[]> files,Path dir)throws IOException{
        if(base.assets().equals(target.assets()))return null;
        Files.createDirectories(dir);
        var document=new JsonObject();
        var pack=new JsonObject();
        pack.addProperty("description","FILAMENT live resources");
        var version=new JsonArray();version.add(104);version.add(0);
        pack.add("min_format",version);pack.add("max_format",version.deepCopy());
        document.add("pack",pack);
        var removed=new JsonArray();
        for(String key:base.assets().keySet())if(!target.assets().containsKey(key)){
            String[] part=key.split("/",3);
            var filter=new JsonObject();
            filter.addProperty("namespace",Pattern.quote(part[1]));
            filter.addProperty("path",Pattern.quote(part[2]));
            removed.add(filter);
        }
        if(!removed.isEmpty()){var filter=new JsonObject();filter.add("block",removed);document.add("filter",filter);}
        // A probe confirms Minecraft actually loaded this exact overlay, not
        // a silent vanilla resource-recovery fallback.
        Path file=Files.createTempFile(dir,"assets-", ".zip");
        try(var out=new ZipOutputStream(Files.newOutputStream(file))){
            write(out,"pack.mcmeta",document.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            for(var entry:files.entrySet())write(out,entry.getKey(),entry.getValue());
            write(out,"assets/filamenthub/live_probe.txt",target.tag().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch(IOException e){Files.deleteIfExists(file);throw e;}
        return file;
    }
    private static void write(ZipOutputStream out,String name,byte[] bytes)throws IOException{
        out.putNextEntry(new ZipEntry(name));out.write(bytes);out.closeEntry();
    }
    private static Pack pack(Path path){
        return Pack.readMetaAndCreate(new PackLocationInfo(ID,Component.literal("FILAMENT live resources"),PackSource.BUILT_IN,Optional.empty()),
            new FilePackResources.FileResourcesSupplier(path),PackType.CLIENT_RESOURCES,
            new PackSelectionConfig(false,Pack.Position.TOP,false));
    }
    private static void register(Minecraft mc){
        if(registered)return;
        var access=(PackRepositoryAccess)mc.getResourcePackRepository();
        var sources=new LinkedHashSet<>(access.filament$sources());
        sources.add(consumer->{if(current!=null){var p=pack(current);if(p!=null)consumer.accept(p);}});
        access.filament$sources(Collections.unmodifiableSet(sources));
        registered=true;
    }
    static CompletableFuture<Void> select(Minecraft mc,Path path,String tag){
        try{
            register(mc);
            if(path!=null&&pack(path)==null)throw new IOException("Invalid resource pack metadata");
            var repo=mc.getResourcePackRepository();
            var selected=new ArrayList<>(repo.getSelectedIds());
            selected.remove(ID);
            current=path;
            repo.reload();
            if(path!=null){
                if(!repo.isAvailable(ID))throw new IOException("Live pack unavailable");
                selected.add(ID);
            }
            repo.setSelected(selected);
            return mc.reloadResourcePacks().orTimeout(90,TimeUnit.SECONDS).thenRunAsync(()->{
                if(path==null)return;
                try{
                    var resource=mc.getResourceManager().getResource(net.minecraft.resources.Identifier.fromNamespaceAndPath("filamenthub","live_probe.txt")).orElseThrow();
                    try(var in=resource.open()){
                        if(!new String(in.readNBytes(256),java.nio.charset.StandardCharsets.UTF_8).equals(tag))
                            throw new IOException("Wrong live asset revision");
                    }
                    if(!repo.getSelectedIds().contains(ID))throw new IOException("Resource reload was reverted");
                }catch(Exception e){throw new CompletionException(e);}
            },mc);
        }catch(Exception e){return CompletableFuture.failedFuture(e);}
    }
}
