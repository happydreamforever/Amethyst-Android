pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_PROJECT)
    repositories { google(); mavenCentral(); maven("https://jitpack.io") }
}
rootProject.name = "Amethyst-Android"
include(":app_pojavlauncher", ":arc_dns_injector", ":forge_installer", ":methods_injector_agent", ":jre_lwjgl3glfw")
