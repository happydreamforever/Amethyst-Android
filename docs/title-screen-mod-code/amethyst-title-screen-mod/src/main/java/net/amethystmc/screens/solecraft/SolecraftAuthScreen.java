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
    private boolean serverSelectionView;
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
        if(state.token != null && !state.token.isBlank()) {
            buildServerSelectionView("Logged in as " + state.username + ".");
            refreshServers();
        } else {
            buildLoginView();
        }
    }

    private void buildLoginView() {
        clearWidgets();
        serverButtons.clear();
        joinButton = null;
        serverSelectionView = false;
        busy = false;

        int center = this.width / 2;
        int fieldWidth = 240;
        int left = center - fieldWidth / 2;
        int y = 54;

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

        addRenderableWidget(Button.builder(Component.literal("Register"), button -> authenticate(true))
                .bounds(left, y + 104, 116, 20)
                .build());
        addRenderableWidget(Button.builder(Component.literal("Login"), button -> authenticate(false))
                .bounds(left + 124, y + 104, 116, 20)
                .build());

        addRenderableWidget(Button.builder(Component.literal("Back"), button -> onClose())
                .bounds(left, this.height - 36, fieldWidth, 20)
                .build());
        setReady("Login or register to choose a server.");
    }

    private void buildServerSelectionView(String message) {
        clearWidgets();
        serverButtons.clear();
        apiBaseInput = null;
        usernameInput = null;
        passwordInput = null;
        serverSelectionView = true;
        busy = false;

        int fieldWidth = 240;
        int left = this.width / 2 - fieldWidth / 2;
        addRenderableWidget(Button.builder(Component.literal("Refresh"), button -> refreshServers())
                .bounds(left, this.height - 60, 76, 20)
                .build());
        addRenderableWidget(Button.builder(Component.literal("Logout"), button -> {
            state.token = "";
            SolecraftAuthStore.save(state);
            buildLoginView();
        }).bounds(left + 82, this.height - 60, 76, 20).build());
        joinButton = addRenderableWidget(Button.builder(Component.literal("Join"), button -> joinSelected())
                .bounds(left + 164, this.height - 60, 76, 20)
                .build());
        addRenderableWidget(Button.builder(Component.literal("Back"), button -> onClose())
                .bounds(left, this.height - 34, fieldWidth, 20)
                .build());

        rebuildServerButtons();
        setReady(message);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, this.width, this.height, 0xF0101010);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 18, 0xFFFFFF);

        int left = this.width / 2 - 120;
        if(serverSelectionView) {
            graphics.drawString(this.font, "Logged in as " + emptyFallback(state.username, "player"), left, 44, 0xA8E6A3);
            graphics.drawString(this.font, "Choose where to play", left, 64, 0xFFFFFF);
            graphics.drawString(this.font, status, left, this.height - 82, busy ? 0xFFD166 : 0xA8E6A3);
        } else {
            graphics.drawString(this.font, "API", left, 44, 0xBDBDBD);
            graphics.drawString(this.font, "Username", left, 78, 0xBDBDBD);
            graphics.drawString(this.font, "Password", left, 112, 0xBDBDBD);
            graphics.drawString(this.font, status, left, this.height - 62, busy ? 0xFFD166 : 0xA8E6A3);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(parent);
    }

    private void refreshServers() {
        if(busy) return;
        setBusy("Loading Solecraft servers...");
        String apiBase = currentApiBase();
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
            if(serverSelectionView) {
                rebuildServerButtons();
            }
            setReady(network.servers.isEmpty() ? "No public servers are available." : serverSelectionView ? "Select a server, then choose Join." : "Login or register to choose a server.");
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
            SolecraftAuthStore.save(state);
            SolecraftMinecraftUser.useOfflineUsername(response.username);
            buildServerSelectionView("Logged in as " + response.username + ". Select a server.");
            if(network == null) {
                refreshServers();
            }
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
        String apiBase = currentApiBase();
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
            String address = selected.address != null && !selected.address.isBlank() ? selected.address : (network.address == null || network.address.isBlank() ? "10.0.2.2:25565" : network.address);
            System.err.println("[amethyst-screens] connecting to Solecraft network address " + address + " target=" + selected.target);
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
            if(joinButton != null) joinButton.active = false;
            return;
        }
        int left = this.width / 2 - 120;
        int y = 84;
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
        if(joinButton != null) joinButton.active = true;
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

    private String currentApiBase() {
        if(apiBaseInput != null) {
            String value = apiBaseInput.getValue().trim();
            if(!value.isBlank()) return value;
        }
        return state.apiBase == null || state.apiBase.isBlank() ? SolecraftClient.DEFAULT_API_BASE : state.apiBase;
    }

    private static String emptyFallback(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while(current.getCause() != null) current = current.getCause();
        String message = current.getMessage();
        return message == null || message.isBlank() ? current.getClass().getSimpleName() : message;
    }
}
