plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.dmgate"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.dmgate"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        // Learn build (-Pgate.learn=true): logs every Instagram screen's view IDs and blocks nothing.
        buildConfigField("boolean", "LEARN_MODE", (project.findProperty("gate.learn") == "true").toString())
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303") // Android's org.json is stubbed in JVM unit tests
}
