plugins {
    id("androidmock.library")
}

dependencies {
    api(project(":mock-core"))
    api(libs.okhttp)
    implementation(libs.mockwebserver)
    testImplementation(libs.retrofit)
}
