import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.intellij.platform.gradle.tasks.PrepareSandboxTask
import java.time.Duration
import java.util.zip.ZipFile

plugins {
    java
    id("org.jetbrains.intellij.platform") version "2.19.0"
}

group = "de.splatgames.aether.xini"
version = "0.2.0"

// Multiplies the time limits of this build and of ideCheck. They fit the machine of a developer; a slow or shared
// machine passes -Ppatience=5.
val patience = providers.gradleProperty("patience").getOrElse("1").let { text ->
    text.toLongOrNull()?.takeIf { it in 1..20 }
        ?: throw GradleException("The property patience must be a whole number from 1 to 20, not \"$text\".")
}

repositories {
    mavenCentral()
    intellijPlatform {
        // The IDE comes from its installer, and only the test framework from the repositories of JetBrains. Add
        // defaultRepositories() only for tasks that need a separate runtime or verifier.
        jetbrainsIdeInstallers()
        localPlatformArtifacts()
        releases()
        intellijDependencies()
    }
}

dependencies {
    intellijPlatform {
        intellijIdea("2026.2")
        // Tests press keys in an editor with it. Without a version it takes the build number of the IDE above.
        testFramework(TestFrameworkType.Platform)
    }
    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    // The classes of the test framework extend those of JUnit 4. No test is written with it, so its engine is not here.
    testRuntimeOnly("junit:junit:4.13.2")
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
// The server runs only there. The plugin's class path has nothing of it but the parser, see xiniParserJar.
// The default path in gradle.properties is relative to this directory and names the shaded jar of xini-lsp.
// Pass -PserverJar=<path> to package a different jar. The copy is renamed so the bundled name carries no version.
val serverJar = providers.gradleProperty("serverJar")
    .map { layout.projectDirectory.file(it) }

// Fails with the command that builds the jar, instead of a message about a missing input file.
fun requireServerJar() {
    val jar = serverJar.get().asFile
    if (!jar.isFile) {
        throw GradleException(
            "The language server jar ${jar.path} does not exist. " +
                "Build it with \"mvn -B -pl xini-lsp -am package -DskipTests\" " +
                "in the project root, or pass -PserverJar=<path>.",
        )
    }
}

tasks.withType<PrepareSandboxTask>().configureEach {
    if (name == "prepareSandbox" || name.startsWith("prepareSandbox_runIde")) {
        inputs.property("serverJarPath", serverJar.map { it.asFile.path })
        doFirst { requireServerJar() }
        from(serverJar) {
            into(pluginName.map { "$it/server" })
            rename { "xini-lsp-all.jar" }
        }
    }
}

// XINI's own parser, cut out of the server jar: plugin and server come from the same commit and read a file the same way.
val xiniParserJar = tasks.register<Jar>("xiniParserJar") {
    description = "Packs the parser of the bundled language server as a library of the plugin."
    inputs.property("serverJarPath", serverJar.map { it.asFile.path })
    archiveBaseName = "xini-parser"
    destinationDirectory = layout.buildDirectory.dir("xini-parser")
    includeEmptyDirs = false
    from(serverJar.map { zipTree(it) }) {
        include("de/splatgames/aether/xini/syntax/**", "de/splatgames/aether/nodes/*.class")
        listOf("control", "diagnostic", "kind", "lex", "parse", "pipeline", "source", "syntax", "tree").forEach {
            include("de/splatgames/aether/nodes/$it/**")
        }
        include("META-INF/LICENSE", "META-INF/NOTICE")
    }
    val packed = archiveFile
    doFirst { requireServerJar() }
    // A renamed package would leave the jar without its classes, and the first to notice would be a user.
    doLast {
        ZipFile(packed.get().asFile).use { jar ->
            listOf(
                "de/splatgames/aether/xini/syntax/XiniLanguage.class",
                "de/splatgames/aether/nodes/Language.class",
            ).forEach {
                if (jar.getEntry(it) == null) {
                    throw GradleException("The parser jar has no $it. Correct the packages xiniParserJar selects.")
                }
            }
        }
    }
}

dependencies {
    implementation(files(xiniParserJar))
}

// The texts the XINI library is declared in, and what the server knows about them. The bundled server writes both, so
// the plugin shows exactly the library the server answers from.
val exportLibrary = tasks.register<JavaExec>("exportLibrary") {
    description = "Writes the library texts and their index with the bundled language server."
    val target = layout.buildDirectory.dir("xini-library")
    inputs.property("serverJarPath", serverJar.map { it.asFile.path })
    outputs.dir(target)
    classpath(serverJar)
    mainClass = "de.splatgames.aether.xini.lsp.LibraryExport"
    args(target.get().asFile.path)
    timeout = Duration.ofMinutes(2 * patience)
    doFirst {
        requireServerJar()
        delete(target)
    }
}

tasks.processResources {
    from(exportLibrary)
}

// Some tests start a small part of the platform and some the whole IDE. Both run in one process, and the IDE stays until
// its end. By their names the packages with the small part come first.
tasks.test {
    useJUnitPlatform()
    systemProperty("junit.jupiter.testclass.order.default", "org.junit.jupiter.api.ClassOrderer\$ClassName")
    // Tests compare the plugin with the bundled server, which is on no class path.
    inputs.files(serverJar).withPropertyName("serverJar").withPathSensitivity(PathSensitivity.NONE)
    systemProperty("xini.server.jar", serverJar.get().asFile.path)
}

// A check in a real IDE without a window. A second plugin starts with it, opens projects below the build directory and
// looks at what the XINI plugin shows there. It is not part of "test", because it starts the whole IDE.
val ideCheckSources: SourceSet = sourceSets.create("ideCheck") {
    compileClasspath += sourceSets.main.get().compileClasspath
}

val ideCheckJar = tasks.register<Jar>("ideCheckJar") {
    from(ideCheckSources.output.classesDirs)
    // Not a resource of the source set: the IntelliJ plugin would replace it by the descriptor of XINI.
    from("src/ideCheck/plugin.xml") { into("META-INF") }
    from("src/test/resources/de/splatgames/aether/xini/intellij/typing/rules.xini")
    archiveClassifier = "ide-check"
}

// The directory name has a space, an umlaut and a percent sign, as a user directory on Windows may have.
val ideCheckPlugins = layout.buildDirectory.dir("ide-check/plug ins \u00fc 20%25")

val prepareIdeCheck = tasks.register<Sync>("prepareIdeCheck") {
    from(tasks.prepareSandbox.flatMap { it.pluginDirectory }) { into("xini-intellij") }
    from(ideCheckJar) { into("xini-ide-check/lib") }
    into(ideCheckPlugins)
}

// Each part starts an IDE of its own, so that each stays within the time limit.
fun registerIdeCheck(name: String, part: String, folder: String, about: String) = tasks.register<Exec>(name) {
    group = "verification"
    description = about
    dependsOn(prepareIdeCheck)
    val home = intellijPlatform.platformPath.toFile()
    val work = layout.buildDirectory.dir("ide-check/$folder").get().asFile
    val log = work.resolve("output.txt")
    timeout = Duration.ofSeconds(180 * patience)
    isIgnoreExitValue = true
    environment("LC_ALL", "C.UTF-8")
    environment.remove("XINI_JAVA_HOME")
    environment.remove("XINI_SERVER_JAR")
    doFirst {
        delete(work)
        work.resolve("config").mkdirs()
        // Without a licence the IDE would ask for one; the check needs no part of the paid plugins.
        work.resolve("config/disabled_plugins.txt").writeText("com.intellij.modules.ultimate\n")
        val info = groovy.json.JsonSlurper().parse(home.resolve("product-info.json")) as Map<*, *>
        val launch = (info["launch"] as List<*>).first() as Map<*, *>
        val jars = (launch["bootClassPathJarNames"] as List<*>).map { home.resolve("lib/$it").path }
        commandLine(
            listOf(home.resolve(launch["javaExecutablePath"] as String).path) +
                (launch["additionalJvmArguments"] as List<*>).map { "$it".replace("\$IDE_HOME", home.path) } +
                listOf(
                    "-Xmx2g", "-Djava.awt.headless=true", "-Dsplash=false", "-Didea.home.path=$home",
                    "-Didea.config.path=$work/config", "-Didea.system.path=$work/system", "-Didea.log.path=$work/log",
                    "-Didea.plugins.path=${ideCheckPlugins.get().asFile}", "-Didea.trust.all.projects=true",
                    "-Didea.initially.ask.config=never", "-Dide.no.platform.update=true",
                    "-Didea.disable.third.party.plugin.check=true", "-Dxini.check.directory=$work/projects",
                    "-Dxini.check.patience=$patience",
                    "-Dxini.check.part=$part",
                    "-cp", jars.joinToString(File.pathSeparator), launch["mainClass"] as String, "xini-ide-check",
                ),
        )
        standardOutput = log.outputStream()
        errorOutput = standardOutput
        logger.lifecycle("The IDE writes to $log")
    }
    doLast {
        standardOutput.close()
        val lines = log.readLines().filter { it.startsWith("IDE-CHECK ") }
        lines.forEach { logger.lifecycle(it) }
        if (lines.lastOrNull() != "IDE-CHECK passed") {
            throw GradleException("The check in the IDE failed; see $log")
        }
    }
}

val ideCheckEditing = registerIdeCheck("ideCheckEditing", "editing", "run-editing",
    "Renames names and looks at the hints in a line in an IDE without a window.")

val ideCheck = registerIdeCheck("ideCheck", "main", "run",
    "Looks at everything else that the plugin shows in an IDE without a window, after ideCheckEditing.")

ideCheck {
    dependsOn(ideCheckEditing)
}
