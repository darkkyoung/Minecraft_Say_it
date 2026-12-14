package com.darkkyoung.sayit;

import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

final class ChallengeScreen extends Screen {
    private static final Identifier ART=Identifier.fromNamespaceAndPath("sayit","textures/gui/cavern.png");
    private static final int PANEL=0xff101c24, MINT=0xff79f1d0, WHITE=0xfff5fafa;
    private final Consumer<String> send;
    private final Session draft=new Session();
    private final String toggle,push;
    private int x,y,page;
    ChallengeScreen(String state,Consumer<String> send,String toggle,String push){
        super(Component.literal("Say It!"));
        this.send=send;
        this.toggle=toggle;
        this.push=push;
        if(state.startsWith("menu/")){
            String[] a=state.split("/");
            draft.stage=Session.Stage.valueOf(a[1]);
            draft.size=Integer.parseInt(a[2]);
            draft.target=Session.Target.valueOf(a[3]);
            draft.hold=Boolean.parseBoolean(a[4]);
            draft.drops=Boolean.parseBoolean(a[5]);
            draft.protect=Boolean.parseBoolean(a[6]);
            page=switch(draft.stage){case WELCOME->0;case SETUP->2;case RUNNING->3;case COUNTDOWN->4;};
        }
    }
    @Override public boolean isPauseScreen(){return false;}
    private void button(int left,int top,int width,String text,Runnable action){
        addRenderableWidget(Button.builder(Component.literal(text),b->action.run())
                .bounds(x+left,y+top,width,19).build());
    }
    private void show(int next){page=next;rebuildWidgets();}
    private String target(){
        return switch(draft.target){case BLOCKS->"블록"; case ITEMS->"아이템"; case BOTH->"블록 + 아이템";};
    }
    private void confirm(){
        send.accept("setup");
        send.accept(""+draft.size);
        send.accept(draft.target.name().toLowerCase(java.util.Locale.ROOT));
        send.accept(draft.hold?"hold":"always");
        send.accept(draft.drops?"drops-on":"drops-off");
        send.accept(draft.protect?"protect-on":"protect-off");
        send.accept("confirm");
        onClose();
    }
    @Override protected void init(){
        x=(width-284)/2;
        y=(height-214)/2;
        if(page==0){
            button(16,162,252,"§a§l게임 시작",()->show(1));
            button(16,185,252,"나중에  ·  /sayit",this::onClose);
        } else if(page==1){
            button(16,184,78,"이전",()->show(0));
            button(98,184,170,"§b모드 설정  >",()->show(2));
        } else if(page==2){
            for(var t:Session.Target.values()){
                String name=switch(t){case BLOCKS->"블록";case ITEMS->"아이템";case BOTH->"블록+아이템";};
                button(12+88*t.ordinal(),54,84,(draft.target==t?"§a● ":"")+name,()->{draft.target=t;show(2);});
            }
            button(100,77,172,draft.target.blocks()?draft.size+" × "+draft.size+"  ·  세로 전체":"소지품 전체",()->{
                if(draft.target.blocks()){draft.size=draft.size%64+16;show(2);}
            });
            button(100,100,172,draft.hold?push+" 누르는 동안":"상시 인식",()->{draft.hold=!draft.hold;show(2);});
            if(draft.target.blocks()){
                button(12,123,128,"드롭 "+(draft.drops?"§6ON":"§bOFF"),()->{draft.drops=!draft.drops;show(2);});
                button(144,123,128,"상자 등 보호 "+(draft.protect?"§aON":"§6OFF"),()->{draft.protect=!draft.protect;show(2);});
            }
            button(12,184,78,"이전",()->show(1));
            button(94,184,178,"§a§l게임 시작  ·  3초",this::confirm);
        } else {
            button(16,161,252,"계속하기",this::onClose);
            button(16,184,252,page==3?"게임 종료":"시작 취소",()->{send.accept(page==3?"stop":"cancel");onClose();});
        }
    }
    private void line(GuiGraphicsExtractor g,int top,String text,int color){
        g.text(font,text,x+16,y+top,color,true);
    }
    @Override public void extractBackground(GuiGraphicsExtractor g){
        g.fill(0,0,width,height,0x55030911);
        for(int i=6;i>0;i-=2) g.fill(x-i,y-i+2,x+284+i,y+216+i,0x33000000);
        g.fill(x,y,x+284,y+214,PANEL);
        int h=switch(page){case 2->52;case 1->86;default->120;};
        int w=Math.max(284,h*3);
        g.blit(GuiPipeline.TEXTURED,ART,x,y,(w-284)*0.8f,(w/3-h)*0.43f,284,h,w,w/3);
        g.fillGradient(x,y+h/4,x+284,y+h,0x00101c24,PANEL);
        line(g,14,"§lSAY IT!",MINT);
        if(page<3) line(g,30,"0"+(page+1)+"  /  03     "+new String[]{"챌린지","모드 소개","모드 설정"}[page],WHITE);
        if(page==0){
            line(g,114,"§l말하는 순간, 사라집니다.",WHITE);
            line(g,134,"목소리만으로 달라지는 생존에 도전하세요.",MINT);
        } else if(page==1){
            line(g,83,"‘철이 있네’라고 말하면?",MINT);
            line(g,99,"주변 철 광석이나 소지한 철 도구가 사라져요.",WHITE);
            line(g,115,"다음 화면에서 삭제 대상을 고르세요.",WHITE);
            line(g,131,"마이크 "+toggle+"  ·  메뉴 /sayit  ·  목표는 엔더 드래곤!",WHITE);
            line(g,155,"삭제는 영구적입니다. 새 월드를 권장해요.",0xffffbe84);
        } else if(page==2){
            line(g,82,"삭제 범위",WHITE);
            line(g,105,"마이크",WHITE);
            if(!draft.target.blocks()) line(g,128,"개인 인벤토리에서도 듣습니다. 장비 포함",MINT);
            line(g,147,draft.target.blocks()&&!draft.protect?"보호 OFF  ·  상자 속 물건도 잃을 수 있어요.":"선택한 대상은 복구할 수 없습니다.",0xffffbe84);
            line(g,163,"시작 시 소지품·장비 전체 삭제 후 서바이벌 전환",0xffff9379);
        } else {
            line(g,112,page==3?"챌린지 진행 중":"카운트다운 중",MINT);
            line(g,133,target()+"  ·  "+(draft.hold?push+" 누르는 동안":"상시 인식"),WHITE);
        }
    }
}
