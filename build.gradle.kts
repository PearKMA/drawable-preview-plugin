import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "2.4.21"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = providers.gradleProperty("pluginGroup").get()
version = providers.gradleProperty("pluginVersion").get()

val androidStudioPath = providers.gradleProperty("androidStudioPath").get()

// Plain String; copied into a local before use in configuration-cached lambdas.
val currentVersion: String = providers.gradleProperty("pluginVersion").get()

/** Signing files: environment variable first, then the default location from gradle.properties. */
val signingDir = providers.gradleProperty("signingDir").get().replaceFirst("~", System.getProperty("user.home"))
fun signingFile(envVar: String, defaultName: String) =
    layout.file(providers.environmentVariable(envVar).orElse("$signingDir/$defaultName").map { File(it) })

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

kotlin {
    // Platform 262 is compiled to Java 25 bytecode (class major 69) and runs on JBR 25.
    jvmToolchain(25)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_25)
        // Match the Kotlin stdlib bundled with the IDE (2.4.0).
        apiVersion.set(KotlinVersion.KOTLIN_2_4)
        languageVersion.set(KotlinVersion.KOTLIN_2_4)
    }
}

dependencies {
    intellijPlatform {
        local(androidStudioPath)
        bundledPlugins(
            "org.jetbrains.android",
            "org.jetbrains.kotlin",
            "com.intellij.java",
            "intellij.webp",
        )
        testFramework(TestFrameworkType.Platform)
    }
    testImplementation("junit:junit:4.13.2")
    // Required by the IntelliJ test framework when running JUnit4 tests on JUnit5 runtime-less setups.
    testImplementation("org.opentest4j:opentest4j:1.3.0")
}

intellijPlatform {
    pluginConfiguration {
        val notesVersion = currentVersion // local copy: the lambda must not capture the script object
        changeNotes = providers.fileContents(layout.projectDirectory.file("CHANGELOG.md")).asText.map { markdown ->
            // Use the section of the current version as HTML change notes.
            val section = markdown.substringAfter("## $notesVersion", "").substringBefore("\n## ").trim()
            section.lines().filter { it.startsWith("- ") }
                .joinToString("", "<ul>", "</ul>") { "<li>" + it.removePrefix("- ").replace("&", "&amp;").replace("<", "&lt;") + "</li>" }
        }
        ideaVersion {
            sinceBuild = "262"
            untilBuild = provider { null }
        }
    }
    signing {
        certificateChainFile = signingFile("CERTIFICATE_CHAIN_FILE", "chain.crt")
        privateKeyFile = signingFile("PRIVATE_KEY_FILE", "private.pem")
        password = providers.environmentVariable("PRIVATE_KEY_PASSWORD")
            .orElse(signingFile("PRIVATE_KEY_PASSWORD_FILE", "password.txt").map { it.asFile.readText().trim() })
    }
    publishing {
        // Personal access token from plugins.jetbrains.com (My Tokens). Never commit it.
        token = providers.environmentVariable("PUBLISH_TOKEN")
    }
    pluginVerification {
        ides {
            local(file(androidStudioPath))
        }
    }
    // Searchable options would need to start the full IDE headless; not needed for this plugin.
    buildSearchableOptions = false
}

tasks {
    verifyPluginSignature {
        // The IntelliJ Platform Gradle Plugin does not wire this dependency itself.
        dependsOn(signPlugin)
    }
    runIde {
        // Skip Android Studio's first-run setup wizard in the sandbox.
        jvmArgs("-Ddisable.android.first.run=true")
    }
    test {
        // Run tests with the IDE's own JBR so native/AWT behaviour matches the product.
        systemProperty("java.awt.headless", "true")
    }
}
