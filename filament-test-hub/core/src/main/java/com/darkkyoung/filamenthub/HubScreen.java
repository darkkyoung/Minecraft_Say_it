package com.darkkyoung.filamenthub;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class HubScreen extends Screen {
    private int x,y,w,h;
    private String error="";
    private Button update;
    public HubScreen(){super(Component.literal("FILAMENT Test Hub"));}
    @Override protected void init(){
        w=Math.min(width-12,310);h=216;x=(width-w)/2;y=(height-h)/2;
        int top=y+43;
        for(var mode:ModeGate.Mode.values()){
            addRenderableWidget(Button.builder(Component.literal(mode.title+"  ·  "+mode.korean),
                b->HubClient.select(minecraft,this,mode)).bounds(x+14,top,w-28,22).build());
            top+=34;
        }
        update=addRenderableWidget(Button.builder(Component.literal("업데이트 확인"),b->applyOrCheck())
            .bounds(x+14,y+169,w-100,22).build());
        addRenderableWidget(Button.builder(Component.literal("종료"),b->minecraft.stop())
                .bounds(x+w-80,y+169,66,22).build());
        if(HubClient.isIdle(minecraft))ModeGate.clear();
        HubUpdates.checkAsync();
        refreshButton();
    }
    private void applyOrCheck(){
        var status=HubUpdates.status();
        error="";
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
        String label=state==HubUpdates.State.APPLYING?"패치 적용 중…":available?"핫 리로드 · 바로 적용":state==HubUpdates.State.CHECKING?"업데이트 확인 중…":"업데이트 확인";
        if(!update.getMessage().getString().equals(label))update.setMessage(Component.literal(label));
        update.active=state!=HubUpdates.State.CHECKING && state!=HubUpdates.State.APPLYING;
    }
    @Override public void tick(){refreshButton();}
    void error(String value){error=value;}
    @Override public boolean shouldCloseOnEsc(){return false;}
    @Override public void extractBackground(GuiGraphicsExtractor g){
        g.fill(0,0,width,height,0xff0b1c24);
        g.fill(x,y,x+w,y+h,0xff142a32);
        g.fill(x,y,x+w,y+2,0xff80efcd);
        String name="FILAMENT  /  TEST HUB";
        g.text(font,name,x+(w-font.width(name))/2,y+10,0xff80efcd,true);
        String sub="Minecraft 26.4 · 전용 월드 선택";
        g.text(font,sub,x+(w-font.width(sub))/2,y+26,0xffc6d9dd,true);
        int versionTop=y+67;
        for(var mode:ModeGate.Mode.values()){
            String version=HubClient.displayVersion(mode);
            g.text(font,version,x+(w-font.width(version))/2,versionTop,0xffa5c4c6,true);
            versionTop+=34;
        }
        var state=HubUpdates.status().state();
        String status=switch(state){
            case CHECKING->"GitHub 최신 버전 확인 중…";
            case CURRENT->"최신 통합 팩입니다.";
            case AVAILABLE->HotReload.ready()?"새 통합 팩 발견! 업데이트할 수 있습니다.":"새 업데이트 · CMD로 핫 리로드 설치 필요";
            case OFFLINE->"확인 실패 · 기존 버전으로 플레이 가능";
            case UNKNOWN->"팩 정보 없음 · CMD로 업데이트하세요.";
            case APPLYING->"패치 다운로드 및 호환성 확인 중…";
            case APPLIED->"적용 완료 · 바로 월드를 선택하세요.";
            case RESTART->"전체 설치 필요 · 현재 버전으로 계속 플레이 가능";
            case FAILED->"패치 확인 실패 · 기존 버전 유지";
            case DISABLED->"업데이트 확인 비활성화";
        };
        if(!error.isEmpty())status=error;
        g.text(font,status,x+(w-font.width(status))/2,y+152,error.isEmpty()?(state==HubUpdates.State.AVAILABLE?0xff80efcd:0xffc6d9dd):0xffff7575,true);
        String footer=state==HubUpdates.State.RESTART?"원할 때 게임 종료 후 FILAMENT-Update.cmd 실행":!HotReload.ready()?"핫 리로드 미설치 · 최신 CMD로 1회 설정": "Hot Reload  ·  "+HubUpdates.currentTag().replace(HubUpdates.PREFIX,"").replaceFirst("^(.{8}).*", "$1");
        g.text(font,footer,x+(w-font.width(footer))/2,y+200,0xff9ab4b6,true);
    }
}
