import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnPlugin
import org.jetbrains.kotlin.gradle.targets.js.yarn.YarnRootExtension
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask
import org.spotube.PluginAbility
import org.spotube.PluginCapability

abstract class GenerateListenbrainzLoginPage : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val htmlFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val cssFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val javascriptFile: RegularFileProperty

    @get:Input
    abstract val pluginVersion: Property<String>

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun generate() {
        val page = htmlFile.get().asFile.readText()
            .replace("<!-- LISTENBRAINZ_CSS -->", "<style>\n${cssFile.get().asFile.readText()}\n</style>")
            .replace("<!-- LISTENBRAINZ_JS -->", "<script>\n${javascriptFile.get().asFile.readText()}\n</script>")
        val escapedPage = buildString {
            page.forEach { character ->
                when (character) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '$' -> append("\\$")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(character)
                }
            }
        }
        val escapedVersion = pluginVersion.get().replace("\\", "\\\\").replace("\"", "\\\"")
        outputFile.get().asFile.apply {
            parentFile.mkdirs()
            writeText(
                """package org.spotube.listenbrainz.spotube_plugin_listenbrainz.core

internal const val LISTENBRAINZ_LOGIN_PAGE = "$escapedPage"
internal const val LISTENBRAINZ_PLUGIN_VERSION = "$escapedVersion"
""",
            )
        }
    }
}

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.maven.publish)
    alias(libs.plugins.kotlinx.serialization)
    alias(libs.plugins.zipline.gradle.plugin)
    alias(libs.plugins.spotubeGradle)
}

val pluginVersionValue = "0.1.0"

val listenbrainzLoginPageOutput = layout.buildDirectory.file("generated/listenbrainz-login/ListenbrainzLoginPage.kt")
val generateListenbrainzLoginPage = tasks.register<GenerateListenbrainzLoginPage>("generateListenbrainzLoginPage") {
    htmlFile.set(layout.projectDirectory.file("src/commonMain/resources/listenbrainz-login.html"))
    cssFile.set(layout.projectDirectory.file("src/commonMain/resources/listenbrainz-login.css"))
    javascriptFile.set(layout.projectDirectory.file("src/commonMain/resources/listenbrainz-login.js"))
    pluginVersion.set(pluginVersionValue)
    outputFile.set(listenbrainzLoginPageOutput)
}

spotubePlugin {
    name = "ListenBrainz"
    version = pluginVersionValue
    apiVersion = "0.2.0"
    description = "ListenBrainz scrobbling for Spotube"
    author = "Spotube Team"
    contact = "team.spotube@proton.me"
    repository = "https://github.com/team-spotube/spotube-plugin-listenbrainz"
    bugs = "https://github.com/team-spotube/spotube-plugin-listenbrainz/issues"
    capabilities = listOf(
        PluginCapability.NETWORK_REQUESTS,
        PluginCapability.PERSISTENT_STORAGE,
        PluginCapability.WEBVIEW,
    )
    abilities = listOf(
        PluginAbility.SCROBBLE,
    )
    // The WebView only shows the plugin's own login page (navigateToHTML), where scripts are
    // always allowed, and never reads cookies, so no site's cookies or pages need access.
    cookieDomains = emptyList()
    license = "AGPL-3.0-or-later"
}

kotlin {
    applyDefaultHierarchyTemplate()

    js {
        browser {
            testTask {
                useKarma {
                    useChromeHeadless()
                }
            }
        }
        binaries.executable()
    }

    jvm()

    sourceSets {
        commonMain {
            kotlin.srcDir(listenbrainzLoginPageOutput.map { it.asFile.parentFile })
        }

        commonMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            api(libs.zipline.core)
            implementation(libs.spotube.plugin.interfaces)
            implementation(libs.semver)
        }

        jsMain.dependencies {
        }

        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.okhttp)
            implementation(libs.ktor.serialization.kotlinx.json)
            implementation(libs.cryptography.core)
            implementation(libs.cryptography.provider.optimal)
        }

        jvmMain.dependencies {
            implementation(libs.kotlinx.coroutines.swing)
        }
    }
}

tasks.withType<KotlinCompilationTask<*>>().configureEach {
    dependsOn(generateListenbrainzLoginPage)
}

zipline {
    mainFunction.set("org.spotube.listenbrainz.spotube_plugin_listenbrainz.main")
}

plugins.withType<YarnPlugin> {
    the<YarnRootExtension>().yarnLockAutoReplace = true
}
