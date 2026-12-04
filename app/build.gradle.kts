import org.gradle.api.tasks.Copy
import java.io.File
import java.security.MessageDigest
import java.util.Properties

val releaseSigningPropertiesFile = rootProject.file("signing.properties")
val releaseSigningProperties = Properties().apply {
    if (releaseSigningPropertiesFile.isFile) {
        releaseSigningPropertiesFile.inputStream().use(::load)
    }
}
fun signingProperty(name: String, envName: String): String? =
    releaseSigningProperties.getProperty(name)?.takeIf { it.isNotBlank() }
        ?: System.getenv(envName)?.takeIf { it.isNotBlank() }

val releaseStoreFilePath = signingProperty("storeFile", "RELEASE_STORE_FILE")
val releaseStorePassword = signingProperty("storePassword", "RELEASE_STORE_PASSWORD")
val releaseKeyAlias = signingProperty("keyAlias", "RELEASE_KEY_ALIAS")
val releaseKeyPassword = signingProperty("keyPassword", "RELEASE_KEY_PASSWORD")
val hasReleaseSigning = listOf(
    releaseStoreFilePath,
    releaseStorePassword,
    releaseKeyAlias,
    releaseKeyPassword
).all { !it.isNullOrBlank() }

val loopBridgeVersionCodeValue = 124
val loopBridgeVersionNameValue = "1.0.124"

// Consent is tied to the exact agreement and privacy-policy bytes. Any edit changes this
// revision automatically, so an in-place update asks existing users to review the new text once.
val privacyConsentRevision = MessageDigest.getInstance("SHA-256").let { digest ->
    listOf(
        file("src/main/res/raw/user_agreement.txt"),
        file("src/main/res/raw/privacy_policy.txt")
    ).forEach { policyFile ->
        if (!policyFile.isFile) {
            throw GradleException("missing consent document: ${policyFile.name}")
        }
        digest.update(policyFile.name.toByteArray())
        digest.update(byteArrayOf(0))
        policyFile.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count <= 0) break
                digest.update(buffer, 0, count)
            }
        }
        digest.update(byteArrayOf(0))
    }
    digest.digest().joinToString("") { "%02x".format(it) }
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.sam.closedloop"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.sam.closedloop"
        minSdk = 24
        targetSdk = 35
        ndk {
            abiFilters += "arm64-v8a"
        }
        versionCode = loopBridgeVersionCodeValue
        versionName = loopBridgeVersionNameValue
        manifestPlaceholders["bridgeForegroundServiceTypes"] = "specialUse"
        buildConfigField(
            "String",
            "PRIVACY_CONSENT_REVISION",
            "\"$privacyConsentRevision\""
        )
        resValue(
            "string",
            "loopbridge_build_id",
            "$loopBridgeVersionCodeValue"
        )
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = File(requireNotNull(releaseStoreFilePath))
                storePassword = requireNotNull(releaseStorePassword)
                keyAlias = requireNotNull(releaseKeyAlias)
                keyPassword = requireNotNull(releaseKeyPassword)
            }
        }
    }

    buildTypes {
        debug {
            // Uses the standard Android debug keystore so anyone can build out of the box.
        }

        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        viewBinding = true
        compose = true
        buildConfig = true
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

val loopBridgeVersionName = android.defaultConfig.versionName ?: "1.0.0"

fun registerLoopBridgeApkCopy(buildType: String) {
    val capitalized = buildType.replaceFirstChar { it.uppercase() }
    val taskName = "packageLoopBridge$capitalized"
    tasks.register<Copy>(taskName) {
        dependsOn("assemble$capitalized")
        from(layout.buildDirectory.dir("outputs/apk/$buildType"))
        include("*.apk")
        rename { "loopbridge-v$loopBridgeVersionName-$buildType.apk" }
        into(layout.buildDirectory.dir("outputs/apk/loopbridge"))
    }
    tasks.matching { it.name == "assemble$capitalized" }.configureEach { finalizedBy(taskName) }
}

registerLoopBridgeApkCopy("debug")
registerLoopBridgeApkCopy("release")

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")
    implementation("com.google.re2j:re2j:1.8")
    implementation("androidx.work:work-runtime-ktx:2.9.0")
    implementation("com.google.code.gson:gson:2.11.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
