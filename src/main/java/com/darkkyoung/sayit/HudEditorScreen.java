package com.darkkyoung.sayit;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/** Edit individual HUD elements directly, with a movable control panel. */
final class HudEditorScreen extends Screen {
    private static final int RW=166,RH=140,CH=18,HANDLE=6;
    private final Screen parent;
    private final HudOptions options;
    private final InfoHud hud;
    private final VoiceHud voice;
    private final HudPlacement[] original;
    private final int[] originalColors;
    private final boolean[] originalLegacy,originalVisible;
    private final boolean originalGuide,originalEnabled;
    private final HudPlacement originalRemote;
    private HudPlacement remote;
    private int rx,ry,selected;
    private boolean collapsed,moving,resizing,snapping=false,saveError,saved;
    private double px,py;
    private int startX,startY;
    private HudPlacement.Box grabbed;
    HudEditorScreen(Screen parent,HudOptions options,InfoHud hud,VoiceHud voice){
        super(Component.literal("UI 편집"));this.parent=parent;this.options=options;this.hud=hud;this.voice=voice;
        original=options.placement.clone();originalColors=options.colors.clone();originalLegacy=options.legacy.clone();originalVisible=options.visible.clone();originalGuide=options.guide;originalEnabled=options.enabled;remote=options.remote;originalRemote=remote;
    }
    @Override public boolean isPauseScreen(){return false;}
    private int rh(){return collapsed?CH:RH;}
    private void locate(){var box=remote.box(width,height,RW,rh());rx=box.x();ry=box.y();}
    private void button(String label,int x,int y,int w,Runnable action){
        addRenderableWidget(Button.builder(Component.literal(label),b->action.run()).bounds(rx+x,ry+y,w,16).build());
    }
    @Override protected void init(){
        locate();
        button(collapsed?"펼치기":"접기",119,2,43,()->{collapsed=!collapsed;rebuildWidgets();});if(collapsed)return;
        button("대상: "+HudOptions.NAMES[selected],5,21,156,()->{selected=(selected+1)%HudOptions.TARGETS;rebuildWidgets();});
        for(int i=0;i<3;i++){
            final double n=i/2.0;
            button(new String[]{"←","↔","→"}[i],5+i*26,40,24,()->align(true,n));
            button(new String[]{"↑","↕","↓"}[i],83+i*26,40,24,()->align(false,n));
        }
        button("기본값",5,59,42,()->{options.setPlacement(selected,HudOptions.DEFAULT[selected]);options.setColor(selected,-1);});
        button("−",49,59,17,()->resize(-0.05));button("+",99,59,17,()->resize(0.05));
        button(snapping?"스냅 ON":"스냅 OFF",118,59,43,()->{snapping=!snapping;rebuildWidgets();});
        for(int i=0;i<HudOptions.PALETTE.length;i++){
            final int index=i;
            addRenderableWidget(Button.builder(Component.literal("■").withStyle(style->style.withColor(HudOptions.PALETTE[index]&0xffffff)),
                b->options.setColor(selected,index)).bounds(rx+5+i*14,ry+79,14,16)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(HudOptions.COLOR_NAMES[index]))).build());
        }
        button("표시 설정",5,99,156,()->minecraft.gui.setScreen(new HudSettingsScreen(this,options)));
        button("취소",5,119,46,this::onClose);
        button("저장",114,119,47,()->{options.remote=remote;if(options.save()){saved=true;onClose();}else saveError=true;});
    }
    private int targetWidth(int i){
        return i<HudOptions.INFO_COUNT?hud.targetWidth(minecraft,i):i==HudOptions.METER?HudOptions.METER_W:HudOptions.ICON_W;
    }
    private int targetHeight(int i){return i<HudOptions.INFO_COUNT?HudOptions.ITEM_H:i==HudOptions.METER?HudOptions.METER_H:HudOptions.ICON_H;}
    HudPlacement.Box box(int i){return options.box(i,width,height,targetWidth(i),targetHeight(i));}
    int selectedTarget(){return selected;}
    boolean hudEnabled(){return options.enabled;}
    boolean guideEnabled(){return options.guide;}
    boolean infoVisible(int i){return options.visible[i];}
    int color(int i){return options.colors[i];}
    HudPlacement placement(int i){return options.placement[i];}
    private HudPlacement current(){
        var b=box(selected);return options.placement[selected].at(b.x(),b.y(),width,height,targetWidth(selected),targetHeight(selected));
    }
    private void align(boolean horizontal,double value){
        var p=current();options.setPlacement(selected,new HudPlacement(horizontal?value:p.horizontal(),horizontal?p.vertical():value,p.scale(),true));
    }
    private void resize(double delta){
        var p=options.placement[selected];var b=box(selected);
        options.setPlacement(selected,new HudPlacement(0,0,p.scale()+delta*Math.max(1,p.scale()),true).at(b.x(),b.y(),width,height,targetWidth(selected),targetHeight(selected)));
    }
    @Override public void extractBackground(GuiGraphicsExtractor g){g.fill(0,0,width,height,0x44000000);}
    @Override public void extractRenderState(GuiGraphicsExtractor g){
        if(snapping){g.fill(width/2,7,width/2+1,height-1,0x9979f1d0);g.fill(7,height/2,width-7,height/2+1,0x9979f1d0);}
        for(int i=0;i<HudOptions.TARGETS;i++){
            if(i<HudOptions.INFO_COUNT)hud.draw(g,minecraft,i,box(i),true);
            else voice.drawTarget(g,minecraft,i,box(i),true);
        }
        var b=box(selected);int color=0xff79f1d0;
        g.fill(b.x()-1,b.y()-1,b.right()+1,b.y(),color);
        g.fill(b.x()-1,b.bottom(),b.right()+1,b.bottom()+1,color);
        g.fill(b.x()-1,b.y(),b.x(),b.bottom(),color);
        g.fill(b.right(),b.y(),b.right()+1,b.bottom(),color);
        g.fill(b.right()-HANDLE,b.bottom()-HANDLE,b.right(),b.bottom(),color);
        g.nextStratum();g.fill(rx,ry,rx+RW,ry+rh(),color);g.fill(rx+1,ry+1,rx+RW-1,ry+rh()-1,0xf0101c24);
        g.text(font,"UI 편집 리모컨",rx+5,ry+5,color,true);
        if(!collapsed){
            String size=Math.round(options.placement[selected].scale()*100)+"%";
            if(font.width(size)>30) size=String.format(java.util.Locale.ROOT,"%.0e%%",options.placement[selected].scale()*100);
            g.text(font,size,rx+83-font.width(size)/2,ry+63,0xffffffff,true);
            g.text(font,saveError?"저장 실패":"드래그 이동",rx+55,ry+123,color,false);
            if(options.colors[selected]>=0){int cx=rx+5+14*options.colors[selected];g.fill(cx,ry+96,cx+14,ry+98,color);}
        }
        super.extractRenderState(g);
    }
    @Override public boolean mouseClicked(MouseButtonEvent e,boolean doubleClick){
        if(e.isLeftMouse()){
            if(e.x()>=rx&&e.x()<rx+RW&&e.y()>=ry&&e.y()<ry+rh()){
                if(super.mouseClicked(e,doubleClick))return true;
                if(e.y()<ry+18){moving=true;startX=rx;startY=ry;px=e.x();py=e.y();}return true;
            }
            if(!box(selected).contains(e.x(),e.y()))for(int i=0;i<HudOptions.TARGETS;i++){
                if(box(i).contains(e.x(),e.y())){selected=i;rebuildWidgets();break;}
            }
            var b=box(selected);
            if(b.contains(e.x(),e.y())){
                grabbed=b;px=e.x();py=e.y();
                resizing=e.x()>=b.right()-HANDLE&&e.y()>=b.bottom()-HANDLE;return true;
            }
        }
        return super.mouseClicked(e,doubleClick);
    }
    @Override public boolean mouseDragged(MouseButtonEvent e,double dx,double dy){
        if(moving&&e.isLeftMouse()){
            int oldX=rx,oldY=ry;remote=remote.at(startX+e.x()-px,startY+e.y()-py,width,height,RW,rh());locate();
            for(var child:children())if(child instanceof Button b){b.setX(b.getX()+rx-oldX);b.setY(b.getY()+ry-oldY);}return true;
        }
        if(grabbed==null||!e.isLeftMouse())return super.mouseDragged(e,dx,dy);
        double x=e.x()-px,y=e.y()-py;int tw=targetWidth(selected),th=targetHeight(selected);
        if(resizing){
            double change=(x*tw+y*th)/(tw*tw+th*th);
            options.setPlacement(selected,new HudPlacement(0,0,grabbed.scale()+change,true).at(grabbed.x(),grabbed.y(),width,height,tw,th));
        }else{
            var p=options.placement[selected];
            options.setPlacement(selected,snapping?p.snappedAt(grabbed.x()+x,grabbed.y()+y,width,height,tw,th):p.at(grabbed.x()+x,grabbed.y()+y,width,height,tw,th));
        }
        return true;
    }
    private void clearHandle(){
        // A direct drag can land underneath the remote. Keep the next resize
        // gesture available without forcing the player to collapse the panel.
        var b=box(selected);
        int hx=b.right()-HANDLE/2,hy=b.bottom()-HANDLE/2;
        if(hx>=rx && hx<rx+RW && hy>=ry && hy<ry+rh()){
            // Prefer moving vertically on the same edge, so we don't cover
            // other HUD elements on the opposite side of the screen.
            var alternative=new HudPlacement(remote.horizontal(),hy>=height/2?0:1,1,true);
            if(alternative.box(width,height,RW,rh()).contains(hx,hy))
                alternative=new HudPlacement(hx>=width/2?0:1,remote.vertical(),1,true);
            remote=alternative;
            rebuildWidgets();
        }
    }
    @Override public boolean mouseReleased(MouseButtonEvent e){
        if(e.isLeftMouse()&&(moving||grabbed!=null)){
            boolean targetDrag=grabbed!=null;
            moving=false;grabbed=null;
            if(targetDrag)clearHandle();
            return true;
        }
        return super.mouseReleased(e);
    }
    @Override public void onClose(){if(!saved){System.arraycopy(original,0,options.placement,0,original.length);System.arraycopy(originalColors,0,options.colors,0,originalColors.length);System.arraycopy(originalLegacy,0,options.legacy,0,originalLegacy.length);System.arraycopy(originalVisible,0,options.visible,0,originalVisible.length);options.guide=originalGuide;options.enabled=originalEnabled;options.remote=originalRemote;}minecraft.gui.setScreen(parent);}
}
