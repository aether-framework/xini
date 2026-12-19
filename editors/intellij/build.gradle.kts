import org.jetbrains.intellij.platform.gradle.tasks.PrepareSandboxTask

plugins {
    java
    id("org.jetbrains.intellij.platform") version "2.19.0"
}

group = "de.splatgames.aether.xini"
version = "0.1.0"

repositories {
    mavenCentral()
    intellijPlatform {
        // The build needs only the IDE installer and locally described installer artifacts. Add
        // defaultRepositories() only for tasks that need a separate runtime, verifier, or platform test framework.
        jetbrainsIdeInstallers()
        localPlatformArtifacts()
    }
}

dependencies {
    intellijPlatform {
        intellijIdea("2026.2")
    }
    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 25
    options.encoding = "UTF-8"
}

intellijPlatform {
    // The template has no forms to instrument and no searchable options, so neither build-time transformation runs.
    instrumentCode = false
    buildSearchableOptions = false
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "262"
            untilBuild = provider { null }
        }
    }
}

// Every packaging and runIde sandbox receives the separate server process below server/.
// The server is never a library on the plugin class path.
// The default path in gradle.properties is relative to this directory and names the shaded jar of xini-lsp.
// Pass -PserverJar=<path> to package a different jar. The copy is renamed so the bundled name carries no version.
val serverJar = providers.gradleProperty("serverJar")
    .map { layout.projectDirectory.file(it) }

tasks.withType<PrepareSandboxTask>().configureEach {
    if (name == "prepareSandbox" || name.startsWith("prepareSandbox_runIde")) {
        inputs.property("serverJarPath", serverJar.map { it.asFile.path })
        doFirst {
            val jar = serverJar.get().asFile
            if (!jar.isFile) {
                throw GradleException(
                    "The language server jar ${jar.path} does not exist. " +
                        "Build it with \"mvn -B -pl xini-lsp -am package -DskipTests\" " +
                        "in the project root, or pass -PserverJar=<path>.",
                )
            }
        }
        from(serverJar) {
            into(pluginName.map { "$it/server" })
            rename { "xini-lsp-all.jar" }
        }
    }
}

// The texts the XINI library is declared in. The server names them by addresses such as xini:clock and
// xini:prelude/collections/list; the plugin opens them from its own class path.
tasks.processResources {
    from("../../xini-model/src/main/stdlib") {
        into("xini-library")
        exclude("**/.xini-library")
        eachFile { path = path.replaceFirst("xini-library/capability/", "xini-library/") }
        includeEmptyDirs = false
    }
}

tasks.test {
    useJUnitPlatform()
}
