package net.amethystmc.screens.solecraft;

import net.amethystmc.screens.mixin.MinecraftUserAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

final class SolecraftMinecraftUser {
    private SolecraftMinecraftUser() {
    }

    static void useOfflineUsername(String username) {
        UUID uuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8));
        User user = new User(username, uuid, "0", Optional.empty(), Optional.empty());
        ((MinecraftUserAccessor) Minecraft.getInstance()).amethyst$setUser(user);
        System.err.println("[amethyst-screens] active Minecraft user changed to Solecraft account " + username);
    }
}
