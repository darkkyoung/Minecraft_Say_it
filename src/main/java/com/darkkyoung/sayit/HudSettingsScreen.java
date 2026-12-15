package com.darkkyoung.sayit;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class HudSettingsScreen extends Screen {
    private final Screen parent;
    private final HudOptions options;
    private final InfoHud hud;
    private boolean saveError;
    HudSettingsScreen(Screen parent,HudOptions options,InfoHud hud){super(Component.literal("화면 설정"));this.parent=parent;this.options=options;this.hud=hud;}
    @Override public boolean isPauseScreen(){return false;}
    private void button(int y,String label,Runnable action){addRenderableWidget(Button.builder(Component.literal(label),b->action.run()).bounds(width/2-100,y,200,20).build());}
    @Override protected void init(){
        int y=height/2-78;
        button(y,"인식·삭제 안내: "+(options.guide?"ON":"OFF"),()->{options.guide=!options.guide;rebuildWidgets();});
        for(int i=0;i<4;i++){final int item=i;button(y+23*(i+1),HudOptions.NAMES[i]+": "+(options.visible[i]?"ON":"OFF"),()->{options.visible[item]=!options.visible[item];rebuildWidgets();});}
        button(y+115,"UI 위치 및 크기 편집",()->minecraft.gui.setScreen(new HudEditorScreen(this,options,hud)));
        button(y+138,"완료",()->{if(options.save())onClose();else saveError=true;});
    }
    @Override public void extractBackground(GuiGraphicsExtractor g){g.fill(0,0,width,height,0xaa09151a);g.text(font,saveError?"설정 저장 실패":"화면 설정",width/2-100,height/2-94,0xff79f1d0,true);}
    @Override public void onClose(){minecraft.gui.setScreen(parent);}
}
