import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

val versionPropsFile = rootProject.file("version.properties")
check(versionPropsFile.isFile) { "Missing version.properties at ${versionPropsFile.absolutePath}" }
val versionProps = Properties().apply {
    versionPropsFile.inputStream().use { load(it) }
}
val appVersionCode = versionProps.getProperty("VERSION_CODE")?.trim()?.toIntOrNull()
    ?: error("Invalid or missing VERSION_CODE in version.properties")
val appVersionName = versionProps.getProperty("VERSION_NAME")?.trim()?.takeIf { it.isNotEmpty() }
    ?: error("Invalid or missing VERSION_NAME in version.properties")

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = if (keystorePropsFile.isFile) {
    Properties().apply { keystorePropsFile.inputStream().use { load(it) } }
} else {
    null
}
val hasReleaseSigning = keystoreProps != null &&
    !keystoreProps.getProperty("storeFile").isNullOrBlank() &&
    !keystoreProps.getProperty("storePassword").isNullOrBlank() &&
    !keystoreProps.getProperty("keyAlias").isNullOrBlank() &&
    !keystoreProps.getProperty("keyPassword").isNullOrBlank()

android {
    namespace = "com.drift.todo"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.drift.todo"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
    }

    if (hasReleaseSigning) {
        signingConfigs {
            create("release") {
                val props = requireNotNull(keystoreProps)
                storeFile = rootProject.file(props.getProperty("storeFile").trim())
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias").trim()
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }

    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

val allowUnsignedRelease = providers.gradleProperty("allowUnsignedRelease").map { it.toBoolean() }.orElse(false)
gradle.taskGraph.whenReady {
    val buildingReleasePackage = allTasks.any { task ->
        task.project == project && (task.name == "assembleRelease" || task.name == "bundleRelease")
    }
    if (buildingReleasePackage && !hasReleaseSigning && !allowUnsignedRelease.get()) {
        throw GradleException(
            "Release signing is not configured (missing keystore.properties). " +
                "Configure keystore.properties or pass -PallowUnsignedRelease=true for an unsigned local build.",
        )
    }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("com.google.dagger:hilt-android:2.52")
    ksp("com.google.dagger:hilt-compiler:2.52")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("androidx.arch.core:core-testing:2.2.0")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    // 3.8.0-alpha04 replaces the removed InputManager.getInstance() reflection with
    // Context.getSystemService(InputManager::class.java); 3.6.1/3.7.0 crash on API 37.
    androidTestImplementation("androidx.test.espresso:espresso-core:3.8.0-alpha04")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
