pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral(); maven { url = uri("https://jitpack.io") } } }
rootProject.name = "Palette"
include(":feature-sounds", ":media-playback", ":app", ":keyboard", ":media-core", ":feature-stickers", ":keyboard-media", ":studio-ui")
