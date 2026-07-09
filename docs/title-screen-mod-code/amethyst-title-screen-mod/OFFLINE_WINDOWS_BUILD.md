# Windows Offline Build

This mod uses Fabric Loom and cannot do its first build offline. A successful
online build must happen once with the same Gradle user home, Minecraft version,
Fabric loader version, and Loom version.

Current versions are:

- Gradle: `9.2.0`
- Fabric Loom: `1.14.10`
- Minecraft: `1.21.11`
- Fabric Loader: `0.19.2`
- Java: `21`

## Prime the cache on an online Windows machine

From this directory:

```powershell
.\gradlew.bat --stop
.\gradlew.bat remapJar --refresh-dependencies --stacktrace
.\gradlew.bat remapJar --offline
```

The final offline command should succeed before copying the project to an
offline machine.

If Gradle fails at `build.gradle` line 2 with:

```text
Plugin [id: 'net.fabricmc.fabric-loom-remap', version: '1.14.10'] was not found
```

make sure `settings.gradle` contains the `pluginManagement.resolutionStrategy`
block that maps that plugin id to `net.fabricmc:fabric-loom:${requested.version}`.
Some environments fail to resolve Fabric's Gradle plugin marker directly even
though the actual Loom module is available.

## Copy the required Gradle cache

Copy these directories from the online Windows account to the same locations on
the offline Windows account:

```text
%USERPROFILE%\.gradle\caches
%USERPROFILE%\.gradle\wrapper\dists
```

Using the entire `caches` directory is intentional. Fabric Loom stores Minecraft
jars and generated mapping artifacts outside normal Maven coordinates, especially
under:

```text
%USERPROFILE%\.gradle\caches\fabric-loom
%USERPROFILE%\.gradle\caches\modules-2
%USERPROFILE%\.gradle\caches\9.2.0
```

If Java 21 is not already installed on the offline machine, install it before
building. Running Gradle itself with Java 21 is the simplest setup.

## Build offline

From this directory on the offline machine:

```powershell
.\gradlew.bat --stop
.\gradlew.bat remapJar --offline --stacktrace
```

The output jar is:

```text
build\libs\amethyst-screens-0.1.0.jar
```

## Lock cleanup after a failed build

If a previous failed build left Loom locks behind and Gradle prints
`ACQUIRED_PREVIOUS_OWNER_DISOWNED`, stop Gradle and remove only lock files:

```powershell
.\gradlew.bat --stop
Get-ChildItem "$env:USERPROFILE\.gradle\caches\fabric-loom" -Recurse -Filter "*.lock" | Remove-Item -Force
Get-ChildItem ".gradle" -Recurse -Filter "*.lock" | Remove-Item -Force
```

Do not delete `fabric-loom` itself on the offline machine unless you are ready to
copy it again from the online cache.
