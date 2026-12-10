import io.gitlab.arturbosch.detekt.Detekt

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.detekt)
    alias(libs.plugins.kotlin.serialization)
}

detekt {
    config.setFrom("$rootDir/config/detekt/detekt.yml")
    buildUponDefaultConfig = true
    autoCorrect = true
    parallel = true
}

tasks.withType<Detekt>().configureEach {
    reports {
        html.required.set(true) // observe findings in your browser with structure and code snippets
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
    testLogging {
        events("failed")
    }
    dependsOn("generatePomFileForReleasePublication")
    val pomFile = layout.buildDirectory.file("publications/release/pom-default.xml")
    inputs.file(pomFile)
    systemProperty("brazePomFile", pomFile.get().asFile.absolutePath)
}

android {
    namespace = RudderStackBuildConfig.Integrations.Braze.namespace
    compileSdk = RudderStackBuildConfig.AndroidBuild.COMPILE_SDK

    buildFeatures {
        buildFeatures {
            buildConfig = true
        }
    }

    defaultConfig {
        minSdk = RudderStackBuildConfig.AndroidBuild.MIN_SDK

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = RudderStackBuildConfig.Build.JAVA_VERSION
        targetCompatibility = RudderStackBuildConfig.Build.JAVA_VERSION
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.fromTarget(RudderStackBuildConfig.Build.JVM_TARGET))
    }
    jvmToolchain(RudderStackBuildConfig.Build.JVM_TOOLCHAIN)
}

// For generating SourcesJar and JavadocJar
tasks {
    val sourceFiles = files("src/main/java", "src/main/kotlin")

    val withJavadoc = register<Javadoc>("withJavadoc") {
        isFailOnError = false

        setSource(sourceFiles)

        // add Android runtime classpath
        classpath += files(androidComponents.sdkComponents.bootClasspath)
    }

    androidComponents.onVariants(androidComponents.selector().withBuildType("release")) { variant ->
        withJavadoc.configure {
            classpath += variant.compileClasspath
        }
    }

    register<Jar>("javadocJar") {
        archiveClassifier.set("javadoc")
        dependsOn(withJavadoc)
        from(withJavadoc.map { it.destinationDir })
    }

    register<Jar>("sourcesJar") {
        archiveClassifier.set("sources")
        from(sourceFiles)
    }
}

dependencies {
    // RudderStack SDK
    implementation(project(":android"))

    // detekt plugins
    detektPlugins(libs.detekt.formatting)

    // implementation
    implementation(libs.android.core.ktx)
    // Braze SDK
    implementation(libs.android.sdk.ui)

    // testImplementation
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.mockk)
    testImplementation(libs.mockk.agent)
    testImplementation(libs.json.assert)
    testImplementation(libs.navigation.runtime) // MockK needs it to mock AndroidAnalytics
}

apply(from = rootProject.file("gradle/publishing/publishing.gradle.kts"))
