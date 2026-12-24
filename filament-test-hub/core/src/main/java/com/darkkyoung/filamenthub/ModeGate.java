package com.darkkyoung.filamenthub;
import java.util.Objects;

/** A single selected mode shared by the integrated server and the client in this JVM.
 * This API is only linked from separately staged test JARs, not standalone mods. */
public final class ModeGate {
    public enum Mode {
        BOUNTY("bountyhunter","BOUNTY HUNTER","바운티 헌터"),
        BED("beddefense","BED DEFENSE","배드 디펜스"),
        SAY("sayit","SAY IT!","세이잇");
        public final String id,title,korean;
        Mode(String id,String title,String korean){this.id=id;this.title=title;this.korean=korean;}
    }
    private static volatile Mode active;
    private ModeGate(){}
    public static boolean active(String id){Mode current=active;return current!=null && current.id.equals(id);}
    public static Mode selected(){return active;}
    // Only HubClient may call these, after proving the previous integrated server is stopped.
    static void select(Mode mode){active=Objects.requireNonNull(mode);}
    static void clear(){active=null;}
}
