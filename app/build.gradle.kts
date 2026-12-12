plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "jp.showyou.nfcapdutool"
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = "jp.showyou.nfcapdutool"
        minSdk = 26
        targetSdk = 35
        versionCode = 9
        versionName = "0.8.1"
    }
    signingConfigs.getByName("debug") { storeFile = rootProject.file(".tools/debug.keystore") }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    lint { abortOnError = true }
}
dependencies { testImplementation("junit:junit:4.13.2") }
