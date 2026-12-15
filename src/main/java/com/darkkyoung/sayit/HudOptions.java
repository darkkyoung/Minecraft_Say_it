package com.darkkyoung.sayit;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;

/** Client-only HUD choices and normalized positions, independent of a world save. */
final class HudOptions {
    static final String[] NAMES={"날짜", "타이머", "좌표", "생물군계"};
    static final int ITEM_W=170, ITEM_H=13;
    static final HudPlacement[] DEFAULT={new HudPlacement(0,0,1,true),new HudPlacement(0,0.03,1,true),
            new HudPlacement(0,0.06,1,true),new HudPlacement(0,0.09,1,true)};
    HudPlacement.Box box(int i,int width,int height){
        if(placement[i].equals(DEFAULT[i])){
            var p=placement[i].at(7,7+i*14,width,height,ITEM_W,ITEM_H);
            return p.box(width,height,ITEM_W,ITEM_H);
        }
        return placement[i].box(width,height,ITEM_W,ITEM_H);
    }
    final boolean[] visible={true,true,true,true};
    final HudPlacement[] placement=DEFAULT.clone();
    boolean guide=true;
    HudPlacement remote=new HudPlacement(1,0.5,1,true);
    private Path file(){return FabricLoader.getInstance().getConfigDir().resolve("sayit-hud.properties");}
    void load(){
        try {
            Path path=file(); if(!Files.exists(path)||Files.size(path)>8192)return;
            var data=new Properties(); try(var reader=Files.newBufferedReader(path)){data.load(reader);}
            guide=Boolean.parseBoolean(data.getProperty("guide","true"));
            for(int i=0;i<visible.length;i++){
                visible[i]=Boolean.parseBoolean(data.getProperty("show."+i,"true"));
                placement[i]=read(data,"place."+i,DEFAULT[i]);
            }
            remote=read(data,"remote",remote);
        } catch(IOException | IllegalArgumentException | SecurityException e){
            org.slf4j.LoggerFactory.getLogger("SayIt").warn("Could not load HUD preferences",e);
        }
    }
    private HudPlacement read(Properties p,String key,HudPlacement fallback){
        try{return new HudPlacement(Double.parseDouble(p.getProperty(key+".x",String.valueOf(fallback.horizontal()))),
                Double.parseDouble(p.getProperty(key+".y",String.valueOf(fallback.vertical()))),
                Double.parseDouble(p.getProperty(key+".scale",String.valueOf(fallback.scale()))),true);}
        catch(IllegalArgumentException e){return fallback;}
    }
    boolean save(){
        Path temp=null;
        try {
            Path path=file(); Files.createDirectories(path.getParent());
            temp=Files.createTempFile(path.getParent(),"sayit-hud-",".tmp");
            var data=new Properties();data.setProperty("guide",Boolean.toString(guide));
            for(int i=0;i<visible.length;i++){data.setProperty("show."+i,Boolean.toString(visible[i]));write(data,"place."+i,placement[i]);}
            write(data,"remote",remote);
            try(var writer=Files.newBufferedWriter(temp)){data.store(writer,"Say It HUD");}
            try{Files.move(temp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(java.nio.file.AtomicMoveNotSupportedException e){Files.move(temp,path,StandardCopyOption.REPLACE_EXISTING);}
            return true;
        } catch(IOException | SecurityException e){org.slf4j.LoggerFactory.getLogger("SayIt").warn("Could not save HUD preferences",e);return false;}
        finally{if(temp!=null)try{Files.deleteIfExists(temp);}catch(IOException ignored){}}
    }
    private void write(Properties p,String key,HudPlacement h){
        p.setProperty(key+".x",Double.toString(h.horizontal()));p.setProperty(key+".y",Double.toString(h.vertical()));p.setProperty(key+".scale",Double.toString(h.scale()));
    }
}
