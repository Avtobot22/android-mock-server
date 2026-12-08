plugins {
    id("androidmock.library")
}

dependencies {
    api(project(":mock-core"))
    api(libs.okhttp)
    testImplementation(libs.retrofit)
}
