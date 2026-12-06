plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.jetbrains.kotlin.android)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

fun picoSigningReady(): Boolean {
  val storeFilePath = (findProperty("MOSHVR_PICO_STORE_FILE") as String?
    ?: findProperty("MOSHVR_STORE_FILE") as String?)?.trim().orEmpty()
  val storePassword = (findProperty("MOSHVR_PICO_STORE_PASSWORD") as String?
    ?: findProperty("MOSHVR_STORE_PASSWORD") as String?)?.trim().orEmpty()
  val keyAlias = (findProperty("MOSHVR_PICO_KEY_ALIAS") as String?
    ?: findProperty("MOSHVR_KEY_ALIAS") as String?)?.trim().orEmpty()
  val keyPassword = (findProperty("MOSHVR_PICO_KEY_PASSWORD") as String?
    ?: findProperty("MOSHVR_KEY_PASSWORD") as String?)?.trim().orEmpty()
  if (storeFilePath.isEmpty() || storePassword.isEmpty() || keyAlias.isEmpty() || keyPassword.isEmpty()) {
    return false
  }
  return file(storeFilePath).isFile
}

android {
  namespace = "dev.neyham.moshvr.pico"
  compileSdk = 36

  defaultConfig {
    applicationId = "dev.neyham.moshvr.pico"
    minSdk = 35 // PICO OS 6 (Android 15+)
    targetSdk = 35
    versionCode = 1
    versionName = "0.2.0-pico"
    ndk { abiFilters += "arm64-v8a" }
  }

  packaging {
    resources.pickFirsts.add("META-INF/LICENSE")
    resources.pickFirsts.add("META-INF/LICENSE.txt")
    resources.pickFirsts.add("META-INF/NOTICE")
    resources.pickFirsts.add("META-INF/NOTICE.txt")
    // Extract libmosh_client.so from :core so it can be exec'd from nativeLibraryDir.
    jniLibs.useLegacyPackaging = true
  }

  lint {
    abortOnError = true
    checkReleaseBuilds = true
  }

  signingConfigs {
    if (picoSigningReady()) {
      create("release") {
        val storePath = (findProperty("MOSHVR_PICO_STORE_FILE") as String?
          ?: findProperty("MOSHVR_STORE_FILE") as String)
        storeFile = file(storePath)
        storePassword = (findProperty("MOSHVR_PICO_STORE_PASSWORD") as String?
          ?: findProperty("MOSHVR_STORE_PASSWORD") as String)
        keyAlias = (findProperty("MOSHVR_PICO_KEY_ALIAS") as String?
          ?: findProperty("MOSHVR_KEY_ALIAS") as String)
        keyPassword = (findProperty("MOSHVR_PICO_KEY_PASSWORD") as String?
          ?: findProperty("MOSHVR_KEY_PASSWORD") as String)
        enableV2Signing = true
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfigs.findByName("release")?.let { signingConfig = it }
    }
  }

  buildFeatures {
    compose = true
    buildConfig = true
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  kotlinOptions { jvmTarget = "17" }
}

dependencies {
  implementation(project(":core"))
  implementation(project(":terminal-emulator"))
  implementation(project(":terminal-view"))

  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)

  // PICO OS 6 Spatial SDK
  implementation(platform(libs.pico.spatial.bom))
  implementation(libs.pico.spatial.core)
  implementation(libs.pico.spatial.ui.platform)
  implementation(libs.pico.spatial.ui.foundation)
  implementation(libs.pico.spatial.ui.design)
  implementation(libs.pico.spatial.sense)
  implementation(libs.pico.spatial.tracking)

  testImplementation("junit:junit:4.13.2")
}

// Required by PICO Spatial UI: spatial-ui-foundation provides the spatial Compose UI/Foundation runtime.
configurations.all {
  resolutionStrategy {
    exclude("androidx.compose.ui", "ui")
    exclude("androidx.compose.ui", "ui-graphics")
    exclude("androidx.compose.ui", "ui-text")
    exclude("androidx.compose.foundation", "foundation")
  }
}

gradle.taskGraph.whenReady {
  val storeTask = allTasks.any { task ->
    task.project == project && (
      task.name == "assembleRelease" ||
        task.name == "bundleRelease" ||
        task.name == "packageRelease"
      )
  }
  if (storeTask && !picoSigningReady()) {
    throw GradleException(
      "PICO release signing is fail-closed. Configure MOSHVR_PICO_STORE_* (or MOSHVR_STORE_*) in ~/.gradle/gradle.properties.",
    )
  }
}
