/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.XiniDiagnostic.Severity;
import de.splatgames.aether.xini.audit.XiniAudit.IncludeEdge;
import de.splatgames.aether.xini.audit.XiniAudit.Outcome;
import de.splatgames.aether.xini.audit.XiniAudit.SymbolRead;
import de.splatgames.aether.xini.audit.XiniAudit.SymbolReference;
import de.splatgames.aether.xini.audit.XiniAudit;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests the audit of a configuration through the facade: its rows, its completeness and its diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniAuditTest {

    /**
     * Isolated directory for audits of files on disk.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("every include is a row whose code is that of its diagnostic; a refused request is a failed row")
    void classifiesIncludes() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of(
                "b.xini", "#xini 1\n#include 'root.xini'\n#include 'c.xini'\n",
                "c.xini", "#xini 1\nc = 1\n"));
        final XiniAudit audit = Xini.loader().files(files).audit(XiniSource.text("root.xini", """
                #xini 1
                #include? 'none.xini'
                #include 'none.xini'
                #include 'b.xini'
                #include 'c.xini'
                #include 'nul .txt'
                #include 'xini:std'
                """));
        final List<IncludeEdge> shared = audit.includes().stream()
                .filter(edge -> edge.written().equals("c.xini")).toList();
        final List<String> codes = audit.diagnostics().stream().map(XiniDiagnostic::code).toList();

        assertAll(
                () -> assertThat(audit.includes()).extracting(IncludeEdge::written, IncludeEdge::optional,
                                IncludeEdge::outcome, IncludeEdge::code)
                        .contains(tuple("none.xini", true, Outcome.MISSING_OPTIONAL, null),
                                tuple("none.xini", false, Outcome.MISSING, "XINI1403"),
                                tuple("b.xini", false, Outcome.ENTERED, null),
                                tuple("root.xini", false, Outcome.CYCLE, "XINI1406"),
                                tuple("nul .txt", false, Outcome.FAILED, "XINI1401"),
                                tuple("xini:std", false, Outcome.FAILED, "XINI1417"))
                        .hasSize(8),
                () -> assertThat(codes).contains("XINI1401", "XINI1417"),
                () -> assertThat(shared).extracting(IncludeEdge::outcome)
                        .containsExactlyInAnyOrder(Outcome.ENTERED, Outcome.SHARED),
                () -> assertThat(shared.get(0).target()).isNotNull().isEqualTo(shared.get(1).target()),
                () -> assertThat(shared.get(0).resolved()).endsWith("c.xini").isEqualTo(shared.get(1).resolved()),
                () -> assertThat(audit.includes()).filteredOn(edge -> edge.outcome() == Outcome.MISSING)
                        .extracting(IncludeEdge::target, IncludeEdge::resolved).containsExactly(tuple(null, null)),
                () -> assertThat(audit.includes()).extracting(IncludeEdge::code).filteredOn(code -> code != null)
                        .allSatisfy(code -> assertThat(codes).contains(code)),
                () -> assertThat(audit.isComplete()).isFalse());
    }

    @Test
    @DisplayName("a file literally named xini:x is never read by an include of xini:x, also optional")
    void reservedPrefixIsNotReadEvenWhenAFileHasThatName() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("xini:x", "#xini 1\nfound = 1\n"));
        final XiniAudit audit = Xini.loader().files(files).audit(XiniSource.text("root.xini", """
                #xini 1
                #include? 'xini:x'
                #include 'xini:x'
                """));

        assertAll(
                () -> assertThat(audit.includes()).extracting(IncludeEdge::written, IncludeEdge::optional,
                                IncludeEdge::outcome, IncludeEdge::code)
                        .containsExactly(tuple("xini:x", true, Outcome.FAILED, "XINI1417"),
                                tuple("xini:x", false, Outcome.FAILED, "XINI1417")),
                () -> assertThat(audit.includes()).extracting(IncludeEdge::target).containsOnlyNulls(),
                () -> assertThat(audit.diagnostics()).extracting(XiniDiagnostic::code)
                        .containsExactly("XINI1417", "XINI1417"));
    }

    @Test
    @DisplayName("a request with a backslash and an absolute request are shown as written")
    void showsRequestsAsWritten() {
        final XiniAudit audit = Xini.loader().files(XiniMemoryFiles.of(Map.of("abs.xini", "#xini 1\na = 1\n")))
                .audit(XiniSource.text("root.xini", "#xini 1\n#include 'sub\\b.xini'\n#include '/abs.xini'\n"));

        assertThat(audit.includes()).extracting(IncludeEdge::written)
                .containsExactlyInAnyOrder("sub\\b.xini", "/abs.xini");
    }

    @Test
    @DisplayName("an include outside the root directory is denied, one of a directory fails, each with its code")
    void deniesIncludeOutsideTheRoot() throws IOException {
        final Path jail = Files.createDirectory(this.tempDir.resolve("jail"));
        Files.createDirectory(jail.resolve("sub"));
        Files.writeString(this.tempDir.resolve("outside.xini"), "#xini 1\no = 1\n", StandardCharsets.UTF_8);
        final Path root = Files.writeString(jail.resolve("root.xini"),
                "#xini 1\n#include '../outside.xini'\n#include 'sub'\n",
                StandardCharsets.UTF_8);

        final XiniAudit audit = Xini.loader().root(jail).audit(root);

        assertAll(
                () -> assertThat(audit.includes()).extracting(IncludeEdge::outcome, IncludeEdge::code)
                        .containsExactlyInAnyOrder(tuple(Outcome.DENIED, "XINI1404"),
                                tuple(Outcome.FAILED, "XINI1405")),
                () -> assertThat(audit.diagnostics()).extracting(XiniDiagnostic::code)
                        .contains("XINI1404", "XINI1405"));
    }

    @Test
    @DisplayName("the files are the files of the load, with the script mode that the grants decide")
    void listsTheFilesOfTheLoad() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("b.xini", "#xini 1\n#scripts text\nb = 1\n",
                "c.xini", "#xini 1\n#scripts deny\nc = 1\n"));
        final XiniSource source = XiniSource.text("root.xini",
                "#xini 1\n#module app.main\n#scripts allow\n#include 'b.xini'\n#include 'c.xini'\n");
        final XiniLoader standard = Xini.loader().files(files).build();
        final XiniLoader granted = Xini.loader().files(files).scripts(ScriptMode.ALLOW).build();
        final XiniLoader module = Xini.loader().files(files).scripts(ScriptMode.ALLOW)
                .scriptsForModule("app.main", ScriptMode.TEXT).build();

        assertAll(
                () -> assertThat(standard.audit(source).files())
                        .containsExactlyInAnyOrderElementsOf(files(standard, source)).hasSize(3),
                () -> assertThat(granted.audit(source).files())
                        .containsExactlyInAnyOrderElementsOf(files(granted, source)),
                () -> assertThat(module.audit(source).files())
                        .containsExactlyInAnyOrderElementsOf(files(module, source)),
                () -> assertThat(standard.audit(source).files())
                        .extracting(XiniFile::name, XiniFile::requestedScriptMode, XiniFile::scriptMode)
                        .containsExactlyInAnyOrder(tuple("mem:/root.xini", ScriptMode.ALLOW, ScriptMode.DENY),
                                tuple("mem:/b.xini", ScriptMode.TEXT, ScriptMode.DENY),
                                tuple("mem:/c.xini", ScriptMode.DENY, ScriptMode.DENY)),
                () -> assertThat(granted.audit(source).files()).extracting(XiniFile::name, XiniFile::scriptMode)
                        .containsExactlyInAnyOrder(tuple("mem:/root.xini", ScriptMode.ALLOW),
                                tuple("mem:/b.xini", ScriptMode.TEXT), tuple("mem:/c.xini", ScriptMode.DENY)),
                () -> assertThat(module.audit(source).files().getLast().scriptMode()).isEqualTo(ScriptMode.TEXT),
                () -> assertThat(standard.audit(source).containsScripts()).isFalse());
    }

    @Test
    @DisplayName("an unreadable root gives an audit without rows and the one diagnostic of the load")
    void auditsAnUnreadableRoot() {
        final XiniLoader loader = Xini.loader().build();
        final List<XiniSource> sources = List.of(
                XiniSource.memory(XiniMemoryFiles.create(), "app.xini"),
                XiniSource.file(this.tempDir.resolve("absent.xini")),
                XiniSource.file(this.tempDir));

        assertAll(sources.stream().<Executable>map(source -> () -> {
            final XiniAudit audit = loader.audit(source);
            assertAll(
                    () -> assertThat(audit.files()).isEmpty(),
                    () -> assertThat(audit.includes()).isEmpty(),
                    () -> assertThat(audit.symbols()).isEmpty(),
                    () -> assertThat(audit.secrets()).isEmpty(),
                    () -> assertThat(audit.isComplete()).isFalse(),
                    () -> assertThat(audit.diagnostics()).extracting(XiniDiagnostic::code)
                            .containsExactly("XINI1405"),
                    () -> assertThat(audit.diagnostics()).isEqualTo(loader.tryLoad(source).diagnostics()));
        }));
    }

    @Test
    @DisplayName("a load that a limit cuts short is not complete")
    void limitMakesTheAuditIncomplete() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("b.xini", "#xini 1\nb = 1\n"));
        final XiniSource source = XiniSource.text("root.xini", "#xini 1\n#include 'b.xini'\n");

        assertAll(
                () -> assertThat(Xini.loader().files(files).audit(source).isComplete()).isTrue(),
                () -> assertThat(Xini.loader().files(files).limits(XiniLimits.defaults().withMaxFiles(1))
                        .audit(source).isComplete()).isFalse(),
                () -> assertThat(Xini.loader().files(files).limits(XiniLimits.defaults().withMaxFiles(1))
                        .audit(source).includes()).extracting(IncludeEdge::outcome, IncludeEdge::code)
                        .containsExactly(tuple(Outcome.FAILED, "XINI1408")));
    }

    @Test
    @DisplayName("host, file and built-in symbols are listed with origin and value, inactive ones as undefined")
    void listsSymbols() {
        final XiniSource source = XiniSource.text("root.xini", """
                #xini 1
                #define LEVEL 3
                #if PROFILE == "prod" && LEVEL > 2 && os.name != ""
                a = 1
                #endif
                #if false
                #if HIDDEN
                h = 1
                #endif
                #endif
                server.region = ${REGION}
                """);
        final XiniAudit audit = Xini.loader().define("PROFILE", "prod").define("REGION", "eu").audit(source);

        assertAll(
                () -> assertThat(audit.symbols()).filteredOn(read -> !read.name().equals("os.name"))
                        .extracting(SymbolRead::name, SymbolRead::origin, SymbolRead::defined, SymbolRead::value,
                                SymbolRead::masked, SymbolRead::condition, SymbolRead::reference)
                        .containsExactly(tuple("HIDDEN", null, false, null, false, true, false),
                                tuple("LEVEL", XiniSymbols.Origin.FILE, true, 3L, false, true, false),
                                tuple("PROFILE", XiniSymbols.Origin.HOST, true, "prod", false, true, false),
                                tuple("REGION", XiniSymbols.Origin.HOST, true, "eu", false, false, true)),
                () -> assertThat(audit.symbols()).filteredOn(read -> read.name().equals("os.name"))
                        .singleElement()
                        .satisfies(read -> assertThat(read.origin()).isEqualTo(XiniSymbols.Origin.BUILT_IN),
                                read -> assertThat(read.value()).isInstanceOf(String.class)),
                () -> assertThat(audit.symbols()).extracting(SymbolRead::file)
                        .containsOnly(audit.files().getFirst()));
    }

    @Test
    @DisplayName("a value that only names a symbol is a symbol reference and no script, whatever the grant")
    void symbolReferenceIsNoScript() {
        final XiniSource source = XiniSource.text("root.xini", "#xini 1\n#scripts allow\nserver.region = ${REGION}\n");

        assertAll(Stream.of(ScriptMode.DENY, ScriptMode.TEXT, ScriptMode.ALLOW).<Executable>map(mode -> () -> {
            final XiniAudit audit = Xini.loader().define("REGION", "eu").scripts(mode).audit(source);
            assertAll(
                    () -> assertThat(audit.symbolReferences())
                            .extracting(SymbolReference::path, SymbolReference::symbol, SymbolReference::line)
                            .containsExactly(tuple(XiniPath.parse("server.region"), "REGION", 3)),
                    () -> assertThat(audit.scripts()).isEmpty(),
                    () -> assertThat(audit.containsScripts()).isFalse());
        }));
    }

    @Test
    @DisplayName("a symbol that a secret key references is masked everywhere, while the typed getter returns it")
    void masksSymbolsOfSecretKeys() {
        final String marker = "QZJVWK-hunter";
        final XiniSource source = XiniSource.text("root.xini", "#xini 1\nsecret token = ${TOKEN}\nopen = 1\n");
        final XiniAudit audit = Xini.loader().define("TOKEN", marker).audit(source);

        assertAll(
                () -> assertThat(audit.symbols()).extracting(SymbolRead::name, SymbolRead::defined,
                                SymbolRead::value, SymbolRead::masked)
                        .containsExactly(tuple("TOKEN", true, null, true)),
                () -> assertThat(audit.secrets()).containsExactly(XiniPath.parse("token")),
                () -> assertThat(text(audit)).doesNotContain(marker),
                () -> assertThat(Xini.loader().define("TOKEN", marker).build().load(source).getString("token"))
                        .isEqualTo(marker));
    }

    @Test
    @DisplayName("a file with errors still gives an audit, with the errors among its diagnostics")
    void auditsAFileWithErrors() {
        final XiniSource source = XiniSource.text("bad.xini", "#xini 1\na = \"open\n");

        final XiniAudit audit = Xini.audit(source);

        assertAll(
                () -> assertThat(audit.files()).hasSize(1),
                () -> assertThat(audit.diagnostics()).extracting(XiniDiagnostic::severity).contains(Severity.ERROR),
                () -> assertThat(Xini.loader().build().tryLoad(source).hasErrors()).isTrue());
    }

    @Test
    @DisplayName("the schema adds nothing to the audit, while the load reports the missing key")
    void schemaAddsNothing() {
        final XiniSource source = XiniSource.text("app.xini", "#xini 1\n");
        final XiniSchema schema = XiniSchema.of(XiniKey.ofInt("required"));

        assertAll(
                () -> assertThat(Xini.loader().schema(schema).audit(source).diagnostics()).isEmpty(),
                () -> assertThat(Xini.loader().schema(schema).build().tryLoad(source).hasErrors()).isTrue());
    }

    @Test
    @DisplayName("lenient overrides lower the refused override to a warning, as in the load")
    void lenientOverridesLowerLikeTheLoad() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("base.xini", "#xini 1\nfinal port = 1\n"));
        final XiniSource source = XiniSource.text("root.xini", "#xini 1\n#include 'base.xini'\nport = 2\n");

        assertAll(
                () -> assertThat(Xini.loader().files(files).audit(source).diagnostics())
                        .extracting(XiniDiagnostic::code, XiniDiagnostic::severity)
                        .contains(tuple("XINI1600", Severity.ERROR)),
                () -> assertThat(Xini.loader().files(files).lenientOverrides(true).audit(source).diagnostics())
                        .extracting(XiniDiagnostic::code, XiniDiagnostic::severity)
                        .contains(tuple("XINI1600", Severity.WARNING))
                        .doesNotContain(tuple("XINI1600", Severity.ERROR)));
    }

    @Test
    @DisplayName("the error limit caps the diagnostics of the audit as it caps those of the load")
    void errorLimitCapsLikeTheLoad() {
        final XiniSource source = XiniSource.text("root.xini",
                "#xini 1\n#include 'x1.xini'\n#include 'x2.xini'\n#include 'x3.xini'\n");
        final XiniLimits limits = XiniLimits.defaults().withMaxErrors(2);

        assertAll(
                () -> assertThat(errors(Xini.audit(source).diagnostics())).isEqualTo(3L),
                () -> assertThat(errors(Xini.loader().limits(limits).audit(source).diagnostics())).isEqualTo(2L),
                () -> assertThat(errors(Xini.loader().limits(limits).build().tryLoad(source).diagnostics()))
                        .isEqualTo(2L));
    }

    @Test
    @DisplayName("two audits of the same input, by one loader or by two, are equal")
    void auditIsDeterministic() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("b.xini", "#xini 1\n#define B 1\nb = 1\n"));
        final XiniSource source = XiniSource.text("root.xini",
                "#xini 1\n#include 'b.xini'\n#include? 'none.xini'\n#if HOST == 1\nx = 1\n#endif\n");
        final XiniLoader loader = Xini.loader().files(files).define("HOST", 1L).build();
        final XiniAudit first = loader.audit(source);
        final XiniAudit second = loader.audit(source);
        final XiniAudit other = Xini.loader().files(files).define("HOST", 1L).build().audit(source);

        assertAll(Stream.of(second, other).<Executable>map(audit -> () -> assertAll(
                () -> assertThat(audit.files()).isEqualTo(first.files()),
                () -> assertThat(audit.includes()).isEqualTo(first.includes()),
                () -> assertThat(audit.symbols()).isEqualTo(first.symbols()),
                () -> assertThat(audit.diagnostics()).isEqualTo(first.diagnostics()),
                () -> assertThat(audit.toString()).isEqualTo(first.toString()))));
    }

    @Test
    @DisplayName("a file on disk is audited through the static entry point")
    void auditsAFileOnDisk() throws IOException {
        final Path file = Files.writeString(this.tempDir.resolve("app.xini"), "#xini 1\na = 1\n",
                StandardCharsets.UTF_8);

        final XiniAudit audit = Xini.audit(file);

        assertAll(
                () -> assertThat(audit.files()).extracting(XiniFile::path).containsExactly(file.toRealPath()),
                () -> assertThat(audit.isComplete()).isTrue(),
                () -> assertThat(audit.diagnostics()).isEmpty());
    }

    /**
     * Joins every text view of an audit that is not a typed value.
     *
     * @param audit the audit
     * @return the summary and text form of the audit, its rows and its rendered diagnostics
     */
    @NotNull
    private static String text(@NotNull final XiniAudit audit) {
        final StringBuilder text = new StringBuilder(audit.toString()).append('\n').append(audit.render());
        Stream.of(audit.files(), audit.includes(), audit.scripts(), audit.hostFunctions(), audit.symbols(),
                audit.symbolReferences(), audit.overrides(), audit.secrets())
                .forEach(rows -> text.append('\n').append(rows));
        audit.diagnostics().forEach(diagnostic -> text.append('\n').append(diagnostic.render()));
        return text.toString();
    }

    /**
     * Returns the files of a load.
     *
     * @param loader the loader
     * @param source the source to load
     * @return the files of the loaded snapshot
     */
    @NotNull
    private static List<XiniFile> files(@NotNull final XiniLoader loader, @NotNull final XiniSource source) {
        return loader.tryLoad(source).config().snapshot().files();
    }

    /**
     * Counts the errors among diagnostics.
     *
     * @param diagnostics the diagnostics
     * @return the number of errors
     */
    private static long errors(@NotNull final List<XiniDiagnostic> diagnostics) {
        return diagnostics.stream().filter(diagnostic -> diagnostic.severity() == Severity.ERROR).count();
    }
}
