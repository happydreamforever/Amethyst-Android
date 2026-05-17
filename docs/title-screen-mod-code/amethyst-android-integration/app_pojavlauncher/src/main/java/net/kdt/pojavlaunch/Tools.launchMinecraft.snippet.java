// Add this import to Tools.java:
// import net.kdt.pojavlaunch.amethystscreens.AmethystScreensInstaller;

// Then call this inside Tools.launchMinecraft(...), after gamedir and versionId
// are known and before the Minecraft JVM starts:
AmethystScreensInstaller.install(activity, gamedir, versionId);
