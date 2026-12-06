/*
 * Copyright 2026 Kazimierz Pogoda / Xemantic
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import com.vanniktech.maven.publish.MavenPublishBaseExtension
import org.jetbrains.dokka.gradle.DokkaExtension
import org.jetbrains.dokka.gradle.engine.plugins.DokkaHtmlPluginParameters
import org.jreleaser.model.Active

plugins {
    base
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.maven.publish) apply false
    alias(libs.plugins.dokka) apply false
    alias(libs.plugins.version.catalog.update)
    alias(libs.plugins.jreleaser)
    alias(libs.plugins.xemantic.conventions)
}

xemantic {
    description = "API-friendly data classes for Kotlin"
    inceptionYear = "2026"
    applyAllConventions()
}

fun MavenPomDeveloperSpec.projectDevs() {
    developer {
        id = "morisil"
        name = "Kazik Pogoda"
        url = "https://github.com/morisil"
    }
}

// Capture xemantic extension values for use in subprojects
val projectDescription = xemantic.description
val projectInceptionYear = xemantic.inceptionYear
val gitHubAccount = xemantic.gitHubAccount
val organizationName = xemantic.organization
val organizationUrl = xemantic.organizationUrl

allprojects {
    group = "com.xemantic.kotlin"
    repositories {
        mavenCentral()
    }
}

subprojects {

    // A repository inside the build directory, holding exactly what a release would publish. The
    // Gradle plugin's functional tests resolve the whole toolchain from it, the way a consumer
    // resolves it from Maven Central: see xemantic-kotlin-data-api-gradle-plugin/build.gradle.kts
    plugins.withId("maven-publish") {
        configure<PublishingExtension> {
            repositories {
                maven {
                    name = "functionalTest"
                    url = uri(rootProject.layout.buildDirectory.dir("functional-test-repo"))
                }
            }
        }
    }

    plugins.withId("com.vanniktech.maven.publish.base") {
        configure<MavenPublishBaseExtension> {

            signAllPublications()

            publishToMavenCentral(
                automaticRelease = true
            )

            pom {

                name = project.name
                description = projectDescription
                inceptionYear = projectInceptionYear
                url = "https://github.com/${gitHubAccount}/${rootProject.name}"

                organization {
                    name = organizationName
                    url = organizationUrl
                }

                licenses {
                    license {
                        name = "The Apache License, Version 2.0"
                        url = "https://www.apache.org/licenses/LICENSE-2.0.txt"
                        distribution = "https://www.apache.org/licenses/LICENSE-2.0.txt"
                    }
                }

                scm {
                    url = "https://github.com/${gitHubAccount}/${rootProject.name}"
                    connection = "scm:git:git://github.com/${gitHubAccount}/${rootProject.name}.git"
                    developerConnection = "scm:git:ssh://git@github.com/${gitHubAccount}/${rootProject.name}.git"
                }

                ciManagement {
                    system = "GitHub"
                    url = "https://github.com/${gitHubAccount}/${rootProject.name}/actions"
                }

                issueManagement {
                    system = "GitHub"
                    url = "https://github.com/${gitHubAccount}/${rootProject.name}/issues"
                }

                developers {
                    projectDevs()
                }

            }

        }
    }

    plugins.withId("org.jetbrains.dokka") {
        configure<DokkaExtension> {
            pluginsConfiguration.named<DokkaHtmlPluginParameters>("html") {
                footerMessage.set("© 2026 Xemantic")
            }
        }
    }

}

// Nothing is uploaded, and so nothing announced, before every module has been built and tested.
// No publishing task depends on a test by itself, and the conventions make jreleaserAnnounce
// depend on the publishing tasks plus the *root* build only, which does nothing here: in a
// parallel build the release was announced while the tests - those of
// xemantic-kotlin-data-api-test, which publishes nothing, above all - were still running. The
// release bundle itself is uploaded only once the whole build succeeded; a snapshot is uploaded by
// the repository tasks themselves, hence holding those back too.
val everyBuild = subprojects.map { "${it.path}:build" }
subprojects {
    tasks.matching {
        it.name == "publishToMavenCentral" || it.name.endsWith("ToMavenCentralRepository")
    }.configureEach {
        dependsOn(everyBuild)
    }
}

// version-catalog-update rewrites gradle/libs.versions.toml in place; with keepUnusedVersions =
// false it deletes any version not referenced by a [libraries]/[plugins] entry. kotlinTarget and
// javaTarget are read only from build scripts (libs.versions.*/findVersion in build-logic), so
// both are kept to survive the rewrite.
versionCatalogUpdate {
    sortByKey = false
    keep {
        versions = setOf("kotlinTarget", "javaTarget")
        keepUnusedVersions = false
    }
}

val releaseAnnouncementSubject = """🚀 ${rootProject.name} $version has been released!"""
val releaseAnnouncement = """
$releaseAnnouncementSubject

${xemantic.description}

${xemantic.releasePageUrl}
""".trim()

jreleaser {

    announce {
        webhooks {
            create("discord") {
                active = Active.ALWAYS
                message = releaseAnnouncement
                messageProperty = "content"
                structuredMessage = true
            }
        }
        linkedin {
            active = Active.ALWAYS
            subject = releaseAnnouncementSubject
            message = releaseAnnouncement
        }
        bluesky {
            active = Active.ALWAYS
            status = releaseAnnouncement
        }
    }

}
