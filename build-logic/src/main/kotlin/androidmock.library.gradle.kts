import org.gradle.api.credentials.PasswordCredentials
import org.gradle.api.publish.maven.tasks.PublishToMavenRepository

plugins {
    id("org.jetbrains.kotlin.jvm")
    `java-library`
    `maven-publish`
}

kotlin {
    jvmToolchain(17)
}

java {
    withSourcesJar()
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
dependencies {
    testImplementation(libs.findLibrary("kotlin-test").get())
}

tasks.test {
    useJUnitPlatform()
}

val projectUrl = "https://github.com/Avtobot22/android-mock-server"
publishing {
    publications {
        register<MavenPublication>("mavenJava") {
            from(components["java"])
            pom {
                name.set(project.name)
                description.set("HTTP mock SDK for Android and JVM")
                url.set(projectUrl)
                scm {
                    url.set(projectUrl)
                    connection.set("scm:git:$projectUrl.git")
                }
            }
        }
    }
    repositories {
        maven {
            name = "githubPackages"
            url = uri("https://maven.pkg.github.com/avtobot22/android-mock-server")
            credentials(PasswordCredentials::class)
        }
    }
}

tasks.withType<PublishToMavenRepository>().configureEach {
    val isRelease = !project.version.toString().endsWith("-SNAPSHOT")
    doFirst {
        check(isRelease) { "Publishing to GitHub Packages requires a vX.Y.Z tag at HEAD." }
    }
}
