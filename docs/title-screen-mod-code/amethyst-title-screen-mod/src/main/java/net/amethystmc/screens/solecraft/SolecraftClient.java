package net.amethystmc.screens.solecraft;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class SolecraftClient {
    public static final String DEFAULT_API_BASE = "http://100.99.99.21:4000/api";

    private final String apiBase;

    public SolecraftClient(String apiBase) {
        this.apiBase = trimTrailingSlash(apiBase == null || apiBase.isBlank() ? DEFAULT_API_BASE : apiBase);
    }

    public NetworkResponse getNetwork() throws IOException {
        JsonObject root = request("GET", "/public/network", null, null);
        JsonObject networkObject = object(root, "network");
        NetworkResponse response = new NetworkResponse();
        response.name = string(networkObject, "name", "Solecraft");
        response.host = string(networkObject, "host", "10.0.2.2");
        response.port = integer(networkObject, "port", 25565);
        response.address = connectAddress(string(networkObject, "address", ""), response.host, response.port);

        JsonArray serverArray = root.has("servers") && root.get("servers").isJsonArray()
                ? root.getAsJsonArray("servers")
                : new JsonArray();
        for(int i = 0; i < serverArray.size(); i++) {
            JsonObject item = serverArray.get(i).getAsJsonObject();
            ServerInfo server = new ServerInfo();
            server.name = string(item, "name", string(item, "serverId", "Server"));
            server.target = string(item, "target", string(item, "serverId", "lobby"));
            server.address = string(item, "address", "");
            server.status = string(item, "status", "unknown");
            server.online = item.has("online") && !item.get("online").isJsonNull() && item.get("online").getAsBoolean();
            response.servers.add(server);
        }
        return response;
    }

    public AuthResponse login(String username, String password) throws IOException {
        return auth("/public/auth/login", username, password);
    }

    public AuthResponse register(String username, String password) throws IOException {
        return auth("/public/auth/register", username, password);
    }

    public JoinResponse joinTarget(String token, String targetServer) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("targetServer", targetServer);
        JsonObject root = request("POST", "/public/session/join-target", body.toString(), token);
        JoinResponse response = new JoinResponse();
        response.username = string(root, "username", "");
        response.targetServer = string(root, "targetServer", targetServer);
        response.joinToken = string(root, "joinToken", "");
        return response;
    }

    private AuthResponse auth(String path, String username, String password) throws IOException {
        JsonObject body = new JsonObject();
        body.addProperty("username", username);
        body.addProperty("password", password);
        JsonObject root = request("POST", path, body.toString(), null);
        JsonObject user = object(root, "user");
        AuthResponse response = new AuthResponse();
        response.token = string(root, "token", "");
        response.username = string(user, "username", username);
        return response;
    }

    private JsonObject request(String method, String path, String body, String bearerToken) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(apiBase + path).openConnection();
        connection.setRequestMethod(method);
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(5000);
        connection.setRequestProperty("Accept", "application/json");
        if(bearerToken != null && !bearerToken.isBlank()) {
            connection.setRequestProperty("Authorization", "Bearer " + bearerToken);
        }
        if(body != null) {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Content-Length", String.valueOf(bytes.length));
            try(OutputStream out = connection.getOutputStream()) {
                out.write(bytes);
            }
        }

        int status = connection.getResponseCode();
        String response = read(status >= 400 ? connection.getErrorStream() : connection.getInputStream());
        if(status < 200 || status >= 300) {
            String message = response;
            try {
                JsonObject error = JsonParser.parseString(response).getAsJsonObject();
                message = string(error, "error", response);
            } catch (RuntimeException ignored) {
                // keep raw response
            }
            throw new IOException(message == null || message.isBlank() ? "HTTP " + status : message);
        }
        if(response == null || response.isBlank()) return new JsonObject();
        return JsonParser.parseString(response).getAsJsonObject();
    }

    private static String read(InputStream input) throws IOException {
        if(input == null) return "";
        try(InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            return out.toString(StandardCharsets.UTF_8);
        }
    }

    private static JsonObject object(JsonObject root, String key) {
        return root != null && root.has(key) && root.get(key).isJsonObject()
                ? root.getAsJsonObject(key)
                : new JsonObject();
    }

    private static String string(JsonObject root, String key, String fallback) {
        return root != null && root.has(key) && !root.get(key).isJsonNull() ? root.get(key).getAsString() : fallback;
    }

    private static int integer(JsonObject root, String key, int fallback) {
        return root != null && root.has(key) && !root.get(key).isJsonNull() ? root.get(key).getAsInt() : fallback;
    }

    private static String trimTrailingSlash(String value) {
        String normalized = value == null ? "" : value.trim();
        while(normalized.endsWith("/")) normalized = normalized.substring(0, normalized.length() - 1);
        return normalized;
    }

    private String connectAddress(String rawAddress, String host, int port) {
        String raw = rawAddress == null ? "" : rawAddress.trim();
        if(raw.isBlank()) {
            return connectHost(host) + ":" + port;
        }
        int colon = raw.lastIndexOf(':');
        if(colon > 0 && colon < raw.length() - 1) {
            String rawHost = raw.substring(0, colon);
            String rawPort = raw.substring(colon + 1);
            return connectHost(rawHost) + ":" + rawPort;
        }
        return connectHost(raw) + ":" + port;
    }

    private String connectHost(String host) {
        String normalized = host == null ? "" : host.trim();
        if(!isLocalAddress(normalized)) {
            return normalized.isBlank() ? defaultApiHost() : normalized;
        }
        try {
            String apiHost = new URL(apiBase).getHost();
            if(!isLocalAddress(apiHost)) {
                return apiHost;
            }
        } catch (IOException ignored) {
            // fall back below
        }
        return normalized.isBlank() ? defaultApiHost() : normalized;
    }

    private static boolean isLocalAddress(String host) {
        String value = host == null ? "" : host.trim().toLowerCase();
        return value.isBlank()
                || "localhost".equals(value)
                || "0.0.0.0".equals(value)
                || "127.0.0.1".equals(value)
                || "::1".equals(value)
                || "[::1]".equals(value);
    }

    private static String defaultApiHost() {
        try {
            return new URL(DEFAULT_API_BASE).getHost();
        } catch (IOException ignored) {
            return "100.99.99.21";
        }
    }

    public static final class NetworkResponse {
        public String name;
        public String host;
        public int port;
        public String address;
        public final List<ServerInfo> servers = new ArrayList<>();
    }

    public static final class ServerInfo {
        public String name;
        public String target;
        public String address;
        public String status;
        public boolean online;
    }

    public static final class AuthResponse {
        public String token;
        public String username;
    }

    public static final class JoinResponse {
        public String joinToken;
        public String username;
        public String targetServer;
    }
}
