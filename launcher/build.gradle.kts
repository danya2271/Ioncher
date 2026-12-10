plugins {
    id("com.android.application")
}
android {
    namespace = "dev.ioncher.launcher"
    compileSdk = 37
    ndkVersion = "27.3.13750724"
    defaultConfig {
        applicationId = "dev.ioncher.launcher"
        minSdk = 34
        targetSdk = 37
        versionCode = 33
        versionName = "0.1.31-dev"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        externalNativeBuild {
            cmake { cppFlags += listOf("-std=c++20", "-Wall", "-Wextra", "-Werror") }
        }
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
    buildTypes {
        release {
            isMinifyEnabled = false
            // Release signing is configured by the owner, never with the debug key.
        }
    }
}
dependencies {
    implementation(project(":bridge-api"))
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
