import java.util.Base64
import java.net.URI

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hilt.android)
}

val descriptionTranslationBaseUrl = providers.gradleProperty("descriptionTranslationBaseUrl")
    .orElse(providers.environmentVariable("DESCRIPTION_TRANSLATION_BASE_URL"))
    .orElse("")
    .get().trim().trimEnd('/')
if (descriptionTranslationBaseUrl.isNotEmpty()) {
    val origin = URI(descriptionTranslationBaseUrl)
    require(origin.scheme == "https" && !origin.host.isNullOrBlank() &&
        origin.rawUserInfo == null && origin.rawQuery == null &&
        origin.rawFragment == null && origin.rawPath.orEmpty().isEmpty()) {
        "descriptionTranslationBaseUrl must be an HTTPS origin"
    }
}

val releaseVersionCodeProvider = providers.gradleProperty("releaseVersionCode").orElse("1")
val releaseVersionNameProvider = providers.gradleProperty("releaseVersionName").orElse("0.1.0")
val releaseKeystorePathProvider = providers.environmentVariable("ANDROID_KEYSTORE_PATH")
val releaseKeystoreBase64Provider = providers.environmentVariable("ANDROID_KEYSTORE_BASE64")
val releaseKeystorePasswordProvider = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD")
val releaseKeyAliasProvider = providers.environmentVariable("ANDROID_KEY_ALIAS")
val releaseKeyPasswordProvider = providers.environmentVariable("ANDROID_KEY_PASSWORD")
fun decodeReleaseKeystore(): File? {
    val explicitPath = releaseKeystorePathProvider.orNull
    if (!explicitPath.isNullOrBlank()) {
        return file(explicitPath)
    }

    val base64Value = releaseKeystoreBase64Provider.orNull ?: return null
    val outputFile = layout.buildDirectory.file("generated/signing/release-keystore.jks").get().asFile

    if (!outputFile.exists()) {
        outputFile.parentFile.mkdirs()
        outputFile.writeBytes(Base64.getDecoder().decode(base64Value))
    }

    return outputFile
}

val releaseKeystoreFile = decodeReleaseKeystore()
val hasReleaseSigning = releaseKeystoreFile != null &&
    !releaseKeystorePasswordProvider.orNull.isNullOrBlank() &&
    !releaseKeyAliasProvider.orNull.isNullOrBlank() &&
    !releaseKeyPasswordProvider.orNull.isNullOrBlank()

android {
    namespace = "com.kraat.lostfilmnewtv"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.outside.lostfilmnewtv"
        minSdk = 29
        targetSdk = 37
        versionCode = releaseVersionCodeProvider.get().toInt()
        versionName = releaseVersionNameProvider.get()
        buildConfigField("String", "DESCRIPTION_TRANSLATION_BASE_URL", "\"$descriptionTranslationBaseUrl\"")
        testInstrumentationRunner = "com.kraat.lostfilmnewtv.HiltTestRunner"
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = releaseKeystoreFile
                storePassword = releaseKeystorePasswordProvider.orNull
                keyAlias = releaseKeyAliasProvider.orNull
                keyPassword = releaseKeyPasswordProvider.orNull
            }
        }
    }

    buildTypes {
        release {
            // Enable release shrinking to reduce APK size and strip unused bytecode/resources.
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        animationsDisabled = true
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        optIn.addAll(
            "androidx.compose.foundation.ExperimentalFoundationApi",
            "androidx.compose.ui.ExperimentalComposeUiApi",
        )
    }
}

ksp {
    arg("room.schemaLocation", layout.projectDirectory.dir("schemas").asFile.path)
}

// Hilt 2.61 ships a Kotlin 2.3 reader. Keep its processor aligned with the compiler.
configurations.matching { it.name.startsWith("hiltAnnotationProcessor") }.configureEach {
    dependencies.add(project.dependencies.create("org.jetbrains.kotlin:kotlin-metadata-jvm:${libs.versions.kotlin.get()}"))
}

// Attach Mockito at JVM startup, including on hosts that reject dynamic agent loading.
val mockitoAgent = configurations.create("mockitoAgent") {
    isCanBeConsumed = false
    isTransitive = false
}

dependencies {
    mockitoAgent(libs.mockito.core)
    implementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(platform(libs.androidx.compose.bom))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.tvprovider)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.jsoup)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.okhttp)
    implementation(libs.androidx.security.crypto)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.zxing.core)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    ksp(libs.androidx.room.compiler)
    implementation(libs.hilt.android)
    implementation(libs.hilt.lifecycle.viewmodel.compose)
    ksp(libs.hilt.android.compiler)
    implementation(libs.hilt.work)
    ksp(libs.hilt.work.compiler)

    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit4)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.hilt.android.testing)
    kspTest(libs.hilt.android.compiler)
    testImplementation(libs.mockito.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.hilt.android.testing)
    kspAndroidTest(libs.hilt.android.compiler)
}

// Lint reads Hilt/KSP sources. Finish generating them before analysis, including parallel CI builds.
tasks.configureEach {
    when (name) {
        "lintAnalyzeDebugUnitTest" -> dependsOn("hiltJavaCompileDebugUnitTest")
        "lintAnalyzeDebugAndroidTest" -> dependsOn("hiltJavaCompileDebugAndroidTest")
    }
}

// Robolectric uses Java2D pixel buffers on Linux; isolate batches and allow enough heap for TV screens.
tasks.withType<Test>().configureEach {
    val agent = mockitoAgent.elements
    jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-javaagent:${agent.get().single().asFile}") })
    maxHeapSize = "1g"
    forkEvery = 20
}
