plugins {
    id("androidmock.library")
}

apply(plugin = "org.jetbrains.kotlin.plugin.serialization")

dependencies {
    api(libs.serialization.json)
}
