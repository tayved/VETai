plugins {
 id("com.android.application")
 id("org.jetbrains.kotlin.android")
}
android {
 namespace = "com.aihub.app"
 compileSdk = 35
 defaultConfig {
  applicationId = "com.aihub.app"
  minSdk = 24
  targetSdk = 35
  versionCode = 1
  versionName = "1.0.0"
  testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  buildConfigField("String", "API_BASE_URL", "\"https://vt-ai-assistant-api.tayved.workers.dev\"")
  buildConfigField("String", "SEARCH_BASE_URL", "\"https://search-worker.tayved.workers.dev\"")
  buildConfigField("String", "FILE_BASE_URL", "\"https://file-worker.tayved.workers.dev\"")
 }
 buildTypes { release { isMinifyEnabled = false; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") } }
 compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
 kotlinOptions { jvmTarget = "17" }
 buildFeatures { viewBinding = true; buildConfig = true }
}
dependencies {
 implementation("androidx.core:core-ktx:1.13.1")
 implementation("androidx.appcompat:appcompat:1.7.0")
 implementation("com.google.android.material:material:1.12.0")
 implementation("androidx.constraintlayout:constraintlayout:2.1.4")
 implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
 implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.6")
 implementation("androidx.activity:activity-ktx:1.9.2")
 implementation("androidx.recyclerview:recyclerview:1.3.2")
 implementation("com.squareup.okhttp3:okhttp:4.12.0")
 implementation("io.coil-kt:coil:2.7.0")
 implementation("androidx.media3:media3-exoplayer:1.5.1")
 implementation("androidx.media3:media3-ui:1.5.1")
 implementation("dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.9")
 implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}