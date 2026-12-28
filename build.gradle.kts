import org.jetbrains.changelog.Changelog
import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.intellij.platform.gradle.tasks.VerifyPluginTask.FailureLevel
import org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.intellij.platform")
    id("org.jetbrains.changelog")
}

// Optional: verify against a PhpStorm that is already installed instead of downloading the newer one.
val localVerifyIde = providers.gradleProperty("verifyIdePath")
    .orElse(providers.environmentVariable("LAYERFENCE_VERIFY_IDE_PATH"))

// Optional, for the weekly check: verify against whatever PhpStorm is the newest today.
val verifyLatest = providers.gradleProperty("verifyLatest")

dependencies {
    testImplementation("junit:junit:4.13.2")

    intellijPlatform {
        phpstorm("2026.1")
        bundledPlugin("com.jetbrains.php")
        testFramework(TestFrameworkType.Platform)
    }
}

// PhpStorm 2026.1 runs on Java 21. Any JDK 21 or newer can build the plugin: the JDK that runs Gradle
// compiles for Java 21, so no second JDK has to be installed.
java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(JavaVersion.current().majorVersion)
    }
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_21
        // The oldest supported IDE (2026.1) bundles Kotlin 2.3: do not use newer standard library API.
        apiVersion = KotlinVersion.KOTLIN_2_3
        // No bridges to interface defaults: they would override deprecated and experimental methods for us.
        jvmDefault = JvmDefaultMode.NO_COMPATIBILITY
        freeCompilerArgs.add("-Xjdk-release=21")
    }
}

changelog {
    groups.empty()
}

intellijPlatform {
    pluginConfiguration {
        version = providers.gradleProperty("version")

        ideaVersion {
            sinceBuild = "261"
            untilBuild = provider { null }
        }

        val changelog = project.changelog // local variable for configuration cache compatibility
        changeNotes = providers.gradleProperty("version").map { version ->
            with(changelog) {
                renderItem(
                    (getOrNull(version) ?: getUnreleased()).withHeader(false).withEmptySections(false),
                    Changelog.OutputType.HTML,
                )
            }
        }
    }

    pluginVerification {
        failureLevel = listOf(
            FailureLevel.COMPATIBILITY_PROBLEMS,
            FailureLevel.INTERNAL_API_USAGES,
            FailureLevel.OVERRIDE_ONLY_API_USAGES,
            FailureLevel.NON_EXTENDABLE_API_USAGES,
            FailureLevel.INVALID_PLUGIN,
        )

        ides {
            if (verifyLatest.isPresent) {
                // The newest build of every line since 2026.1, early access included.
                recommended()
            } else {
                create(IntelliJPlatformType.PhpStorm, "2026.1")

                if (localVerifyIde.isPresent) {
                    local(file(localVerifyIde.get()))
                } else {
                    create(IntelliJPlatformType.PhpStorm, "2026.3.2")
                }
            }
        }
    }
}
