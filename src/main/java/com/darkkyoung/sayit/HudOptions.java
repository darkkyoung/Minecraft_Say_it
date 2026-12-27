package com.darkkyoung.sayit;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;

/** Client-only HUD choices and normalized positions, independent of a world save. */
final class HudOptions {
    static final int INFO_COUNT=4, MIC=4, EDIT=5, METER=6, TARGETS=7;
    static final String[] NAMES={"날짜", "타이머", "좌표", "생물군계", "마이크 아이콘", "UI 편집 아이콘", "음량 게이지"};
    static final int ITEM_W=170, ITEM_H=12, ICON_W=27, ICON_H=26, METER_W=150, METER_H=26;
    static final HudPlacement[] DEFAULT={new HudPlacement(0,0,1,true),new HudPlacement(0,0.03,1,true),
            new HudPlacement(0,0.06,1,true),new HudPlacement(0,0.09,1,true),
            new HudPlacement(0.73,0.95,1,true),new HudPlacement(0.78,0.95,1,true),new HudPlacement(0.5,0.85,1,true)};
    HudPlacement.Box box(int i,int width,int height,int baseW,int baseH){
        if(placement[i].equals(DEFAULT[i])){
            int x,y;
            if(i<INFO_COUNT){x=7;y=7+i*14;}
            else if(i==MIC || i==EDIT){
                x=Math.max(0,Math.min(width-50,width/2+122))+(i==EDIT?24:0);
                y=height-27;
            } else {x=(width-baseW)/2;y=height-90;}
            return placement[i].at(x,y,width,height,baseW,baseH).box(width,height,baseW,baseH);
        }
        if(i<INFO_COUNT && legacy[i]){
            var old=placement[i].box(width,height,170,13);
            return placement[i].at(old.x(),old.y(),width,height,baseW,baseH).box(width,height,baseW,baseH);
        }
        return placement[i].box(width,height,baseW,baseH);
    }
    void setPlacement(int i,HudPlacement value){placement[i]=value;if(i<legacy.length)legacy[i]=false;}
    static final String[] COLOR_NAMES={"빨강","주황","노랑","연두","초록","하늘","파랑","보라","핑크","흰색","검정"};
    static final int[] PALETTE={0xffff5555,0xffff9933,0xffffdc44,0xffadf35b,0xff42d875,0xff75d8ff,0xff5385ff,0xffb480ff,0xffff87c5,0xffffffff,0xff000000};
    final int[] colors={-1,-1,-1,-1,-1,-1,-1};
    void setColor(int target,int index){colors[target]=index>=0&&index<PALETTE.length?index:-1;}
    int foreground(int target,int fallback){return colors[target]<0?fallback:PALETTE[colors[target]];}
    int background(int target,int fallback){return colors[target]==10?0xc0d9d9d9:fallback;}
    final boolean[] legacy=new boolean[INFO_COUNT];
    final boolean[] visible={true,true,true,true};
    final HudPlacement[] placement=DEFAULT.clone();
    boolean enabled=true, guide=true;
    HudPlacement remote=new HudPlacement(1,0.5,1,true);
    private Path file(){return FabricLoader.getInstance().getConfigDir().resolve("sayit-hud.properties");}
    void load(){
        try {
            Path path=file(); if(!Files.exists(path)||Files.size(path)>8192)return;
            var data=new Properties(); try(var reader=Files.newBufferedReader(path)){data.load(reader);}
            enabled=Boolean.parseBoolean(data.getProperty("enabled","true"));
            guide=Boolean.parseBoolean(data.getProperty("guide","true"));
            for(int i=0;i<visible.length;i++)visible[i]=Boolean.parseBoolean(data.getProperty("show."+i,"true"));
            for(int i=0;i<placement.length;i++)placement[i]=read(data,"place."+i,DEFAULT[i]);
            boolean oldFormat=!"2".equals(data.getProperty("layout.version"));
            for(int i=0;i<INFO_COUNT;i++)legacy[i]=!placement[i].equals(DEFAULT[i]) &&
                    (oldFormat || Boolean.parseBoolean(data.getProperty("legacy."+i,"false")));
            remote=read(data,"remote",remote);
            for(int i=0;i<TARGETS;i++)try{setColor(i,Integer.parseInt(data.getProperty("color."+i,"-1")));}catch(NumberFormatException ignored){setColor(i,-1);}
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
            var data=new Properties();data.setProperty("enabled",Boolean.toString(enabled));data.setProperty("guide",Boolean.toString(guide));data.setProperty("layout.version","2");
            for(int i=0;i<visible.length;i++){
                data.setProperty("show."+i,Boolean.toString(visible[i]));
                data.setProperty("legacy."+i,Boolean.toString(legacy[i]));
            }
            for(int i=0;i<placement.length;i++)write(data,"place."+i,placement[i]);
            write(data,"remote",remote);
            for(int i=0;i<TARGETS;i++)data.setProperty("color."+i,Integer.toString(colors[i]));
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
