plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// CI retains its established output directory; Android runtime sources now live in shared.
tasks.register<Sync>("stageInferenceAars") {
    dependsOn(":shared:stageInferenceAars")
    from(project(":shared").layout.buildDirectory.dir("outputs/inference-aars"))
    into(layout.buildDirectory.dir("outputs/inference-aars"))
}

android {
    sourceSets.getByName("main").assets.srcDir(rootProject.file("desktopApp/src/main/resources/skins"))
    namespace = "dev.mangaflow"
    compileSdk = 37
    compileSdkMinor = 2
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "dev.mangaflow"
        minSdk = 26
        targetSdk = 35
        versionCode = providers.gradleProperty("mangaVersionCode").orElse("1").get().toInt()
        versionName = providers.gradleProperty("mangaVersionName").orElse("0.1.0-dev").get()
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    lint {
        abortOnError = true
        checkAllWarnings = true
        checkDependencies = true
        // Full Lint is an explicit CI option; assemble still compiles and runs R8.
        checkReleaseBuilds = false
        warningsAsErrors = false
        htmlReport = true
        xmlReport = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // Source scripts use the pinned QuickJS AAR in the base APK, including every supported ABI.
        // Preserve its native bytes so release packaging can compare them with that exact AAR.
        jniLibs.useLegacyPackaging = true
        jniLibs.keepDebugSymbols += "**/libquickjs.so"
        jniLibs.excludes += setOf("**/libtensorflowlite_jni.so", "**/libonnxruntime.so",
            "**/libonnxruntime4j_jni.so")
    }
}

// Lint analyzes sources; executable test tasks remain disabled.
tasks.configureEach {
    if (!name.contains("lint", ignoreCase = true) && name.contains("test", ignoreCase = true)) {
        enabled = false
    }
}
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    enabled = false
}

dependencies {
    implementation(project(":shared"))
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.webkit:webkit:1.14.0")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("io.coil-kt.coil3:coil-compose:3.2.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.2.0")
    implementation("me.saket.telephoto:zoomable-image-coil3:0.16.0")
    implementation("me.saket.telephoto:sub-sampling-image:0.16.0")
    implementation("dev.chrisbanes.haze:haze:2.1.0")
    implementation("dev.chrisbanes.haze:haze-blur:2.1.0")
    implementation("dev.chrisbanes.haze:haze-blur-material3:2.1.0")
    implementation("dev.chrisbanes.haze:haze-blur-materials:2.1.0")
    implementation("dev.chrisbanes.haze:haze-glass:2.1.0")
    implementation("dev.chrisbanes.haze:haze-glass-material3:2.1.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Optional panel models run locally; weights are explicitly downloaded by the user.
    implementation("org.jsoup:jsoup:1.18.3")
}
