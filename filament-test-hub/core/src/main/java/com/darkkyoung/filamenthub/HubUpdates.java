package com.darkkyoung.filamenthub;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import net.fabricmc.loader.api.FabricLoader;

final class HubUpdates {
    static final String PREFIX="filament-hub-26.4-";
    private static final Pattern TAG=Pattern.compile(PREFIX+"[0-9a-f]{64}");
    private static final String API="https://api.github.com/repos/darkkyoung/Minecraft_Say_it/releases?per_page=100&page=";
    private static final ExecutorService WORKER=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"FILAMENT-update-check");t.setDaemon(true);return t;});
    private static final AtomicBoolean IN_FLIGHT=new AtomicBoolean();
    private static final String INSTALLED=readTag();
    private static volatile Release latestRelease;
    private static boolean restored;
    enum State { CHECKING, CURRENT, AVAILABLE, OFFLINE, UNKNOWN, DISABLED, APPLYING, RESTART, FAILED, APPLIED }
    record Status(State state,String tag) {}
    record Release(String tag,Instant published,String digest) {}
    private static volatile Status status=new Status(State.UNKNOWN,"");
    private HubUpdates(){}

    static String installedTag(){return INSTALLED;}
    static Status status(){return status;}
    private static String readTag(){
        try(InputStream in=HubUpdates.class.getResourceAsStream("/filament-build.properties")){
            if(in==null)return "";
            var props=new Properties();
            props.load(in);
            String tag=PREFIX+props.getProperty("fingerprint","");
            return TAG.matcher(tag).matches()?tag:"";
        }catch(Exception ex){HubClient.LOG.warn("FILAMENT build identity unavailable",ex);return "";}
    }

    static void checkAsync(){
        if(Boolean.getBoolean("filamenthub.disableUpdateChecks")){status=new Status(State.DISABLED,"");return;}
        if(INSTALLED.isEmpty()){status=new Status(State.UNKNOWN,"");return;}
        if(!IN_FLIGHT.compareAndSet(false,true))return;
        status=new Status(State.CHECKING,"");
        CompletableFuture.runAsync(()->{
            try {
                var newest=latest();
                latestRelease=newest;
                status=new Status(newest.tag.equals(currentTag())?State.CURRENT:State.AVAILABLE,newest.tag);
            } catch(Exception ex){
                HubClient.LOG.warn("FILAMENT update check unavailable: {}",ex.toString());
                status=new Status(State.OFFLINE,"");
            } finally { IN_FLIGHT.set(false); }
        },WORKER);
    }

    private static Release latest() throws Exception {
        try(var client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build()){
        Release result=null;
        for(int page=1;page<=10;page++){
            var req=HttpRequest.newBuilder(URI.create(API+page)).timeout(Duration.ofSeconds(8))
                    .header("Accept","application/vnd.github+json")
                    .header("User-Agent","FILAMENT-Minecraft-26.4").GET().build();
            var response=client.send(req,HttpResponse.BodyHandlers.ofInputStream());
            try(var in=response.body()){
                if(response.statusCode()!=200)throw new IllegalStateException("GitHub HTTP "+response.statusCode());
                byte[] bytes=in.readNBytes(2_000_001);
                if(bytes.length>2_000_000)throw new IllegalStateException("GitHub response too large");
                JsonArray rows=JsonParser.parseString(new String(bytes,java.nio.charset.StandardCharsets.UTF_8)).getAsJsonArray();
                Release candidate=newest(rows);
                if(candidate!=null && (result==null || candidate.published.isAfter(result.published)))result=candidate;
                if(rows.size()<100)break;
            }
        }
        if(result==null)throw new IllegalStateException("No published FILAMENT release");
        return result;
        }
    }

    // Only the separate, fully published, verified FILAMENT release namespace is accepted.
    static Release newest(JsonArray rows){
        Release best=null;
        for(var row:rows){
            try {
                JsonObject obj=row.getAsJsonObject();
                String tag=obj.get("tag_name").getAsString();
                if(!TAG.matcher(tag).matches() || obj.get("draft").getAsBoolean())continue;
                String digest="";
                boolean manifest=false,pack=false,updater=false;
                for(var item:obj.getAsJsonArray("assets")){
                    var asset=item.getAsJsonObject();
                    if(!"uploaded".equals(asset.get("state").getAsString()))continue;
                    String name=asset.get("name").getAsString();
                    if("filament-manifest.json".equals(name)){
                        manifest=asset.get("digest").getAsString().matches("sha256:[0-9a-f]{64}")
                            && asset.get("size").getAsLong()>0 && asset.get("size").getAsLong()<=65536;
                    }
                    if("filament-hot.zip".equals(name)&&asset.has("digest")&&!asset.get("digest").isJsonNull()&&asset.get("digest").getAsString().matches("sha256:[a-f0-9]{64}"))digest=asset.get("digest").getAsString().substring(7);
                    if("filament-test-26.4.zip".equals(name))pack=true;
                    if("FILAMENT-Updater.zip".equals(name))updater=true;
                }
                if(!manifest || !pack || !updater)continue;
                Release candidate=new Release(tag,Instant.parse(obj.get("published_at").getAsString()),digest);
                if(best==null || candidate.published.isAfter(best.published))best=candidate;
            } catch(RuntimeException invalid){/* Ignore entries outside the release contract. */}
        }
        return best;
    }

    static String currentTag(){return HotReload.active==null?INSTALLED:HotReload.active.tag();}
    static void ensureRestored(net.minecraft.client.Minecraft mc,HubScreen screen){
        if(restored||Boolean.getBoolean("filamenthub.disableUpdateChecks"))return;
        if(!HotReload.ready()||!Files.isRegularFile(HotReload.cache().resolve("active"))){
            restored=true;return;
        }
        if(!IN_FLIGHT.compareAndSet(false,true))return;
        restored=true;
        status=new Status(State.APPLYING,currentTag());
        CompletableFuture.supplyAsync(()->{
            try{return HotReload.cached();}catch(Exception e){throw new java.util.concurrent.CompletionException(e);}
        },WORKER).whenComplete((patch,error)->mc.execute(()->{
            if(error!=null||patch==null||!HubClient.isIdle(mc)||!(mc.gui.screen() instanceof HubScreen)){
                IN_FLIGHT.set(false);status=new Status(State.FAILED,currentTag());return;
            }
            HotReload.applyWithAssets(mc,patch).whenComplete((v,failure)->mc.execute(()->{
                status=new Status(failure==null?State.APPLIED:State.FAILED,currentTag());
                IN_FLIGHT.set(false);
                checkAsync();
            }));
        }));
    }
    static boolean waitingForRestore(){
        return !restored&&!Boolean.getBoolean("filamenthub.disableUpdateChecks")
            &&HotReload.ready()&&Files.isRegularFile(HotReload.cache().resolve("active"));
    }
    static void applyAsync(net.minecraft.client.Minecraft mc,HubScreen screen){
        var target=latestRelease;
        if(target==null||!IN_FLIGHT.compareAndSet(false,true))return;
        status=new Status(State.APPLYING,target.tag);
        CompletableFuture.supplyAsync(()->{
            try{return HotReload.read(HotReload.download(target.tag,target.digest),target.tag,target.digest);}
            catch(Exception ex){throw new java.util.concurrent.CompletionException(ex);}
        },WORKER).whenComplete((patch,failure)->mc.execute(()->{
            if(failure!=null){
                HubClient.LOG.warn("Hot update unavailable",failure);
                status=new Status(failure.getCause() instanceof UnsupportedOperationException?State.RESTART:State.FAILED,target.tag);
                IN_FLIGHT.set(false);return;
            }
            if(!(mc.gui.screen() instanceof HubScreen)||!HubClient.isIdle(mc)||ModeGate.selected()!=null){
                status=new Status(State.AVAILABLE,target.tag);IN_FLIGHT.set(false);return;
            }
            HotReload.applyWithAssets(mc,patch).whenComplete((v,error)->mc.execute(()->{
                try{
                    if(error!=null){
                        HubClient.LOG.warn("Full pack required",error);
                        status=new Status(State.RESTART,target.tag);return;
                    }
                    try{HotReload.remember(target.tag,target.digest);}
                    catch(Exception ex){HubClient.LOG.warn("Applied for this session only",ex);screen.error("이번 실행에만 적용됨 · 캐시 저장 실패");}
                    status=new Status(State.APPLIED,target.tag);
                }finally{IN_FLIGHT.set(false);}
            }));
        }));
    }
}
