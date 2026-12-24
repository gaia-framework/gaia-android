plugins { id("gaia.android.library") }
android { namespace = "com.gaiaframework.gaia.core.domain" }
dependencies {
    api(project(":core:common"))
    api(project(":sdk:code"))
    api(project(":core:model"))
    api(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
}
