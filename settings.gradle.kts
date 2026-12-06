pluginManagement {
  repositories {
    mavenCentral()
    google()
    gradlePluginPortal()
  }
}

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    mavenCentral()
    google()
    maven {
      url = uri("https://artifact.bytedance.com/repository/Volcengine")
      content {
        includeGroupByRegex("com\\.pico\\..*")
      }
    }
  }
}

rootProject.name = "moshVR"

include(":core")
include(":app")
include(":app-pico")
include(":terminal-emulator")
include(":terminal-view")
