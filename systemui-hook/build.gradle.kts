plugins {
    id("com.android.application")
}
android {
    namespace = "dev.ioncher.hook"
    compileSdk = 37
    defaultConfig {
        applicationId = "dev.ioncher.hook"
        minSdk = 35
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0-dev"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging { resources.merges += "META-INF/xposed/*" }
}
dependencies {
    implementation(project(":bridge-api"))
    compileOnly("io.github.libxposed:api:101.0.1")
    implementation("org.luckypray:dexkit:2.3.1")
}
