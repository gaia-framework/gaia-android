plugins {
    id("gaia.android.library")
    alias(libs.plugins.kotlin.serialization)
}
android { namespace = "com.gaiaframework.gaia.core.model" }
dependencies {
    api(project(":core:common"))
    api(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}
