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
    private GuideLine cachedGuide;
    private record GuideLine(int available,String prefix,String middle,String suffix,int prefixWidth,int middleWidth,int width,boolean removed){}
    void clearGuide(){guideUntil=0;cachedGuide=null;}
    void guide(String words,String blocks,String items) { guideWords=words; guideBlocks=blocks; guideItems=items; cachedGuide=null; guideUntil=System.nanoTime()+5_000_000_000L; }
    net.minecraft.client.KeyMapping toggle,editor;
    private static final Identifier EDIT_ICON=Identifier.fromNamespaceAndPath("sayit","textures/gui/sprites/hud_move.png");

    private void slot(GuiGraphicsExtractor g,Minecraft mc,int x,int y){
        boolean off=mic.mode()!=Microphone.Mode.LIVE || mic.muted();
        int color=options.foreground(HudOptions.MIC,off?0xffb2b5bb:mic.paused()||!mic.ready()?0xffffbd60:0xff79ffcc);
        g.fill(x,y,x+22,y+22,0xff111111);
        g.fill(x+1,y+1,x+21,y+21,0xffdedede);
        g.fill(x+1,y+1,x+20,y+20,0xff545454);
        g.fill(x+3,y+3,x+20,y+20,options.background(HudOptions.MIC,0xff272930));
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
        if(options.colors[HudOptions.EDIT]>=0){
            int color=options.foreground(HudOptions.EDIT,0xffffffff);
            g.fill(x+1,y+1,x+21,y+3,color);g.fill(x+1,y+19,x+21,y+21,color);
            g.fill(x+1,y+3,x+3,y+19,color);g.fill(x+19,y+3,x+21,y+19,color);
        }
        keyLabel(g,mc,editor,x,y);
    }
    VoiceHud(Microphone mic,HudOptions options){this.mic=mic;this.options=options;}
    private static String deletedNames(String blocks,String items){
        var names=new java.util.LinkedHashSet<String>();
        for(String key:(blocks+"\n"+items).split("\n"))
            if(!key.isBlank()) names.add(net.minecraft.network.chat.Component.translatable(key).getString());
        return String.join(", ",names);
    }
    private static String fit(Minecraft mc,String text,int available) {
        if(mc.font.width(text)<=available)return text;
        if(mc.font.width("…")>available)return "";
        while(!text.isEmpty() && mc.font.width(text+"…")>available)
            text=text.substring(0,text.offsetByCodePoints(text.length(),-1));
        return text+"…";
    }
    private void drawGuide(GuiGraphicsExtractor g,Minecraft mc,int left,int right,int center,int y){
        if(!guideEnabled || !running || System.nanoTime()>=guideUntil)return;
        int available=right-left-10;
        if(cachedGuide==null || cachedGuide.available()!=available){
            String names=deletedNames(guideBlocks,guideItems);
            String suffix=names.isEmpty()?"삭제 대상 없음":" 삭제";
            int suffixWidth=mc.font.width(suffix);
            if(available<suffixWidth)return;
            String prefix=guideWords.isBlank()?"":"["+fit(mc,guideWords,Math.max(0,(available-suffixWidth)/2-mc.font.width("[] ")))+"] ";
            if(mc.font.width(prefix)+suffixWidth>available)prefix="";
            String middle=fit(mc,names,Math.max(0,available-mc.font.width(prefix)-suffixWidth));
            int pw=mc.font.width(prefix),mw=mc.font.width(middle);
            int w=pw+mw+suffixWidth+10;
            cachedGuide=new GuideLine(available,prefix,middle,suffix,pw,mw,w,!names.isEmpty());
        }
        var line=cachedGuide;
        int gx=Math.max(left,Math.min(right-line.width(),center-line.width()/2)),top=y-30;
        g.fill(gx,top-2,gx+line.width(),top+11,0xD0121215);
        int x=gx+5;
        g.text(mc.font,line.prefix(),x,top,0xff79ffcc,true);x+=line.prefixWidth();
        g.text(mc.font,line.middle(),x,top,0xffffffff,true);x+=line.middleWidth();
        g.text(mc.font,line.suffix(),x,top,line.removed()?0xffff6262:0xffb2b5bb,true);
    }
    void drawTarget(GuiGraphicsExtractor g,Minecraft mc,int target,HudPlacement.Box box,boolean preview){
        var pose=g.pose();pose.pushMatrix();
        try{
            pose.translate(box.x(),box.y());pose.scale(box.scale());
            if(target==HudOptions.MIC){slot(g,mc,0,4);return;}
            if(target==HudOptions.EDIT){editorSlot(g,mc,0,4);return;}
            int viewport=Math.max(HudOptions.METER_W,(int)(mc.getWindow().getGuiScaledWidth()/box.scale()));
            drawGuide(g,mc,(int)Math.ceil(-box.x()/box.scale())+3,
                (int)Math.floor((mc.getWindow().getGuiScaledWidth()-box.x())/box.scale())-3,HudOptions.METER_W/2,14);
            if(!preview && (mic.mode()==Microphone.Mode.PREPARE || mic.muted() || (mic.mode()==Microphone.Mode.OFF && mic.error().isEmpty())))return;
            int count=48,y=14;
            g.fill(0,y,HudOptions.METER_W,y+12,options.background(HudOptions.METER,0xD0121215));
            g.fill(1,y+1,HudOptions.METER_W-1,y+2,0xFF424247);
            int filled=preview?12:AudioMeter.bars(mic.level(),count);
            for(int i=0;i<count;i++){
                int left=4+i*3;int color=i<filled?options.foreground(HudOptions.METER,0xFFFFC34D):0xFF424248;
                g.fill(left,y+3,left+2,y+9,color);
            }
            String raw=mic.transcript();
            String label=preview?"듣는 중":!mic.error().isEmpty()?mic.error():!mic.ready()?mic.preparingLabel():
                mic.paused()?"일시 정지":raw.isEmpty()?(mic.mode()==Microphone.Mode.TEST?mic.testLabel()+" · 듣는 중":mic.listeningLabel()):raw;
            if(!preview && raw.length()>0 && mic.mode()==Microphone.Mode.TEST)label=mic.testLabel()+" · "+label;
            while(label.length()>1 && mc.font.width(label)>viewport-24)label=label.substring(0,label.length()-1);
            int tw=mc.font.width(label),center=HudOptions.METER_W/2;
            g.fill(center-tw/2-4,0,center+(tw+1)/2+4,12,options.background(HudOptions.METER,0xA0121215));
            g.text(mc.font,label,center-tw/2,2,mic.rejected()?0xFFFF7777:options.foreground(HudOptions.METER,mic.finalized()?0xFFFFC34D:0xFFF2F2F2),true);
        }finally{pose.popMatrix();}
    }
    void render(GuiGraphicsExtractor g) {
        var mc=Minecraft.getInstance();
        if(!options.enabled||mc.player==null||mc.level==null||mc.gui.hud.isHidden() || mc.gui.screen() instanceof HudEditorScreen)return;
        int width=mc.getWindow().getGuiScaledWidth(),height=mc.getWindow().getGuiScaledHeight();
        if(running){
            for(int target=HudOptions.MIC;target<=HudOptions.EDIT;target++)
                drawTarget(g,mc,target,options.box(target,width,height,HudOptions.ICON_W,HudOptions.ICON_H),false);
        }
        if(running || mic.mode()==Microphone.Mode.TEST)drawTarget(g,mc,HudOptions.METER,options.box(HudOptions.METER,width,height,HudOptions.METER_W,HudOptions.METER_H),false);
    }
}
