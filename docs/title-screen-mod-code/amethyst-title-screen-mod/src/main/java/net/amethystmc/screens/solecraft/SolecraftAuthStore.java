package net.amethystmc.screens.solecraft;

import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

final class SolecraftAuthStore {
    private SolecraftAuthStore() {
    }

    static State load() {
        State state = new State();
        Path path = path();
        if(!Files.exists(path)) return state;

        Properties properties = new Properties();
        try(InputStream input = Files.newInputStream(path)) {
            properties.load(input);
            state.apiBase = normalizeApiBase(properties.getProperty("apiBase", state.apiBase));
            state.username = properties.getProperty("username", "");
            state.token = properties.getProperty("token", "");
        } catch (IOException error) {
            System.err.println("[amethyst-screens] failed to load Solecraft auth state: " + error.getMessage());
        }
        return state;
    }

    static void save(State state) {
        Path path = path();
        Properties properties = new Properties();
        properties.setProperty("apiBase", state.apiBase == null ? SolecraftClient.DEFAULT_API_BASE : state.apiBase);
        properties.setProperty("username", state.username == null ? "" : state.username);
        properties.setProperty("token", state.token == null ? "" : state.token);
        try {
            Files.createDirectories(path.getParent());
            try(OutputStream output = Files.newOutputStream(path)) {
                properties.store(output, "Solecraft multiplayer auth");
            }
        } catch (IOException error) {
            System.err.println("[amethyst-screens] failed to save Solecraft auth state: " + error.getMessage());
        }
    }

    private static Path path() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve("solecraft-auth.properties");
    }

    static final class State {
        String apiBase = SolecraftClient.DEFAULT_API_BASE;
        String username = "";
        String token = "";
    }

    private static String normalizeApiBase(String value) {
        String apiBase = value == null ? "" : value.trim();
        if(apiBase.isBlank()
                || "http://10.0.2.2:4000/api".equals(apiBase)
                || "http://127.0.0.1:4000/api".equals(apiBase)
                || "http://localhost:4000/api".equals(apiBase)) {
            return SolecraftClient.DEFAULT_API_BASE;
        }
        return apiBase;
    }
}
