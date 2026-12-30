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

// The IDE the plugin is compiled against, tested with and checked in. The released archive is built with the default;
// CI also passes -PideVersion for a newer IDE.
val ideVersion = providers.gradleProperty("ideVersion").getOrElse("2026.2")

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
        intellijIdea(ideVersion)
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
    // One line for each class that is done, so that a run that stands still can be told from one that works.
    addTestListener(object : TestListener {
        override fun beforeSuite(suite: TestDescriptor) = Unit

        override fun beforeTest(test: TestDescriptor) = Unit

        override fun afterTest(test: TestDescriptor, result: TestResult) = Unit

        override fun afterSuite(suite: TestDescriptor, result: TestResult) {
            if (suite.className != null && suite.parent?.className == null) {
                logger.lifecycle(
                    "${suite.className}: ${result.testCount} tests, ${result.failedTestCount} failed, " +
                        "${result.endTime - result.startTime} ms",
                )
            }
        }
    })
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

// -PpluginZip=<path> lets ideCheck look at an archive that was built before, with another IDE, instead of at the plugin
// of this build: it is the archive as a user of that IDE installs it.
val pluginZip = providers.gradleProperty("pluginZip").map { layout.projectDirectory.file(it) }

val prepareIdeCheck = tasks.register<Sync>("prepareIdeCheck") {
    if (pluginZip.isPresent) {
        val archive = pluginZip.get().asFile
        // The archive holds the folder xini-intellij. A missing file would leave the IDE without the plugin.
        doFirst {
            if (!archive.isFile) {
                throw GradleException("The plugin archive ${archive.path} does not exist.")
            }
        }
        from(zipTree(archive))
    } else {
        from(tasks.prepareSandbox.flatMap { it.pluginDirectory }) { into("xini-intellij") }
    }
    from(ideCheckJar) { into("xini-ide-check/lib") }
    into(ideCheckPlugins)
}

// Each part starts an IDE of its own in a folder of its own, so that each stays within the time limit and several can
// run at the same time. The parts that take longest come first.
val ideCheckParts = mapOf(
    "completion" to "Completes names and values",
    "navigation" to "Goes to declarations and uses and applies the quick fixes",
    "view" to "Looks at the structure, the colours and the icons of a file",
    "library" to "Looks at the library, its comments and what the editor does without the server",
    "editing" to "Renames names and looks at the hints in a line and the parameters of a call",
)

// An IDE needs up to 2 GB for its heap. -PidesAtOnce=1 runs one after the other.
val idesAtOnce = providers.gradleProperty("idesAtOnce").getOrElse("2").let { text ->
    text.toIntOrNull()?.takeIf { it in 1..5 }
        ?: throw GradleException("The property idesAtOnce must be a whole number from 1 to 5, not \"$text\".")
}

class IdeRun(val part: String, val process: Process, val output: File) {
    val start: Long = System.nanoTime()

    fun seconds(): Long = Duration.ofNanos(System.nanoTime() - start).toSeconds()

    // The language server is a process below the IDE.
    fun stop() {
        process.descendants().forEach { it.destroyForcibly() }
        process.destroyForcibly()
    }
}

fun startIdeCheck(part: String): IdeRun {
    val home = intellijPlatform.platformPath.toFile()
    val work = layout.buildDirectory.dir("ide-check/run-$part").get().asFile
    delete(work)
    work.resolve("config").mkdirs()
    // Without a licence the IDE would ask for one; the check needs no part of the paid plugins.
    work.resolve("config/disabled_plugins.txt").writeText("com.intellij.modules.ultimate\n")
    val info = groovy.json.JsonSlurper().parse(home.resolve("product-info.json")) as Map<*, *>
    val launch = (info["launch"] as List<*>).first() as Map<*, *>
    val jars = (launch["bootClassPathJarNames"] as List<*>).map { home.resolve("lib/$it").path }
    val output = work.resolve("output.txt")
    val builder = ProcessBuilder(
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
    builder.directory(projectDir).redirectErrorStream(true).redirectOutput(output)
    builder.environment()["LC_ALL"] = "C.UTF-8"
    builder.environment().remove("XINI_JAVA_HOME")
    builder.environment().remove("XINI_SERVER_JAR")
    logger.lifecycle("The IDE for \"$part\" writes to $output")
    return IdeRun(part, builder.start(), output)
}

// The check names what it waits for and ends by itself before this limit, unless the IDE does not even start it.
fun runIdeChecks(parts: Collection<String>) {
    val limit = 180 * patience
    val waiting = ArrayDeque(parts)
    val running = mutableListOf<IdeRun>()
    val failed = mutableListOf<String>()
    try {
        while (waiting.isNotEmpty() || running.isNotEmpty()) {
            while (waiting.isNotEmpty() && running.size < idesAtOnce) {
                running += startIdeCheck(waiting.removeFirst())
            }
            Thread.sleep(200)
            running.filter { !it.process.isAlive || it.seconds() >= limit }.forEach { run ->
                val stopped = run.process.isAlive
                run.stop()
                running -= run
                val lines = run.output.readLines().filter { it.startsWith("IDE-CHECK ") }
                lines.forEach { logger.lifecycle("${run.part}: ${it.removePrefix("IDE-CHECK ")}") }
                logger.lifecycle("${run.part}: took ${run.seconds()} s")
                if (stopped) {
                    logger.lifecycle("${run.part}: FAILED the IDE was stopped after $limit s")
                }
                if (stopped || lines.lastOrNull() != "IDE-CHECK passed") {
                    failed += "${run.part}, see ${run.output}"
                }
            }
        }
    } finally {
        running.forEach { it.stop() }
    }
    if (failed.isNotEmpty()) {
        throw GradleException("The check in the IDE failed:\n" + failed.joinToString("\n"))
    }
}

ideCheckParts.forEach { (part, about) ->
    tasks.register("ideCheck" + part.replaceFirstChar { it.uppercase() }) {
        group = "verification"
        description = "$about, in an IDE without a window."
        dependsOn(prepareIdeCheck)
        doLast { runIdeChecks(listOf(part)) }
    }
}

tasks.register("ideCheck") {
    group = "verification"
    description = "Looks at all that the plugin does in IDEs without a window, $idesAtOnce at the same time."
    dependsOn(prepareIdeCheck)
    doLast { runIdeChecks(ideCheckParts.keys) }
}
