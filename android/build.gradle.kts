import io.gitlab.arturbosch.detekt.Detekt
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

@Suppress("DSL_SCOPE_VIOLATION") // TODO: Remove once KTIJ-19369 is fixed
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

tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions.freeCompilerArgs.add("-opt-in=com.rudderstack.sdk.kotlin.core.internals.utils.InternalRudderApi")
}

tasks.withType<Test> {
    useJUnitPlatform()
    testLogging {
        events("failed")
    }
    dependsOn("generatePomFileForReleasePublication")
    val pomFile = layout.buildDirectory.file("publications/release/pom-default.xml")
    inputs.file(pomFile)
    systemProperty("androidPomFile", pomFile.get().asFile.absolutePath)
}

android {
    namespace = RudderStackBuildConfig.SDK.PACKAGE_NAME
    compileSdk = RudderStackBuildConfig.AndroidBuild.COMPILE_SDK

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        minSdk = RudderStackBuildConfig.AndroidBuild.MIN_SDK

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "VERSION_NAME", "\"${RudderStackBuildConfig.SDK.Android.VERSION_NAME}\"")
        buildConfigField("int", "VERSION_CODE", RudderStackBuildConfig.SDK.Android.VERSION_CODE)
        buildConfigField("String", "LIBRARY_NAME", "\"${RudderStackBuildConfig.SDK.Android.LibraryInfo.name}\"")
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
    //api
    api(project(":core"))

    // detekt plugins
    detektPlugins(libs.detekt.formatting)

    // compile only
    compileOnly(libs.navigation.runtime)

    //implementation
    implementation(libs.android.core.ktx)
    implementation(libs.lifecycle.process)

    //testImplementation
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.mockk)
    testImplementation(libs.mockk.agent)
    testImplementation(libs.json.assert)
    testImplementation(libs.navigation.runtime)

    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
}

apply(from = rootProject.file("gradle/publishing/publishing.gradle.kts"))
