package com.darkkyoung.sayit;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

final class InfoHud {
    final HudOptions options;
    boolean running;
    long ticks;
    InfoHud(HudOptions options){this.options=options;}
    void tick(boolean paused){if(running&&!paused)ticks++;}
    void begin(){ticks=0;running=true;}
    void stop(){running=false;ticks=0;}
    String value(Minecraft mc,int i,boolean preview){
        if(mc.player==null||mc.level==null) return HudOptions.NAMES[i];
        return switch(i){
            case 0 -> (Math.floorDiv(mc.level.getOverworldClockTime(),24000)+1)+"일차";
            case 1 -> {long seconds=ticks/20;yield String.format(java.util.Locale.ROOT,"%02d:%02d:%02d",seconds/3600,(seconds/60)%60,seconds%60);}
            case 2 -> {var p=mc.player.blockPosition();yield "좌표  "+p.getX()+" / "+p.getY()+" / "+p.getZ();}
            default -> {var key=mc.level.getBiome(mc.player.blockPosition()).unwrapKey();
                if(key.isEmpty())yield "생물군계  알 수 없음";
                var id=key.get().identifier();yield "생물군계  "+Component.translatable("biome."+id.getNamespace()+"."+id.getPath()).getString();}
        };
    }
    int targetWidth(Minecraft mc,int i){return Math.max(24,Math.min(HudOptions.ITEM_W,mc.font.width(value(mc,i,true))+8));}
    void draw(GuiGraphicsExtractor g, Minecraft mc,int i,HudPlacement.Box box,boolean preview){
        var pose=g.pose();pose.pushMatrix();
        try{pose.translate(box.x(),box.y());pose.scale(box.scale());
            String text=value(mc,i,preview);int w=Math.min(HudOptions.ITEM_W,mc.font.width(text)+8);
            while(text.length()>1 && mc.font.width(text)>HudOptions.ITEM_W-8)text=text.substring(0,text.length()-1);
            g.fill(0,0,w,12,options.background(i,0xA0101C24));g.text(mc.font,text,4,2,options.foreground(i,0xffeafaf5),true);
        }finally{pose.popMatrix();}
    }
    void render(GuiGraphicsExtractor g){
        var mc=Minecraft.getInstance();if(!running||mc.player==null||mc.level==null||mc.gui.hud.isHidden())return;
        if(mc.gui.screen() instanceof HudEditorScreen)return;
        int w=mc.getWindow().getGuiScaledWidth(),h=mc.getWindow().getGuiScaledHeight();
        for(int i=0;i<HudOptions.INFO_COUNT;i++)if(options.visible[i])
            draw(g,mc,i,options.box(i,w,h,targetWidth(mc,i),HudOptions.ITEM_H),false);
    }
}
