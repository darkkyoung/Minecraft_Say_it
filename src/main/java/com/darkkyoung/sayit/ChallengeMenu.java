package com.darkkyoung.sayit;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

final class ChallengeMenu {
    static MutableComponent button(String label,String action,boolean selected) {
        return Component.literal(" ["+label+"] ").withStyle(s->s.withBold(true)
            .withColor(selected?ChatFormatting.GREEN:ChatFormatting.GRAY)
            .withClickEvent(new ClickEvent.RunCommand("/sayit session "+action)));
    }
    static void line(ServerPlayer p,String value){p.sendSystemMessage(Component.literal(value));}
    static void show(ServerPlayer p,Session s){
        line(p,"§8━━━━━━━━━━━━━━━━━━━━━━━━━━");
        if(s.setup()){
            line(p,"§6§l[ Say It! · 게임 설정 ]");
            line(p,"§f삭제 범위: §e"+s.size+" × "+s.size+" · 세로 전체");
            p.sendSystemMessage(button("16×16","16",s.size==16).append(button("32×32","32",s.size==32))
                .append(button("48×48","48",s.size==48)).append(button("64×64","64",s.size==64)));
            line(p,"§f마이크 인식 방식");
            p.sendSystemMessage(button("상시 인식","always",!s.hold).append(button("B 누르는 동안","hold",s.hold)));
            line(p,"§f삭제 블록 아이템 드롭");
            p.sendSystemMessage(button("없음","drops-off",!s.drops).append(button("있음","drops-on",s.drops)));
            line(p,"§f특수 블록 보호 (블록 엔티티)");
            p.sendSystemMessage(button("ON","protect-on",s.protect).append(button("OFF","protect-off",!s.protect)));
            line(p,"§7보호 OFF: 상자 등 내부 데이터 손실 가능. 일부 기술 블록은 항상 보호.");
            line(p,"§c카운트다운 중 모험 모드, 시작 시 서바이벌 전환 및 소지품(방어구·보조 손 포함) 삭제.");
            p.sendSystemMessage(button("설정 완료 · 시작","confirm",true).append(button("취소","cancel",false)));
        }else if(s.running()){
            line(p,"§a§l[ Say It! · 진행 중 ]");
            line(p,"§f범위 "+s.size+"×"+s.size+" · 세로 전체 · "+(s.hold?"B 누르는 동안":"상시 인식")+" · 드롭 "+(s.drops?"ON":"OFF")+" · 보호 "+(s.protect?"ON":"OFF"));
            p.sendSystemMessage(button("게임 종료","stop",false));
        }else if(s.stage==Session.Stage.COUNTDOWN){
            line(p,"§e게임 시작 카운트다운 중");
            p.sendSystemMessage(button("취소","cancel",false));
        }else{
            line(p,"§b§l[ SAY IT! ]");
            line(p,"§fSay It!에 오신 것을 환영합니다!");
            line(p,"§f블록의 이름을 말하면 주변의 해당 블록이 사라집니다.");
            line(p,"§e목표: §f엔더 드래곤 처치! (자유 도전)");
            line(p,"§7삭제는 영구적입니다. 신중하게 말하세요.");
            p.sendSystemMessage(button("게임 시작","setup",true));
        }
        line(p,"§8/sayit · 채팅 메뉴 다시 열기");
        line(p,"§8━━━━━━━━━━━━━━━━━━━━━━━━━━");
    }
}
