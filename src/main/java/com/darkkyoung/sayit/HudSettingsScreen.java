package com.darkkyoung.sayit;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class HudSettingsScreen extends Screen {
    private final Screen parent;
    private final HudOptions options;
    private final InfoHud hud;
    private final VoiceHud voice;
    private boolean saveError;
    HudSettingsScreen(Screen parent,HudOptions options,InfoHud hud,VoiceHud voice){super(Component.literal("화면 설정"));this.parent=parent;this.options=options;this.hud=hud;this.voice=voice;}
    @Override public boolean isPauseScreen(){return false;}
    private void button(int y,String label,Runnable action){addRenderableWidget(Button.builder(Component.literal(label),b->action.run()).bounds(width/2-100,y,200,20).build());}
    @Override protected void init(){
        int y=height/2-78;
        button(y,"인식·삭제 안내: "+(options.guide?"ON":"OFF"),()->{options.guide=!options.guide;rebuildWidgets();});
        for(int i=0;i<4;i++){final int item=i;button(y+23*(i+1),HudOptions.NAMES[i]+": "+(options.visible[i]?"ON":"OFF"),()->{options.visible[item]=!options.visible[item];rebuildWidgets();});}
        button(y+115,"UI 위치 및 크기 편집",()->minecraft.gui.setScreen(new HudEditorScreen(this,options,hud,voice)));
        button(y+138,"완료",this::onClose);
    }
    @Override public void extractBackground(GuiGraphicsExtractor g){
        int x=width/2-112,y=height/2-105;
        g.fill(0,0,width,height,0x60030911);
        g.fill(x-3,y-1,x+227,y+198,0x66000000);
        g.fill(x,y,x+224,y+194,0xff345158);
        g.fill(x+1,y+1,x+223,y+193,0xff101c24);
        g.fill(x+1,y+1,x+223,y+24,0xff1a3034);
        g.text(font,saveError?"설정 저장 실패":"§l화면 설정",x+12,y+8,saveError?0xffff9379:0xff79f1d0,true);
    }
    @Override public void onClose(){if(options.save())minecraft.gui.setScreen(parent);else saveError=true;}
}
