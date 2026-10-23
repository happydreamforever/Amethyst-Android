package android.content.res;

import java.io.*;
import java.util.Map;

/** Small JVM fixture; never included in the mod or APK. */
public final class AssetManager {
    private final Map<String, byte[]> assets;
    public AssetManager(Map<String, byte[]> assets) { this.assets = assets; }
    public InputStream open(String name) throws IOException {
        byte[] bytes = assets.get(name);
        if (bytes == null) throw new FileNotFoundException(name);
        return new ByteArrayInputStream(bytes);
    }
}
