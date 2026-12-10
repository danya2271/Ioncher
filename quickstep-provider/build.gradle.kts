plugins { id("com.android.application") }
android {
    namespace = "dev.ioncher.quickstep"
    compileSdk = 37
    defaultConfig {
        applicationId = "dev.ioncher.quickstep"
        minSdk = 34
        targetSdk = 37
        versionCode = 30
        versionName = "0.1.28-dev"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    implementation(project(":bridge-api"))
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
