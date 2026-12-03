plugins { id("gaia.android.library") }
android { namespace = "com.gaiaframework.gaia.core.testing" }
dependencies {
    api(project(":core:domain"))
    api(project(":core:model"))
    api(libs.junit)
    api(libs.kotlinx.coroutines.test)
    api(libs.mockk)
    api(libs.turbine)
}
