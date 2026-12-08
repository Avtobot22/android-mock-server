pluginManagement {
    includeBuild("build-logic")
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
    }
}
rootProject.name = "android-mock-server"
include(":mock-core", ":mock-okhttp", ":mock-okhttp-server", ":mock-ktor")

val releaseTagPattern = Regex("""v(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)""")
val releaseTags = if (layout.settingsDirectory.file(".git").asFile.exists()) {
    providers.exec {
        workingDir(layout.settingsDirectory)
        commandLine("git", "tag", "--points-at", "HEAD", "--list", "v*")
    }.standardOutput.asText.get().lineSequence().filter(releaseTagPattern::matches).toList()
} else {
    emptyList()
}
check(releaseTags.size <= 1) { "HEAD has multiple SDK release tags: $releaseTags" }
val releaseTag = releaseTags.singleOrNull()
providers.gradleProperty("sdkReleaseTag").orNull?.let { expectedTag ->
    check(releaseTag == expectedTag) { "Expected SDK release tag '$expectedTag' at HEAD, found $releaseTags" }
}

run {
    val sdkVersion = releaseTag?.removePrefix("v") ?: "0.1.0-SNAPSHOT"
    gradle.lifecycle.beforeProject {
        group = "io.github.avtobot22.androidmock"
        version = sdkVersion
    }
}
