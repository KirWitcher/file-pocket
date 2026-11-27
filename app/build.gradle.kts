plugins { id("com.android.application") version "9.5.1" }
android {
    namespace = "dev.kiril.files"
    compileSdk { version = release(37) }
    defaultConfig {
        applicationId = "dev.kiril.files"
        minSdk = 26
        targetSdk = 34
        versionCode = 4
        versionName = "1.3"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
