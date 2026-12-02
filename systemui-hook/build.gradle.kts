plugins {
    id("com.android.application")
}
android {
    namespace = "dev.ioncher.hook"
    compileSdk = 37
    defaultConfig {
        applicationId = "dev.ioncher.hook"
        minSdk = 34
        targetSdk = 37
        versionCode = 4
        versionName = "0.1.3-dev"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    flavorDimensions += "xposedApi"
    productFlavors {
        create("legacy") { dimension = "xposedApi" }
        create("modern") { dimension = "xposedApi" }
    }
    packaging { resources.merges += "META-INF/xposed/*" }
}
dependencies {
    implementation(project(":bridge-api"))
    "legacyCompileOnly"("de.robv.android.xposed:api:82")
    "modernCompileOnly"("io.github.libxposed:api:101.0.1")
    implementation("org.luckypray:dexkit:2.3.1")
}
