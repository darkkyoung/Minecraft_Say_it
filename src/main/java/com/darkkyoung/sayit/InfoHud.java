package com.darkkyoung.sayit;

import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

final class InfoHud {
    final HudOptions options;
    boolean running;
    long ticks;
    private long clientTick;
    private long cachedSeconds=Long.MIN_VALUE;
    private String timer;
    private Object cachedLevel,cachedFont;
    private final long[] sampled={-1,-1,-1,-1};
    private final String[] raw=new String[HudOptions.INFO_COUNT], clipped=new String[HudOptions.INFO_COUNT];
    private final int[] widths=new int[HudOptions.INFO_COUNT];
    InfoHud(HudOptions options){this.options=options;}
    void tick(boolean paused){clientTick++;if(running&&!paused)ticks++;}
    private void invalidate(){Arrays.fill(sampled,-1);}
    void begin(){ticks=0;running=true;invalidate();}
    void stop(){running=false;ticks=0;invalidate();}
    private String timer(){
        long seconds=ticks/20;
        if(seconds!=cachedSeconds){
            cachedSeconds=seconds;
            timer=String.format(java.util.Locale.ROOT,"%02d:%02d:%02d",seconds/3600,(seconds/60)%60,seconds%60);
        }
        return timer;
    }
    private String sample(Minecraft mc,int i){
        if(mc.player==null||mc.level==null)return HudOptions.NAMES[i];
        return switch(i){
            case 0 -> (Math.floorDiv(mc.level.getOverworldClockTime(),24000)+1)+"일차";
            case 1 -> timer();
            case 2 -> {var p=mc.player.blockPosition();yield "좌표  "+p.getX()+" / "+p.getY()+" / "+p.getZ();}
            default -> {var key=mc.level.getBiome(mc.player.blockPosition()).unwrapKey();
                if(key.isEmpty())yield "생물군계  알 수 없음";
                var id=key.get().identifier();yield "생물군계  "+Component.translatable("biome."+id.getNamespace()+"."+id.getPath()).getString();}
        };
    }
    /** Sample at most once per client tick (biome every five ticks) and measure only when text changes. */
    private void refresh(Minecraft mc,int i){
        if(cachedLevel!=mc.level||cachedFont!=mc.font){
            cachedLevel=mc.level;cachedFont=mc.font;invalidate();Arrays.fill(raw,null);
        }
        long last=sampled[i];
        if(last>=0 && clientTick-last<(i==3?5:1))return;
        sampled[i]=clientTick;
        String value=sample(mc,i);
        if(value.equals(raw[i]))return;
        raw[i]=value;
        int w=mc.font.width(value);
        widths[i]=Math.max(24,Math.min(HudOptions.ITEM_W,w+8));
        while(value.length()>1 && w>HudOptions.ITEM_W-8){
            value=value.substring(0,value.offsetByCodePoints(value.length(),-1));
            w=mc.font.width(value);
        }
        clipped[i]=value;
    }
    int targetWidth(Minecraft mc,int i){refresh(mc,i);return widths[i];}
    void draw(GuiGraphicsExtractor g, Minecraft mc,int i,HudPlacement.Box box,boolean preview){
        refresh(mc,i);
        var pose=g.pose();pose.pushMatrix();
        try{pose.translate(box.x(),box.y());pose.scale(box.scale());
            g.fill(0,0,widths[i],12,options.background(i,0xA0101C24));
            g.text(mc.font,clipped[i],4,2,options.foreground(i,0xffeafaf5),true);
        }finally{pose.popMatrix();}
    }
    void render(GuiGraphicsExtractor g){
        var mc=Minecraft.getInstance();if(!options.enabled||!running||mc.player==null||mc.level==null||mc.gui.hud.isHidden())return;
        if(mc.gui.screen() instanceof HudEditorScreen)return;
        int w=mc.getWindow().getGuiScaledWidth(),h=mc.getWindow().getGuiScaledHeight();
        for(int i=0;i<HudOptions.INFO_COUNT;i++)if(options.visible[i])
            draw(g,mc,i,options.box(i,w,h,targetWidth(mc,i),HudOptions.ITEM_H),false);
    }
}
