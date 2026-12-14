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
    private final Consumer<Names.Sensitivity> sensitivityChange;
    private Names.Sensitivity sensitivity;
    private int x,y,page;
    private boolean liveSettings;
    ChallengeScreen(String state,Consumer<String> send,String toggle,String push,
                    Names.Sensitivity sensitivity,Consumer<Names.Sensitivity> sensitivityChange){
        super(Component.literal("Say It!"));
        this.send=send;
        this.toggle=toggle;
        this.push=push;
        this.sensitivity=sensitivity;
        this.sensitivityChange=sensitivityChange;
        if(state.startsWith("menu/") || state.startsWith("settings/")){
            String[] a=state.split("/");
            draft.stage=Session.Stage.valueOf(a[1]);
            draft.size=Integer.parseInt(a[2]);
            draft.target=Session.Target.valueOf(a[3]);
            draft.hold=Boolean.parseBoolean(a[4]);
            draft.drops=Boolean.parseBoolean(a[5]);
            draft.protect=Boolean.parseBoolean(a[6]);
            if(a.length>7) draft.clearInventory=Boolean.parseBoolean(a[7]);
            page=switch(draft.stage){case WELCOME->0;case SETUP->2;case RUNNING->3;case COUNTDOWN->4;};
            if(state.startsWith("settings/") && draft.stage!=Session.Stage.COUNTDOWN){
                liveSettings=draft.running();
                page=liveSettings?5:2;
            }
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
        sensitivityChange.accept(sensitivity);
        send.accept("setup");
        send.accept(""+draft.size);
        send.accept(draft.target.name().toLowerCase(java.util.Locale.ROOT));
        send.accept(draft.hold?"hold":"always");
        send.accept(draft.drops?"drops-on":"drops-off");
        send.accept(draft.protect?"protect-on":"protect-off");
        send.accept(draft.clearInventory?"clear-on":"clear-off");
        send.accept("confirm");
        onClose();
    }
    private void sensitivityButtons(int top){
        for(var level:Names.Sensitivity.values())
            button(12+88*level.ordinal(),top,84,(sensitivity==level?"§a● ":"")+level.label,()->{
                sensitivity=level;show(page);
            });
    }
    @Override protected void init(){
        x=(width-284)/2;
        y=(height-panelHeight())/2;
        if(page==0){
            button(16,162,252,"§a§l게임 시작",()->show(1));
            button(16,185,252,"나중에",this::onClose);
        } else if(page==1){
            button(16,184,78,"이전",()->show(0));
            button(98,184,170,"§b모드 설정  >",()->show(2));
        } else if(page==2){
            for(var t:Session.Target.values()){
                String name=switch(t){case BLOCKS->"블록";case ITEMS->"아이템";case BOTH->"블록+아이템";};
                button(12+88*t.ordinal(),54,84,(draft.target==t?"§a● ":"")+name,()->{draft.target=t;show(2);});
            }
            button(100,77,172,draft.target.blocks()?draft.size+" × "+draft.size+" × "+draft.size:"소지품 전체",()->{
                if(draft.target.blocks()){draft.size=draft.size%64+16;show(2);}
            });
            button(100,100,172,draft.hold?push+" 누르는 동안":"상시 인식",()->{draft.hold=!draft.hold;show(2);});
            if(draft.target.blocks()){
                button(208,123,64,draft.drops?"§aON":"§bOFF",()->{draft.drops=!draft.drops;show(2);});
                button(208,151,64,draft.protect?"§aON":"§6OFF",()->{draft.protect=!draft.protect;show(2);});
            }
            button(208,179,64,draft.clearInventory?"§aON":"§bOFF",()->{draft.clearInventory=!draft.clearInventory;show(2);});
            sensitivityButtons(224);
            button(12,263,78,"이전",()->show(1));
            button(94,263,178,"§a§l게임 시작 (3초)",this::confirm);
        } else if(page==5){
            sensitivityButtons(66);
            button(12,151,78,"취소",this::onClose);
            button(94,151,178,"§a적용",()->{sensitivityChange.accept(sensitivity);onClose();});
        } else {
            button(16,161,252,"계속하기",this::onClose);
            button(16,184,252,page==3?"게임 종료":"시작 취소",()->{send.accept(page==3?"stop":"cancel");onClose();});
        }
    }
    private int panelHeight(){return page==2?292:page==5?180:214;}
    // In-game pixel illustration: the same ore disappears from the stone wall after speech.
    private void example(GuiGraphicsExtractor g){
        int top=y+47;
        for(int side=0;side<2;side++){
            int left=x+24+side*144;
            g.fill(left-3,top-3,left+93,top+45,0xff263941);
            for(int r=0;r<3;r++) for(int c=0;c<6;c++){
                int a=left+c*15,b=top+r*14;
                boolean ore=(r==0&&c==3)||(r==1&&c==2)||(r==2&&c==4);
                g.fill(a,b,a+14,b+13,ore&&side==1?0xff071217:0xff626d70);
                if(ore&&side==1) continue;
                g.fill(a+1,b+1,a+13,b+2,0xff899496);
                g.fill(a+3,b+6,a+7,b+8,0xff4e585c);
                g.fill(a+9,b+9,a+12,b+11,0xff81898a);
                if(ore){
                    g.fill(a+3,b+3,a+6,b+6,0xffd7ad8c);
                    g.fill(a+8,b+6,a+11,b+9,0xffbb8767);
                }
            }
        }
        g.text(font,"철!",x+129,y+52,MINT,true);
        g.text(font,"→",x+133,y+68,MINT,true);
        g.text(font,"말하기 전",x+45,y+94,WHITE,true);
        g.text(font,"말한 뒤",x+194,y+94,WHITE,true);
    }
    private void line(GuiGraphicsExtractor g,int top,String text,int color){
        g.text(font,text,x+16,y+top,color,true);
    }
    @Override public void extractBackground(GuiGraphicsExtractor g){
        g.fill(0,0,width,height,0x55030911);
        for(int i=6;i>0;i-=2) g.fill(x-i,y-i+2,x+284+i,y+panelHeight()+2+i,0x33000000);
        g.fill(x,y,x+284,y+panelHeight(),PANEL);
        if(page!=1){
            int h=page==2||page==5?48:120;
            int w=Math.max(284,h*3);
            g.blit(GuiPipeline.TEXTURED,ART,x,y,(w-284)*0.8f,(w/3-h)*0.43f,284,h,w,w/3);
            g.fillGradient(x,y+h/4,x+284,y+h,0x00101c24,PANEL);
        }
        line(g,14,"§lSAY IT!",MINT);
        if(page==5) line(g,30,"모드 설정",WHITE);
        if(page<3) line(g,30,"0"+(page+1)+"  /  03     "+new String[]{"챌린지","모드 소개","모드 설정"}[page],WHITE);
        if(page==0){
            line(g,114,"§l말하는 순간, 사라집니다.",WHITE);
            line(g,134,"목소리만으로 달라지는 생존에 도전하세요.",MINT);
        } else if(page==1){
            example(g);
            line(g,111,"말한 이름의 블록이나 소지품이 사라집니다.",WHITE);
            g.fill(x+12,y+132,x+272,y+156,0xff233d38);
            line(g,139,"§l목표: 엔더 드래곤 처치",MINT);
            line(g,165,"삭제는 영구적입니다. 새 월드를 권장해요.",0xffffbe84);
        } else if(page==2){
            line(g,82,"삭제 범위",WHITE);
            line(g,105,"마이크",WHITE);
            if(draft.target.blocks()){
                line(g,123,"블록 아이템 드롭",WHITE);
                line(g,134,"음성 삭제 시 전리품 "+(draft.drops?"생성":"없음"),MINT);
                line(g,151,"특수 블록 보호",WHITE);
                line(g,162,draft.protect?"상자·화로 등 보호":"상자·화로도 삭제 가능",0xffffbe84);
            }else line(g,128,"개인 인벤토리와 장비를 대상으로 합니다.",MINT);
            line(g,179,"시작 시 인벤토리 초기화",WHITE);
            line(g,190,draft.clearInventory?"소지품과 장비 전체 삭제":"기존 소지품과 장비 유지",draft.clearInventory?0xffff9379:MINT);
            line(g,210,"음성 인식 정도",WHITE);
            line(g,247,sensitivity.detail,MINT);
        } else if(page==5){
            line(g,51,"음성 인식 정도",WHITE);
            line(g,92,sensitivity.detail,MINT);
            line(g,111,"적용 후 즉시 반영됩니다. 모델 재로딩 없음.",WHITE);
            line(g,129,"다른 게임 규칙은 새 챌린지에서 변경하세요.",WHITE);
        } else {
            line(g,112,page==3?"챌린지 진행 중":"카운트다운 중",MINT);
            line(g,130,"삭제 대상: "+target(),WHITE);
            line(g,145,draft.hold?push+" 누르는 동안":"상시 인식",WHITE);
        }
    }
}
