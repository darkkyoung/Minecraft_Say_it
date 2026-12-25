package com.darkkyoung.filamenthub;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

public final class HubScreen extends Screen {
    private final TitleScreen parent;
    private int x,y,w,h,row;
    private String error="";
    private Button update,back;
    private final List<Button> modes=new ArrayList<>();
    public HubScreen(TitleScreen parent){super(Component.literal("FILAMENT 2.0"));this.parent=parent;}
    @Override protected void init(){
        w=Math.min(width-12,330);h=Math.min(height-12,210);x=(width-w)/2;y=(height-h)/2;
        row=Math.min(34,(h-90)/3);modes.clear();
        int top=y+37;
        for(var mode:ModeGate.Mode.values()){
            modes.add(addRenderableWidget(Button.builder(Component.literal(mode.title+"  ·  "+mode.korean),
                b->HubClient.select(minecraft,this,mode)).bounds(x+13,top,w-26,20).build()));
            top+=row;
        }
        update=addRenderableWidget(Button.builder(Component.literal("업데이트 확인"),b->applyOrCheck())
            .bounds(x+13,y+h-34,w-104,22).build());
        back=addRenderableWidget(Button.builder(Component.literal("뒤로"),b->onClose())
                .bounds(x+w-85,y+h-34,72,22).build());
        HubClient.resetVanilla(minecraft);
        HubUpdates.ensureRestored(minecraft,this);
        if(HubUpdates.status().state()!=HubUpdates.State.APPLYING)HubUpdates.checkAsync();
        refreshButton();
    }
    private boolean busy(){return HubUpdates.status().state()==HubUpdates.State.APPLYING||HubUpdates.waitingForRestore();}
    private void applyOrCheck(){
        if(busy())return;
        var status=HubUpdates.status();error="";
        if(status.state()!=HubUpdates.State.AVAILABLE || !HotReload.ready()){
            HubUpdates.checkAsync();return;
        }
        if(!HubClient.isIdle(minecraft)){error("월드 종료 후 다시 시도해 주세요.");return;}
        HubUpdates.applyAsync(minecraft,this);
    }
    private void refreshButton(){
        if(update==null)return;
        var state=HubUpdates.status().state();
        boolean available=state==HubUpdates.State.AVAILABLE && HotReload.ready();
        String label=busy()?"코드 · 리소스 적용 중…":available?"최신 버전 바로 적용":state==HubUpdates.State.CHECKING?"업데이트 확인 중…":"업데이트 확인";
        if(!update.getMessage().getString().equals(label))update.setMessage(Component.literal(label));
        update.active=!busy()&&state!=HubUpdates.State.CHECKING;
        back.active=!busy();for(var b:modes)b.active=!busy();
    }
    @Override public void tick(){HubUpdates.ensureRestored(minecraft,this);refreshButton();}
    void error(String value){error=value;}
    @Override public boolean shouldCloseOnEsc(){return !busy();}
    @Override public void onClose(){if(!busy()){HubClient.resetVanilla(minecraft);minecraft.gui.setScreen(parent);}}
    @Override public void extractBackground(GuiGraphicsExtractor g){
        // Keep the live vanilla panorama behind the mode panel, rather than
        // replacing the Minecraft title screen or shipping new world artwork.
        parent.extractBackground(g);
        g.fill(0,0,width,height,0x60050f16);
        g.fill(x-2,y-2,x+w+2,y+h+2,0x90030b12);
        g.fillGradient(x,y,x+w,y+h,0xf0102632,0xf0091824);
        g.fill(x,y,x+w,y+2,0xff80efcd);
        g.text(font,"FILAMENT",x+13,y+11,0xff80efcd,true);
        String badge="2.0 / Minecraft 26.4";
        g.text(font,badge,x+w-13-font.width(badge),y+11,0xffb4c9d1,true);
        int versionTop=y+58;
        for(var mode:ModeGate.Mode.values()){
            String version=HubClient.displayVersion(mode);
            if(row>=30)g.text(font,version,x+(w-font.width(version))/2,versionTop,0xffb6d0d4,true);
            versionTop+=row;
        }
        var state=HubUpdates.status().state();
        String status=switch(state){
            case CHECKING->"GitHub 최신 버전 확인 중…";
            case CURRENT->"최신 통합 팩입니다.";
            case AVAILABLE->HotReload.ready()?"새 업데이트 발견":"최신 팩 설치 필요";
            case OFFLINE->"확인 실패 · 기존 버전 사용 가능";
            case UNKNOWN->"팩 정보 없음";
            case APPLYING->"다운로드 · 코드 및 리소스 검증 중";
            case APPLIED->"적용 완료 · 바로 플레이 가능";
            case RESTART->"시작 단계 변경 · 전체 설치 필요";
            case FAILED->"패치 실패 · 기존 버전 유지";
            case DISABLED->"자동 확인 비활성화";
        };
        if(!error.isEmpty())status=error;
        g.text(font,status,x+(w-font.width(status))/2,y+h-49,error.isEmpty()?(state==HubUpdates.State.AVAILABLE||state==HubUpdates.State.APPLIED?0xff80efcd:0xffc6d9dd):0xffff7575,true);
        String vm=HotReload.enhanced()?"구조 변경 핫 리로드":"기본 Hot Reload";
        if(!HotReload.ready())vm="전체 설치 · 최신 CMD";
        g.text(font,vm,x+(w-font.width(vm))/2,y+23,0xff9cb7c2,true);
    }
}
