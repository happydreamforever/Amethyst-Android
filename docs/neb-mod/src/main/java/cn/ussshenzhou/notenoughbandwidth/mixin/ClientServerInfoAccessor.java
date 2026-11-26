package cn.ussshenzhou.notenoughbandwidth.mixin;

import net.minecraft.client.network.ClientCommonNetworkHandler;
import net.minecraft.client.network.ServerInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Which server a connection is to, also while it is still being set up. */
@Mixin(ClientCommonNetworkHandler.class)
public interface ClientServerInfoAccessor {
    @Accessor("serverInfo") ServerInfo neb$serverInfo();
}
