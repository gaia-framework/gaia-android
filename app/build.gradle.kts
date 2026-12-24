import com.android.build.api.dsl.ManagedVirtualDevice.PageAlignment
import org.gradle.api.GradleException
import java.net.URI
import java.util.Properties

val localConfiguration =
    providers
        .fileContents(rootProject.layout.projectDirectory.file("local.properties"))
        .asText
        .orElse("")
        .map { contents ->
            Properties().apply { contents.reader().use(::load) }
        }

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
    alias(libs.plugins.detekt)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.baselineprofile)
}

fun configured(name: String): String =
    providers
        .gradleProperty(name)
        .orElse(providers.environmentVariable(name))
        .orElse(localConfiguration.map { properties -> properties.getProperty(name, "") })
        .orElse("")
        .get()

fun quoted(value: String): String = "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\""

// The release version lives in gradle.properties; release branches set it (see docs/release.md).
val versionNameValue = providers.gradleProperty("gaiaVersionName").get()

// Version codes grow with the version: MAJOR * 1,000,000 + MINOR * 1,000 + PATCH.
fun versionCodeFor(version: String): Int {
    val match =
        Regex("""(0|[1-9]\d{0,2})\.(0|[1-9]\d{0,2})\.(0|[1-9]\d{0,2})""").matchEntire(version)
            ?: throw GradleException("gaiaVersionName must be MAJOR.MINOR.PATCH with parts below 1000, not $version")
    val (major, minor, patch) = match.destructured
    return major.toInt() * 1_000_000 + minor.toInt() * 1_000 + patch.toInt()
}

val versionCodeValue =
    providers
        .gradleProperty("gaiaVersionCode")
        .map(String::toInt)
        .orElse(providers.provider { versionCodeFor(versionNameValue) })
        .get()
val productionCallback = "https://chat.gaiaframework.com/oauth/native/android/callback"
val productionAccountAccessCallback = "https://chat.gaiaframework.com/account-access/native/android/callback"
val productionIntegrationCallback = "https://chat.gaiaframework.com/integrations/native/android/callback"
val productionFirebaseApplicationId = configured("GAIA_FIREBASE_APPLICATION_ID_PRODUCTION")
val productionFirebaseApiKey = configured("GAIA_FIREBASE_API_KEY_PRODUCTION")
val productionFirebaseProjectId = configured("GAIA_FIREBASE_PROJECT_ID_PRODUCTION")
val productionFirebaseSenderId = configured("GAIA_FIREBASE_SENDER_ID_PRODUCTION")

val voiceServiceAcceptance = providers.gradleProperty("gaiaVoiceServiceAcceptance").orNull == "true"
if (voiceServiceAcceptance) layout.buildDirectory.set(layout.projectDirectory.dir("build-voice-service-acceptance"))

android {
    namespace = "com.gaiaframework.gaia"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.gaiaframework.gaia"
        minSdk = 26
        targetSdk = 37
        versionCode = versionCodeValue
        versionName = versionNameValue
        testInstrumentationRunner =
            if (voiceServiceAcceptance) "com.gaiaframework.gaia.NativeVoiceServiceRunner" else "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
    }

    flavorDimensions += "environment"
    productFlavors {
        create("development") {
            dimension = "environment"
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-dev"
            val callback = configured("GAIA_DEVELOPMENT_CALLBACK_URL").ifBlank { "https://example.ngrok.app/oauth/native/android/callback" }
            val callbackOrigin = runCatching { URI(callback).let { "${it.scheme}://${it.host}" } }.getOrDefault("https://example.ngrok.app")
            val accountAccessCallback =
                configured("GAIA_DEVELOPMENT_ACCOUNT_ACCESS_CALLBACK_URL")
                    .ifBlank { "$callbackOrigin/account-access/native/android/callback" }
            val integrationCallback =
                configured("GAIA_DEVELOPMENT_INTEGRATION_CALLBACK_URL")
                    .ifBlank { "$callbackOrigin/integrations/native/android/callback" }
            buildConfigField("String", "ENVIRONMENT", quoted("development"))
            buildConfigField("String", "OAUTH_CALLBACK_URL", quoted(callback))
            buildConfigField("String", "ACCOUNT_ACCESS_CALLBACK_URL", quoted(accountAccessCallback))
            buildConfigField("String", "INTEGRATION_CALLBACK_URL", quoted(integrationCallback))
            buildConfigField("String", "OAUTH_CLIENT_ID", quoted("gaia-android"))
            buildConfigField("String", "FIREBASE_APPLICATION_ID", quoted(configured("GAIA_FIREBASE_APPLICATION_ID_DEVELOPMENT")))
            buildConfigField("String", "FIREBASE_API_KEY", quoted(configured("GAIA_FIREBASE_API_KEY_DEVELOPMENT")))
            buildConfigField("String", "FIREBASE_PROJECT_ID", quoted(configured("GAIA_FIREBASE_PROJECT_ID_DEVELOPMENT")))
            buildConfigField("String", "FIREBASE_SENDER_ID", quoted(configured("GAIA_FIREBASE_SENDER_ID_DEVELOPMENT")))
            manifestPlaceholders["appLinkHost"] = runCatching { URI(callback).host }.getOrNull().orEmpty().ifBlank { "example.ngrok.app" }
            resValue(
                "string",
                "asset_statements",
                "[{\"include\":\"$callbackOrigin/.well-known/assetlinks.json\"}]",
            )
        }
        create("production") {
            dimension = "environment"
            buildConfigField("String", "ENVIRONMENT", quoted("production"))
            buildConfigField("String", "OAUTH_CALLBACK_URL", quoted(productionCallback))
            buildConfigField("String", "ACCOUNT_ACCESS_CALLBACK_URL", quoted(productionAccountAccessCallback))
            buildConfigField("String", "INTEGRATION_CALLBACK_URL", quoted(productionIntegrationCallback))
            buildConfigField("String", "OAUTH_CLIENT_ID", quoted("gaia-android"))
            buildConfigField("String", "FIREBASE_APPLICATION_ID", quoted(productionFirebaseApplicationId))
            buildConfigField("String", "FIREBASE_API_KEY", quoted(productionFirebaseApiKey))
            buildConfigField("String", "FIREBASE_PROJECT_ID", quoted(productionFirebaseProjectId))
            buildConfigField("String", "FIREBASE_SENDER_ID", quoted(productionFirebaseSenderId))
            manifestPlaceholders["appLinkHost"] = "chat.gaiaframework.com"
            resValue(
                "string",
                "asset_statements",
                "[{\"include\":\"https://chat.gaiaframework.com/.well-known/assetlinks.json\"}]",
            )
        }
        create("selfHosted") {
            initWith(getByName("production"))
            dimension = "environment"
            applicationIdSuffix = ".selfhosted"
            val callbackHost = configured("GAIA_SELF_HOSTED_CALLBACK_HOST").ifBlank { "connect.gaiaframework.com" }
            require(Regex("[a-z0-9]+(?:[.-][a-z0-9]+)*").matches(callbackHost))
            val website = "https://$callbackHost"
            buildConfigField("String", "ENVIRONMENT", quoted("selfHosted"))
            buildConfigField("String", "OAUTH_CALLBACK_URL", quoted("$website/oauth/native/android/callback"))
            buildConfigField("String", "ACCOUNT_ACCESS_CALLBACK_URL", quoted("$website/account-access/native/android/callback"))
            buildConfigField("String", "INTEGRATION_CALLBACK_URL", quoted("$website/integrations/native/android/callback"))
            listOf(
                "FIREBASE_APPLICATION_ID",
                "FIREBASE_API_KEY",
                "FIREBASE_PROJECT_ID",
                "FIREBASE_SENDER_ID",
            ).forEach { buildConfigField("String", it, quoted("")) }
            manifestPlaceholders["appLinkHost"] = callbackHost
            resValue("string", "asset_statements", "[{\"include\":\"$website/.well-known/assetlinks.json\"}]")
        }
    }

    buildTypes {
        debug {}
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            val path = configured("GAIA_ANDROID_KEYSTORE_PATH")
            if (path.isNotBlank()) {
                signingConfig =
                    signingConfigs.create("gaiaRelease") {
                        storeFile = file(path)
                        storePassword = configured("GAIA_ANDROID_KEYSTORE_PASSWORD")
                        keyAlias = configured("GAIA_ANDROID_KEY_ALIAS")
                        keyPassword = configured("GAIA_ANDROID_KEY_PASSWORD")
                    }
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    testOptions.managedDevices.localDevices {
        create("api26Phone") {
            device = "Pixel 2"
            apiLevel = 26
            systemImageSource = "aosp"
            testedAbi = "x86_64"
        }
        create("api37Phone") {
            device = "Pixel 6"
            apiLevel = 37
            systemImageSource = "aosp-atd"
            testedAbi = "x86_64"
            pageAlignment = PageAlignment.FORCE_16KB_PAGES
        }
    }
    sourceSets.getByName("test").java.srcDir("src/referenceComparisonTest/java")
    sourceSets.getByName("test").kotlin.srcDir("src/referenceComparisonTest/java")
    sourceSets.getByName("androidTest").java.srcDir("src/referenceComparisonTest/java")
    sourceSets.getByName("androidTest").kotlin.srcDir("src/referenceComparisonTest/java")
    if (voiceServiceAcceptance) {
        sourceSets.getByName("androidTest").java.srcDir("src/voiceServiceTest/java")
        sourceSets.getByName("androidTest").kotlin.srcDir("src/voiceServiceTest/java")
    }
}

baselineProfile {
    automaticGenerationDuringBuild = false
    saveInSrc = true
    mergeIntoMain = true
}

val verifyProductionEnvironment by tasks.registering {
    group = "verification"
    inputs.properties(
        mapOf(
            "callback" to productionCallback,
            "accountAccessCallback" to productionAccountAccessCallback,
            "integrationCallback" to productionIntegrationCallback,
            "firebaseApplicationId" to productionFirebaseApplicationId,
            "firebaseApiKey" to productionFirebaseApiKey,
            "firebaseProjectId" to productionFirebaseProjectId,
            "firebaseSenderId" to productionFirebaseSenderId,
        ),
    )
    doLast {
        val values = inputs.properties.mapValues { it.value.toString() }
        val firebaseKeys = listOf("firebaseApplicationId", "firebaseApiKey", "firebaseProjectId", "firebaseSenderId")
        val firebaseApplicationId = values["firebaseApplicationId"].orEmpty()
        val firebaseSenderId = values["firebaseSenderId"].orEmpty()
        val applicationIdSender = Regex("^1:([0-9]{6,}):android:[0-9a-fA-F]+$").matchEntire(firebaseApplicationId)?.groupValues?.get(1)
        val validApiKey = Regex("^AIza[0-9A-Za-z_-]{35}$").matches(values["firebaseApiKey"].orEmpty())
        if (values["callback"] != "https://chat.gaiaframework.com/oauth/native/android/callback" ||
            values["accountAccessCallback"] != "https://chat.gaiaframework.com/account-access/native/android/callback" ||
            values["integrationCallback"] != "https://chat.gaiaframework.com/integrations/native/android/callback" ||
            firebaseKeys.any { values[it].isNullOrBlank() } ||
            values["firebaseProjectId"] != "gaia-framework-production" ||
            applicationIdSender != firebaseSenderId ||
            !validApiKey
        ) {
            throw GradleException("Production GAIA and Firebase values do not match the approved release contract.")
        }
    }
}

tasks.matching { it.name.contains("ProductionRelease", ignoreCase = true) }.configureEach {
    dependsOn(verifyProductionEnvironment)
}

dependencies {
    androidTestImplementation(libs.hilt.testing)
    if (voiceServiceAcceptance) androidTestImplementation("androidx.work:work-testing:${libs.versions.work.get()}")
    kspAndroidTest(libs.hilt.compiler)
    implementation(project(":core:ui"))
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(project(":core:auth"))
    implementation(project(":core:common"))
    implementation(project(":core:data"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:domain"))
    implementation(project(":core:model"))
    implementation(project(":core:network"))
    implementation(project(":core:notifications"))
    implementation(project(":core:realtime"))
    implementation(project(":feature:shell"))
    implementation(project(":feature:auth"))
    implementation(project(":feature:home"))
    implementation(project(":feature:chats"))
    implementation(project(":feature:computers"))
    implementation(platform(libs.okhttp.bom))
    implementation(libs.okhttp.core)
    implementation(project(":feature:voice"))
    implementation(project(":feature:assistants"))
    implementation(project(":feature:prompts"))
    implementation(project(":feature:tasks"))
    implementation(project(":feature:projects"))
    implementation(project(":feature:code"))
    implementation(project(":feature:speech"))
    implementation(project(":feature:transcription"))
    implementation(project(":feature:media"))
    implementation(project(":feature:notifications"))
    implementation(project(":feature:integrations"))
    implementation(project(":feature:devices"))
    implementation(project(":feature:memory"))
    implementation(project(":feature:insights"))
    implementation(project(":feature:activity"))
    implementation(project(":feature:account"))
    implementation(project(":feature:settings"))
    implementation(project(":widget"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    implementation(libs.hilt.android)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    ksp(libs.hilt.compiler)
    ksp(libs.androidx.hilt.compiler)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(project(":core:testing"))
    androidTestImplementation(libs.androidx.media3.ui)
    androidTestImplementation(libs.androidx.browser)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.uiautomator)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(platform(libs.okhttp.bom))
    androidTestImplementation(libs.okhttp.core)
    androidTestImplementation(libs.livekit.android)
    androidTestImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation("com.squareup.okhttp3:okhttp-tls")
    androidTestImplementation(libs.retrofit.core)
    androidTestImplementation(libs.retrofit.kotlinx.serialization)
    androidTestImplementation(libs.kotlinx.serialization.json)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    baselineProfile(project(":benchmark"))
}
