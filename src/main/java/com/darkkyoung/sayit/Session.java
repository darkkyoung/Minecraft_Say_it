package com.darkkyoung.sayit;

/** Per-player, per-connection challenge state. No world reset; optional player inventory clear at confirmed start. */
final class Session {
    enum Stage { WELCOME, SETUP, COUNTDOWN, RUNNING, RELOCATING, RECOVERING }
    enum Target {
        BLOCKS, ITEMS, BOTH;
        boolean blocks(){return this!=ITEMS;}
        boolean items(){return this!=BLOCKS;}
    }
    final RequestBudget eraseBudget=new RequestBudget(12,4);
    Target target=Target.BOTH;
    Stage stage=Stage.WELCOME;
    int size=16, remaining;
    net.minecraft.world.level.storage.LevelData.RespawnData anchor;
    boolean hold=false, drops=false, protect=false, clearInventory=true, resetTime=true;
    boolean running() { return stage==Stage.RUNNING; }
    boolean setup() { return stage==Stage.SETUP; }
    boolean change(String key) {
        if (!setup()) return false;
        switch(key) {
            case "16","32","48","64" -> size=Integer.parseInt(key);
            case "blocks" -> target=Target.BLOCKS;
            case "items" -> target=Target.ITEMS;
            case "both" -> target=Target.BOTH;
            case "always" -> hold=false;
            case "hold" -> hold=true;
            case "drops-on" -> drops=true;
            case "drops-off" -> drops=false;
            case "protect-on" -> protect=true;
            case "protect-off" -> protect=false;
            case "clear-on" -> clearInventory=true;
            case "clear-off" -> clearInventory=false;
            case "time-on" -> resetTime=true;
            case "time-off" -> resetTime=false;
            default -> { return false; }
        }
        return true;
    }
    boolean confirm() {
        if (!setup()) return false;
        stage=Stage.COUNTDOWN; remaining=60; return true;
    }
    boolean tick() {
        if (stage!=Stage.COUNTDOWN) return false;
        if (--remaining>0) return false;
        stage=Stage.RUNNING; return true;
    }
    boolean beginRestart(){ if(!running()) return false; stage=Stage.RELOCATING; remaining=60; return true; }
    void finishRestart(){stage=Stage.WELCOME;remaining=0;}
    void resume(){stage=Stage.RUNNING;remaining=0;}
    void reset() { stage=Stage.WELCOME; remaining=0; anchor=null; }
}
