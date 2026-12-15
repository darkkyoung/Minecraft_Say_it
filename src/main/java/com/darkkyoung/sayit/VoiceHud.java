package com.darkkyoung.sayit;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.resources.Identifier;

/** Compact mic level meter above vanilla health and hunger; never uses chat or action bar. */
final class VoiceHud {
    private final Microphone mic;
    private final HudOptions options;
    boolean running;
    boolean guideEnabled=true;
    private String guideWords="", guideBlocks="", guideItems="";
    private long guideUntil;
    void guide(String words,String blocks,String items) { guideWords=words; guideBlocks=blocks; guideItems=items; guideUntil=System.nanoTime()+5_000_000_000L; }
    net.minecraft.client.KeyMapping toggle,editor;
    private static final Identifier EDIT_ICON=Identifier.fromNamespaceAndPath("sayit","textures/gui/sprites/hud_move.png");

    private void slot(GuiGraphicsExtractor g,Minecraft mc,int x,int y){
        boolean off=mic.mode()!=Microphone.Mode.LIVE || mic.muted();
        int color=off?0xffb2b5bb:mic.paused()||!mic.ready()?0xffffbd60:0xff79ffcc;
        g.fill(x,y,x+22,y+22,0xff111111);
        g.fill(x+1,y+1,x+21,y+21,0xffdedede);
        g.fill(x+1,y+1,x+20,y+20,0xff545454);
        g.fill(x+3,y+3,x+20,y+20,0xff272930);
        g.fill(x+9,y+4,x+13,y+12,color);
        g.fill(x+8,y+5,x+14,y+11,color);
        g.fill(x+6,y+9,x+7,y+14,color);
        g.fill(x+15,y+9,x+16,y+14,color);
        g.fill(x+7,y+13,x+15,y+15,color);
        g.fill(x+10,y+15,x+12,y+18,color);
        g.fill(x+8,y+17,x+14,y+18,color);
        if(off) for(int i=0;i<12;i++){
            g.fill(x+5+i,y+5+i,x+7+i,y+7+i,0xffff4949);
            g.fill(x+16-i,y+5+i,x+18-i,y+7+i,0xffff4949);
        }
        keyLabel(g,mc,toggle,x,y);
    }
    private void keyLabel(GuiGraphicsExtractor g,Minecraft mc,net.minecraft.client.KeyMapping keymap,int x,int y){
        if(keymap==null)return;
        String key=keymap.getTranslatedKeyMessage().getString();
        int left=x+24-mc.font.width(key);
        g.fill(left-2,y-4,x+26,y+7,0xff11151c);
        g.text(mc.font,key,left,y-3,0xffffffff,true);
    }
    private void editorSlot(GuiGraphicsExtractor g,Minecraft mc,int x,int y){
        g.fill(x,y,x+22,y+22,0xff111111);
        g.fill(x+1,y+1,x+21,y+21,0xffdedede);
        g.fill(x+1,y+1,x+20,y+20,0xff545454);
        g.fill(x+3,y+3,x+20,y+20,0xff272930);
        g.blit(GuiPipeline.TEXTURED,EDIT_ICON,x+3,y+3,0,0,16,16,16,16);
        keyLabel(g,mc,editor,x,y);
    }
    VoiceHud(Microphone mic,HudOptions options){this.mic=mic;this.options=options;}
    private String translateKeys(String keys){
        var result=new StringBuilder();
        for(String key:keys.split("\n")){
            if(key.isBlank())continue;
            if(!result.isEmpty())result.append(", ");
            result.append(net.minecraft.network.chat.Component.translatable(key).getString());
        }
        return result.toString();
    }
    private void drawGuide(GuiGraphicsExtractor g,Minecraft mc,int width,int center,int y){
        if(!guideEnabled || !running || System.nanoTime()>=guideUntil)return;
        String blocks=translateKeys(guideBlocks),items=translateKeys(guideItems);
        var lines=new java.util.ArrayList<String>();
        lines.add("인식 단어: "+guideWords);
        if(!blocks.isEmpty())lines.add("블록 삭제: "+blocks);
        if(!items.isEmpty())lines.add("아이템 삭제: "+items);
        if(lines.size()==1)lines.add("삭제: 없음");
        int w=0;
        for(int i=0;i<lines.size();i++){
            String line=lines.get(i);
            while(line.length()>1 && mc.font.width(line)>width-32)line=line.substring(0,line.length()-1);
            lines.set(i,line);w=Math.max(w,mc.font.width(line));
        }
        w+=10;int gx=center-w/2,top=y-19-lines.size()*11;
        g.fill(gx,top-2,gx+w,y-16,0xD0121215);
        for(int i=0;i<lines.size();i++)g.text(mc.font,lines.get(i),gx+5,top+i*11,i==0?0xff79ffcc:0xffffffff,true);
    }
    void drawTarget(GuiGraphicsExtractor g,Minecraft mc,int target,HudPlacement.Box box,boolean preview){
        var pose=g.pose();pose.pushMatrix();
        try{
            pose.translate(box.x(),box.y());pose.scale(box.scale());
            if(target==HudOptions.MIC){slot(g,mc,0,4);return;}
            if(target==HudOptions.EDIT){editorSlot(g,mc,0,4);return;}
            int viewport=Math.max(HudOptions.METER_W,(int)(mc.getWindow().getGuiScaledWidth()/box.scale()));
            drawGuide(g,mc,viewport,HudOptions.METER_W/2,14);
            if(!preview && (mic.muted() || (mic.mode()==Microphone.Mode.OFF && mic.error().isEmpty())))return;
            int count=48,y=14;
            g.fill(0,y,HudOptions.METER_W,y+12,0xD0121215);
            g.fill(1,y+1,HudOptions.METER_W-1,y+2,0xFF424247);
            int filled=preview?12:AudioMeter.bars(mic.level(),count);
            for(int i=0;i<count;i++){
                int left=4+i*3;int color=i<filled?0xFFFFC34D:0xFF424248;
                g.fill(left,y+3,left+2,y+9,color);
            }
            String raw=mic.transcript();
            String label=preview?"듣는 중":!mic.error().isEmpty()?mic.error():!mic.ready()?mic.preparingLabel():
                mic.paused()?"일시 정지":raw.isEmpty()?(mic.mode()==Microphone.Mode.TEST?mic.testLabel()+" · 듣는 중":mic.listeningLabel()):raw;
            if(!preview && raw.length()>0 && mic.mode()==Microphone.Mode.TEST)label=mic.testLabel()+" · "+label;
            while(label.length()>1 && mc.font.width(label)>viewport-24)label=label.substring(0,label.length()-1);
            int tw=mc.font.width(label),center=HudOptions.METER_W/2;
            g.fill(center-tw/2-4,0,center+(tw+1)/2+4,12,0xA0121215);
            g.text(mc.font,label,center-tw/2,2,mic.finalized()?0xFFFFC34D:mic.rejected()?0xFFFF7777:0xFFF2F2F2,true);
        }finally{pose.popMatrix();}
    }
    void render(GuiGraphicsExtractor g) {
        var mc=Minecraft.getInstance();
        if(mc.player==null||mc.level==null||mc.gui.hud.isHidden() || mc.gui.screen() instanceof HudEditorScreen)return;
        int width=mc.getWindow().getGuiScaledWidth(),height=mc.getWindow().getGuiScaledHeight();
        if(running){
            for(int target:new int[]{HudOptions.MIC,HudOptions.EDIT})
                drawTarget(g,mc,target,options.box(target,width,height,HudOptions.ICON_W,HudOptions.ICON_H),false);
        }
        drawTarget(g,mc,HudOptions.METER,options.box(HudOptions.METER,width,height,HudOptions.METER_W,HudOptions.METER_H),false);
    }
}
