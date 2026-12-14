package com.darkkyoung.sayit;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Compact mic level meter above vanilla health and hunger; never uses chat or action bar. */
final class VoiceHud {
    private final Microphone mic;
    VoiceHud(Microphone mic){this.mic=mic;}
    void render(GuiGraphicsExtractor g) {
        var mc=Minecraft.getInstance();
        if(mc.player==null||mc.level==null||mc.gui.hud.isHidden())return;
        if(mic.mode()==Microphone.Mode.OFF && mic.error().isEmpty())return;
        int width=mc.getWindow().getGuiScaledWidth(), height=mc.getWindow().getGuiScaledHeight();
        int count=Math.min(48,Math.max(8,(width-24)/3));
        int barWidth=count*3+6, x=(width-barWidth)/2;
        // Extra room for multiple health rows, armor, mount and air HUD.
        int y=height-76;
        g.fill(x,y,x+barWidth,y+12,0xD0121215);
        g.fill(x+1,y+1,x+barWidth-1,y+2,0xFF424247);
        int filled=AudioMeter.bars(mic.level(),count);
        for(int i=0;i<count;i++){
            int left=x+4+i*3;
            int color=i<filled?0xFFFFC34D:0xFF424248;
            g.fill(left,y+3,left+2,y+9,color);
        }
        String raw=mic.transcript();
        String label=!mic.error().isEmpty()?mic.error():!mic.ready()?mic.preparingLabel():
            mic.paused()?"일시 정지":raw.isEmpty()?(mic.mode()==Microphone.Mode.TEST?mic.testLabel()+" · 듣는 중":mic.listeningLabel()):raw;
        if(raw.length()>0 && mic.mode()==Microphone.Mode.TEST)label=mic.testLabel()+" · "+label;
        while(label.length()>1 && mc.font.width(label)>width-24)
            label=label.substring(0,label.length()-1);
        int tw=mc.font.width(label);
        g.fill((width-tw)/2-4,y-14,(width+tw)/2+4,y-2,0xA0121215);
        g.text(mc.font,label,(width-tw)/2,y-12,mic.finalized()?0xFFFFC34D:mic.rejected()?0xFFFF7777:0xFFF2F2F2,true);
    }
}
