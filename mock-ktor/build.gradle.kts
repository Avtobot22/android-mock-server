plugins {
    id("androidmock.library")
}

dependencies {
    api(project(":mock-core"))
    api(libs.ktor.client.core)
    api(libs.ktor.client.mock)
    testImplementation(libs.ktor.client.logging)
}
