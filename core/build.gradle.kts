plugins {
  alias(libs.plugins.android.library)
  alias(libs.plugins.jetbrains.kotlin.android)
  alias(libs.plugins.kotlin.serialization)
}

android {
  namespace = "dev.neyham.moshvr.core"
  compileSdk = 34

  defaultConfig {
    minSdk = 34
    consumerProguardFiles("consumer-rules.pro")
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  kotlinOptions { jvmTarget = "17" }
}

dependencies {
  api(project(":terminal-emulator"))
  api(project(":terminal-view"))

  implementation(libs.androidx.core.ktx)
  api(libs.connectbot.sshlib)
  api(libs.okhttp)
  api(libs.kotlinx.serialization.json)
  api(libs.kotlinx.coroutines.android)

  testImplementation("junit:junit:4.13.2")
  testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
  testImplementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
}
