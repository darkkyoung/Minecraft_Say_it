package com.darkkyoung.filamenthub;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

/** The two mods share the same *registered instance*, rather than competing for B/U. */
public final class HubKeys {
    private HubKeys(){}
    private static final class Keys {
        static final KeyMapping.Category GROUP=KeyMapping.Category.register(Identifier.fromNamespaceAndPath("filamenthub","controls"));
        static final KeyMapping B=key("b",InputConstants.KEY_B), U=key("u",InputConstants.KEY_U),
                                N=key("n",InputConstants.KEY_N), V=key("v",InputConstants.KEY_V);
        static KeyMapping key(String name,int code){
            return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.filamenthub."+name,code,GROUP));
        }
    }
    public static KeyMapping b(){return Keys.B;}
    public static KeyMapping u(){return Keys.U;}
    public static KeyMapping n(){return Keys.N;}
    public static KeyMapping v(){return Keys.V;}
    static void drain(){for(var k:new KeyMapping[]{b(),u(),n(),v()})while(k.consumeClick()){}}
}
