// Top-level build file where you can add configuration options common to all sub-projects/modules.
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.artifacts.ProjectDependency

buildscript {
    dependencies {
        constraints {
            // Patch vulnerable transitive build-plugin dependencies pulled in by AGP.
            classpath("org.bouncycastle:bcprov-jdk18on:1.87")
            classpath("org.bouncycastle:bcpkix-jdk18on:1.87")
            classpath("org.bouncycastle:bcutil-jdk18on:1.87")
            classpath("org.bitbucket.b_c:jose4j:0.9.6")
            classpath("org.jdom:jdom2:2.0.6.1")
            classpath("org.apache.commons:commons-lang3:3.18.0")
            classpath("com.google.guava:guava:33.7.2-jre")

            // Remove once Kover's coverage reporter requires FreeMarker 2.3.35 or later.
            classpath("org.freemarker:freemarker:2.3.35")
        }
    }
}

@Suppress("DSL_SCOPE_VIOLATION") // TODO: Remove once KTIJ-19369 is fixed
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.nexus)
    alias(libs.plugins.kover)
}

tasks.register<Delete>("clean") {
    group = "build"
    description = "Deletes the root project build directory"
    delete(rootProject.layout.buildDirectory)
}

// Git Hooks Setup - Project-wide development tooling
tasks.register("setupGitHooks") {
    description = "Configure Git to use hooks from scripts/git-hooks directory"
    group = "setup"

    doLast {
        // Check current hooks path configuration
        val currentHooksPath = try {
            providers.exec {
                commandLine("git", "config", "--get", "core.hooksPath")
                isIgnoreExitValue = true
            }.standardOutput.asText.get().trim()
        } catch (e: Exception) {
            ""
        }

        when {
            currentHooksPath == "scripts/git-hooks" -> {
                println("✅ Git hooks already configured correctly")
            }
            else -> {
                // Always configure to use scripts/git-hooks directory
                providers.exec {
                    commandLine("git", "config", "core.hooksPath", "scripts/git-hooks")
                }.result.get()
                println("🔧 Configured Git to use scripts/git-hooks/ directory for hooks")
            }
        }

        // Make hook scripts executable
        val hooksDir = file("scripts/git-hooks")
        if (hooksDir.exists() && hooksDir.isDirectory) {
            hooksDir.listFiles()?.forEach { hookFile ->
                if (hookFile.isFile) {
                    hookFile.setExecutable(true)
                    println("📋 Made ${hookFile.name} executable")
                }
            }
        } else {
            println("⚠️ Hooks directory not found: scripts/git-hooks")
        }

        println("✅ Git hooks setup complete!")
    }
}

// Auto-run setup when any subproject builds
subprojects {
    tasks.matching { it.name == "build" || it.name.startsWith("assemble") }.configureEach {
        dependsOn(rootProject.tasks.named("setupGitHooks"))
    }
    // AGP 9 disables unit tests for non-tested build types (such as release) by default.
    // Keep release unit tests enabled for Android libraries (CI + Kover) and the sample app.
    plugins.withId("com.android.library") {
        extensions.configure<com.android.build.api.variant.LibraryAndroidComponentsExtension> {
            beforeVariants(selector().withBuildType("release")) { variant ->
                variant.hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.enable = true
            }
        }
    }
    plugins.withId("com.android.application") {
        extensions.configure<com.android.build.api.variant.ApplicationAndroidComponentsExtension> {
            beforeVariants(selector().withBuildType("release")) { variant ->
                variant.hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.enable = true
            }
        }
    }
    // Patch vulnerable transitive dependencies in internal build/lint tooling classpaths.
    configurations.matching {
        it.name in setOf("androidLintTool", "kotlinBouncyCastleConfiguration")
    }.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.bouncycastle" &&
                requested.name in setOf("bcprov-jdk18on", "bcpkix-jdk18on", "bcutil-jdk18on", "bcpg-jdk18on")
            ) {
                useVersion("1.87")
                because("Patch transitive BouncyCastle vulnerabilities in AGP/Kotlin build tooling (SDK-7136)")
            }
            if (requested.group == "org.apache.commons" && requested.name == "commons-lang3") {
                useVersion("3.18.0")
                because("Patch GHSA-j288-q9x7-2f5v in transitive commons-lang3 pulled by AGP lint tooling")
            }
            if (requested.group == "org.apache.httpcomponents" && requested.name == "httpclient") {
                useVersion("4.5.14")
                because("Patch GHSA-7r82-7xv7-xcpj and align lint httpclient with buildscript version")
            }
            if (requested.group == "com.google.guava" && requested.name == "guava") {
                useVersion("33.7.2-jre")
                because("Patch GHSA-xxph-c9ww-hj94 in transitive Guava pulled by AGP lint tooling")
            }
        }
    }
}

// Compile with Kotlin 2.x but publish artifacts consumable by Kotlin 1.9 projects.
subprojects {
    plugins.withId("maven-publish") {
        tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask<*>>().configureEach {
            compilerOptions {
                languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_1_9)
                apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_1_9)
            }
        }
        extensions.findByType<org.jetbrains.kotlin.gradle.dsl.KotlinProjectExtension>()?.coreLibrariesVersion = "1.9.0"
    }
    // Kotlin 2.2 changed how interface default methods compile. Keep the old bytecode for binary compatibility.
    tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile>().configureEach {
        compilerOptions.jvmDefault.set(org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode.DISABLE)
    }
}

// Test coverage for the publishable SDK modules: JVM tests of :core and release unit tests of the
// Android modules. Run the tests first, then `./gradlew :koverXmlReportSdk :koverLogSdk`.
val coveredModules = setOf(":core", ":android") + project(":integrations").subprojects.map { it.path }
kover {
    merge {
        subprojects { it.path in coveredModules }
        createVariant("sdk") {
            add("jvm", optional = true)
            add("release", optional = true)
        }
    }
    reports {
        variant("sdk") {
            verify {
                rule("Minimum SDK line coverage") {
                    minBound(90)
                }
            }
        }
    }
}

tasks.register("listModules") {
    description = "Lists publishable modules categorised by type (android/jvm)"
    group = "help"
    doLast {
        val androidModules = mutableListOf<String>()
        val jvmModules = mutableListOf<String>()
        subprojects.forEach { sub ->
            if (sub.plugins.hasPlugin("maven-publish")) {
                if (sub.plugins.hasPlugin("com.android.library")) {
                    androidModules.add(sub.path)
                } else {
                    jvmModules.add(sub.path)
                }
            }
        }
        println("ANDROID_MODULES=${androidModules.joinToString(",")}")
        println("JVM_MODULES=${jvmModules.joinToString(",")}")
    }
}

tasks.register("printDependencyChain") {
    description = "Prints the dependency chain of all publishable modules"
    group = "help"
    doLast {
        println("name|groupId|artifactId|version|packaging|deps")
        subprojects.forEach { sub ->
            if (!sub.plugins.hasPlugin("maven-publish")) return@forEach

            val pub = sub.extensions.getByType<PublishingExtension>()
                .publications.findByName("release") as? MavenPublication
                ?: return@forEach

            val packaging = if (sub.plugins.hasPlugin("com.android.library")) "aar" else "jar"

            val deps = mutableListOf<String>()
            sub.configurations.findByName("api")?.dependencies?.forEach { dep ->
                if (dep is ProjectDependency) deps.add("${dep.path.substringAfterLast(':')}:api")
            }
            sub.configurations.findByName("implementation")?.dependencies?.forEach { dep ->
                if (dep is ProjectDependency) deps.add("${dep.path.substringAfterLast(':')}:implementation")
            }

            println("${sub.name}|${pub.groupId}|${pub.artifactId}|${pub.version}|${packaging}|${deps.joinToString(",")}")
        }
    }
}

nexusPublishing {
    packageGroup.set("com.rudderstack")
    repositories {
        sonatype {
            username = System.getenv("NEXUS_USERNAME")
            password = System.getenv("NEXUS_PASSWORD")

            nexusUrl.set(uri("https://ossrh-staging-api.central.sonatype.com/service/local/"))
            snapshotRepositoryUrl.set(uri("https://central.sonatype.com/repository/maven-snapshots/"))
        }
    }
    useStaging.set(hasProperty("release"))
}

true // Needed to make the Suppress annotation work for the plugins block