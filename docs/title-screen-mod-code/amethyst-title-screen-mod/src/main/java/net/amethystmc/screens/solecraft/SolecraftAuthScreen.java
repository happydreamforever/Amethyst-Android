package net.amethystmc.screens.solecraft;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public final class SolecraftAuthScreen extends Screen {
    private final Screen parent;
    private final SolecraftAuthStore.State state;
    private EditBox apiBaseInput;
    private EditBox usernameInput;
    private EditBox passwordInput;
    private Button joinButton;
    private String status = "Loading Solecraft servers...";
    private SolecraftClient.NetworkResponse network;
    private final List<Button> serverButtons = new ArrayList<>();
    private int selectedServerIndex = 0;
    private boolean busy;

    public SolecraftAuthScreen(Screen parent) {
        super(Component.literal("Solecraft Servers"));
        this.parent = parent;
        this.state = SolecraftAuthStore.load();
    }

    @Override
    protected void init() {
        int center = this.width / 2;
        int fieldWidth = 240;
        int left = center - fieldWidth / 2;
        int y = 48;

        apiBaseInput = new EditBox(this.font, left, y, fieldWidth, 20, Component.literal("Solecraft API URL"));
        apiBaseInput.setValue(state.apiBase);
        addRenderableWidget(apiBaseInput);

        usernameInput = new EditBox(this.font, left, y + 34, fieldWidth, 20, Component.literal("Username"));
        usernameInput.setMaxLength(16);
        usernameInput.setValue(state.username);
        addRenderableWidget(usernameInput);

        passwordInput = new EditBox(this.font, left, y + 68, fieldWidth, 20, Component.literal("Password"));
        passwordInput.setMaxLength(64);
        addRenderableWidget(passwordInput);

        addRenderableWidget(Button.builder(Component.literal("Refresh"), button -> refreshServers())
                .bounds(left, y + 102, 76, 20)
                .build());
        addRenderableWidget(Button.builder(Component.literal("Register"), button -> authenticate(true))
                .bounds(left + 82, y + 102, 76, 20)
                .build());
        addRenderableWidget(Button.builder(Component.literal("Login"), button -> authenticate(false))
                .bounds(left + 164, y + 102, 76, 20)
                .build());

        joinButton = addRenderableWidget(Button.builder(Component.literal("Join Selected"), button -> joinSelected())
                .bounds(left, this.height - 52, 116, 20)
                .build());
        addRenderableWidget(Button.builder(Component.literal("Back"), button -> onClose())
                .bounds(left + 124, this.height - 52, 116, 20)
                .build());

        rebuildServerButtons();
        refreshServers();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, this.width, this.height, 0xF0101010);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 18, 0xFFFFFF);

        int left = this.width / 2 - 120;
        graphics.drawString(this.font, "API", left, 38, 0xBDBDBD);
        graphics.drawString(this.font, "Username", left, 72, 0xBDBDBD);
        graphics.drawString(this.font, "Password", left, 106, 0xBDBDBD);
        graphics.drawString(this.font, "Available servers", left, 184, 0xFFFFFF);
        graphics.drawString(this.font, status, left, this.height - 76, busy ? 0xFFD166 : 0xA8E6A3);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(parent);
    }

    private void refreshServers() {
        if(busy) return;
        setBusy("Loading Solecraft servers...");
        String apiBase = apiBaseInput.getValue().trim();
        CompletableFuture.supplyAsync(() -> {
            try {
                return new SolecraftClient(apiBase).getNetwork();
            } catch (Exception error) {
                throw new RuntimeException(error);
            }
        }).whenComplete((response, error) -> Minecraft.getInstance().execute(() -> {
            if(error != null) {
                setReady("Could not load servers: " + rootMessage(error));
                return;
            }
            network = response;
            state.apiBase = apiBase;
            SolecraftAuthStore.save(state);
            if(selectedServerIndex >= network.servers.size()) selectedServerIndex = 0;
            rebuildServerButtons();
            setReady(network.servers.isEmpty() ? "No public servers are available." : "Select a server, then login or join.");
        }));
    }

    private void authenticate(boolean register) {
        if(busy) return;
        String apiBase = apiBaseInput.getValue().trim();
        String username = usernameInput.getValue().trim();
        String password = passwordInput.getValue();
        if(username.isBlank() || password.isBlank()) {
            setReady("Username and password are required.");
            return;
        }

        setBusy(register ? "Registering..." : "Logging in...");
        CompletableFuture.supplyAsync(() -> {
            try {
                SolecraftClient client = new SolecraftClient(apiBase);
                return register ? client.register(username, password) : client.login(username, password);
            } catch (Exception error) {
                throw new RuntimeException(error);
            }
        }).whenComplete((response, error) -> Minecraft.getInstance().execute(() -> {
            if(error != null) {
                setReady(rootMessage(error));
                return;
            }
            state.apiBase = apiBase;
            state.username = response.username;
            state.token = response.token;
            usernameInput.setValue(response.username);
            SolecraftAuthStore.save(state);
            SolecraftMinecraftUser.useOfflineUsername(response.username);
            setReady("Logged in as " + response.username + ". Choose Join Selected.");
        }));
    }

    private void joinSelected() {
        if(busy) return;
        if(state.token == null || state.token.isBlank()) {
            setReady("Login or register first.");
            return;
        }
        if(network == null || network.servers.isEmpty()) {
            setReady("Refresh servers first.");
            return;
        }
        SolecraftClient.ServerInfo selected = network.servers.get(selectedServerIndex);
        String apiBase = apiBaseInput.getValue().trim();
        setBusy("Preparing " + selected.name + "...");
        CompletableFuture.supplyAsync(() -> {
            try {
                return new SolecraftClient(apiBase).joinTarget(state.token, selected.target);
            } catch (Exception error) {
                throw new RuntimeException(error);
            }
        }).whenComplete((response, error) -> Minecraft.getInstance().execute(() -> {
            if(error != null) {
                setReady(rootMessage(error));
                return;
            }
            SolecraftMinecraftUser.useOfflineUsername(response.username == null || response.username.isBlank() ? state.username : response.username);
            String address = network.address == null || network.address.isBlank() ? "10.0.2.2:25565" : network.address;
            ServerData serverData = new ServerData(network.name + " - " + selected.name, address, ServerData.Type.OTHER);
            ConnectScreen.startConnecting(this, Minecraft.getInstance(), ServerAddress.parseString(address), serverData, false, null);
        }));
    }

    private void rebuildServerButtons() {
        for(Button button : serverButtons) {
            removeWidget(button);
        }
        serverButtons.clear();
        if(network == null || network.servers.isEmpty()) {
            joinButton.active = false;
            return;
        }
        int left = this.width / 2 - 120;
        int y = 198;
        for(int i = 0; i < Math.min(network.servers.size(), 5); i++) {
            SolecraftClient.ServerInfo server = network.servers.get(i);
            int index = i;
            String label = (i == selectedServerIndex ? "> " : "  ") + server.name + " (" + server.status + ")";
            Button button = Button.builder(Component.literal(label), clicked -> {
                selectedServerIndex = index;
                rebuildServerButtons();
            }).bounds(left, y + i * 24, 240, 20).build();
            serverButtons.add(addRenderableWidget(button));
        }
        joinButton.active = true;
    }

    private void setBusy(String message) {
        busy = true;
        status = message;
        if(joinButton != null) joinButton.active = false;
    }

    private void setReady(String message) {
        busy = false;
        status = message;
        if(joinButton != null) joinButton.active = network != null && !network.servers.isEmpty();
    }

    private static String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while(current.getCause() != null) current = current.getCause();
        String message = current.getMessage();
        return message == null || message.isBlank() ? current.getClass().getSimpleName() : message;
    }
}
