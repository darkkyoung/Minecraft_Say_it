package com.darkkyoung.filamenthub;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class HubScreen extends Screen {
    private int x,y,w,h;
    private String error="";
    public HubScreen(){super(Component.literal("FILAMENT Test Hub"));}
    @Override protected void init(){
        w=Math.min(width-12,290);h=194;x=(width-w)/2;y=(height-h)/2;
        int top=y+44;
        for(var mode:ModeGate.Mode.values()){
            addRenderableWidget(Button.builder(Component.literal(mode.title+"  ·  "+mode.korean),
                b->HubClient.select(minecraft,this,mode)).bounds(x+14,top,w-28,24).build());
            top+=30;
        }
        addRenderableWidget(Button.builder(Component.literal("종료"),b->minecraft.stop())
                .bounds(x+14,y+144,w-28,20).build());
    }
    void error(String value){error=value;}
    @Override public boolean shouldCloseOnEsc(){return false;}
    @Override public void extractBackground(GuiGraphicsExtractor g){
        g.fill(0,0,width,height,0xff0b1c24);
        g.fill(x,y,x+w,y+h,0xff142a32);
        g.fill(x,y,x+w,y+2,0xff80efcd);
        String name="FILAMENT  /  TEST HUB";
        g.text(font,name,x+(w-font.width(name))/2,y+11,0xff80efcd,true);
        String sub="Minecraft 26.4 · 전용 월드 선택";
        g.text(font,sub,x+(w-font.width(sub))/2,y+28,0xffc6d9dd,true);
        String status=error.isEmpty()?"서로 다른 전용 저장 폴더를 사용합니다.":error;
        g.text(font,status,x+(w-font.width(status))/2,y+174,error.isEmpty()?0xff9ab4b6:0xffff7575,true);
    }
}
