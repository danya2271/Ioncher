plugins {
    id("com.android.application")
}
android {
    namespace = "dev.ioncher.hook"
    buildFeatures { aidl = true }
    compileSdk = 37
    ndkVersion = "27.3.13750724"
    defaultConfig {
        applicationId = "dev.ioncher.hook"
        minSdk = 34
        targetSdk = 37
        versionCode = 25
        versionName = "0.1.23-dev"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }
    externalNativeBuild {
        cmake {
            path = file("../native/CMakeLists.txt")
            version = "4.1.2"
        }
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
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
