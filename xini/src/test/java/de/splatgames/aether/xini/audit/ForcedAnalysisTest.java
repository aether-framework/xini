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

package de.splatgames.aether.xini.audit;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.audit.XiniAudit.ExternDeclaration;
import de.splatgames.aether.xini.audit.XiniAudit.Kind;
import de.splatgames.aether.xini.audit.XiniAudit.ScriptItem;
import de.splatgames.aether.xini.audit.XiniAudit.SymbolRead;
import de.splatgames.aether.xini.internal.audit.AuditSession;
import de.splatgames.aether.xini.internal.session.ClasspathMember;
import de.splatgames.aether.xini.internal.session.LoadRoot;
import de.splatgames.aether.xini.internal.session.LoadSettings;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.source.ContentHash;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests that an audit analyses the scripts of a file that requests {@code allow} even when the loader does not grant
 * it, and that it runs none of them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ForcedAnalysisTest {

    /**
     * A file that requests {@code allow}, declares one host function and calls it from a computed value.
     */
    private static final String LOOKUP = """
            #xini 1
            #scripts allow
            script {
              extern fn lookup(name: string) -> string;
            }
            region = ${ host::lookup("eu") }
            """;

    /**
     * Audits one memory file below the facade, so that the outcome tells whether the analysis was forced.
     *
     * @param settings the settings of the loader
     * @param text the text of the file
     * @return whether the analysis was forced
     */
    private static boolean forced(@NotNull final LoadSettings settings, @NotNull final String text) {
        return AuditSession.audit(settings, LoadRoot.memory("root.xini",
                name -> text.getBytes(StandardCharsets.UTF_8), null)).forced();
    }

    /**
     * Returns a script row with another mode and everything else equal.
     *
     * @param row the row
     * @param mode the mode
     * @return the copy
     */
    @NotNull
    private static ScriptItem withMode(@NotNull final ScriptItem row, @NotNull final ScriptMode mode) {
        return new ScriptItem(row.file(), row.kind(), row.path(), row.owner(), row.name(), row.line(), row.column(),
                mode, row.analysed(), row.secret(), row.hostFunctions(), row.capabilities(), row.writes(),
                row.symbols(), row.usesHost(), row.readsSecret(), row.readsDynamically(), row.isVolatile(),
                row.writesOpen());
    }

    @Test
    @DisplayName("a file that requests allow is analysed under the default loader, and its mode stays deny")
    void analysesAllowFileUnderDefaultLoader() {
        final XiniAudit audit = Xini.audit(XiniSource.text("root.xini", LOOKUP));

        assertAll(
                () -> assertThat(audit.scripts()).extracting(ScriptItem::kind, ScriptItem::path, ScriptItem::mode,
                                ScriptItem::analysed, ScriptItem::hostFunctions, ScriptItem::usesHost)
                        .containsExactly(tuple(Kind.COMPUTED, XiniPath.of("region"), ScriptMode.DENY, true,
                                List.of("lookup"), true)),
                () -> assertThat(audit.hostFunctions()).extracting(ExternDeclaration::name,
                                ExternDeclaration::line, ExternDeclaration::column, ExternDeclaration::bound,
                                ExternDeclaration::used)
                        .containsExactly(tuple("lookup", 4, 3, false, true)),
                () -> assertThat(audit.hostFunctions().getFirst().signature()).isNotNull(),
                () -> assertThat(audit.diagnostics()).extracting(XiniDiagnostic::code)
                        .doesNotContain("XINI2611"),
                () -> assertThat(audit.files()).extracting(XiniFile::scriptMode)
                        .containsExactly(ScriptMode.DENY),
                () -> assertThat(forced(LoadSettings.defaults(), LOOKUP)).isTrue());
    }

    @Test
    @DisplayName("the analysis findings of a forced file are their own list: type errors once, no grant findings")
    void analysisFindingsAreSeparate() {
        final XiniAudit audit = Xini.audit(XiniSource.text("typed.xini", """
                #xini 1
                #scripts allow
                script {
                  extern fn lookup(name: string) -> string;
                }
                n: int = ${ "text" }
                region = ${ host::lookup("eu") }
                """));

        assertAll(
                () -> assertThat(audit.analysisDiagnostics()).extracting(XiniDiagnostic::code)
                        .contains("XINI2301").doesNotContain("XINI2610", "XINI2611", "XINI2612", "XINI2613"),
                () -> assertThat(audit.analysisDiagnostics()).extracting(XiniDiagnostic::code)
                        .containsOnlyOnce("XINI2301"),
                () -> assertThat(audit.diagnostics()).extracting(XiniDiagnostic::code)
                        .doesNotContain("XINI2301"));
    }

    @Test
    @DisplayName("an enum of the file's own script types a key in the analysis, and is XINI1100 in the deny load")
    void keyTypeOfOwnScriptBlock() {
        final String text = """
                #xini 1
                #scripts allow
                script {
                    enum Mode { Fast, Slow }
                }
                mode: Mode = Fast
                """;
        final XiniAudit audit = Xini.audit(XiniSource.text("e.xini", text));
        assertAll(
                () -> assertThat(audit.diagnostics()).extracting(XiniDiagnostic::code)
                        .containsExactly("XINI0241", "XINI2015", "XINI1100"),
                () -> assertThat(audit.analysisDiagnostics()).isEmpty());
    }

    @Test
    @DisplayName("under a loader that grants allow the rows are equal except the mode, and nothing is forced")
    void grantedLoaderGivesEqualRows() {
        final XiniAudit denied = Xini.audit(XiniSource.text("root.xini", LOOKUP));
        final XiniAudit granted = Xini.loader().scripts(ScriptMode.ALLOW).audit(XiniSource.text("root.xini",
                LOOKUP));
        final XiniAudit text = Xini.loader().scripts(ScriptMode.TEXT).audit(XiniSource.text("root.xini", LOOKUP));

        assertAll(
                () -> assertThat(granted.scripts()).usingRecursiveFieldByFieldElementComparatorIgnoringFields("file")
                        .containsExactly(withMode(denied.scripts().getFirst(), ScriptMode.ALLOW)),
                () -> assertThat(text.scripts()).usingRecursiveFieldByFieldElementComparatorIgnoringFields("file")
                        .containsExactly(withMode(denied.scripts().getFirst(), ScriptMode.TEXT)),
                () -> assertThat(granted.scripts()).extracting(row -> row.file().name())
                        .containsExactly("mem:/root.xini"),
                () -> assertThat(granted.hostFunctions())
                        .usingRecursiveFieldByFieldElementComparatorIgnoringFields("file")
                        .isEqualTo(denied.hostFunctions()),
                () -> assertThat(granted.capabilities()).isEqualTo(denied.capabilities()),
                () -> assertThat(forced(LoadSettings.defaults().withScriptFallback(ScriptMode.ALLOW), LOOKUP))
                        .isFalse(),
                () -> assertThat(forced(LoadSettings.defaults().withScriptFallback(ScriptMode.TEXT), LOOKUP))
                        .isTrue());
    }

    @Test
    @Timeout(60)
    @DisplayName("a forced audit reads no more than an unforced one, and every row lies within the hashed content")
    void readsEveryFileOnce() {
        final String first = "#xini 1\n#scripts allow\nregion = ${ 1 + 1 }\n";
        final String later = "#xini 1\n#scripts allow\n\n\n\n\n\n\n\n\nregion = ${ 1 + 1 }\nother = ${ 2 + 2 }\n";
        final java.util.concurrent.atomic.AtomicInteger forcedReads = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger plainReads = new java.util.concurrent.atomic.AtomicInteger();
        final var outcome = AuditSession.audit(LoadSettings.defaults(), LoadRoot.memory("root.xini", name ->
                (forcedReads.incrementAndGet() == 1 ? first : later).getBytes(StandardCharsets.UTF_8), null));
        AuditSession.audit(LoadSettings.defaults().withScriptFallback(ScriptMode.ALLOW), LoadRoot.memory("root.xini",
                name -> (plainReads.incrementAndGet() == 1 ? first : later).getBytes(StandardCharsets.UTF_8), null));
        final var hash = outcome.report().files().getFirst().contentHash();
        final boolean hashesFirst = hash.equals(ContentHash.of(first.getBytes(StandardCharsets.UTF_8)));
        final boolean hashesLater = hash.equals(ContentHash.of(later.getBytes(StandardCharsets.UTF_8)));

        assertAll(
                () -> assertThat(outcome.forced()).isTrue(),
                () -> assertThat(forcedReads.get()).isEqualTo(plainReads.get()),
                () -> assertThat(hashesFirst || hashesLater).isTrue(),
                () -> assertThat(outcome.report().scripts()).extracting(row -> row.line())
                        .isEqualTo(hashesFirst ? List.of(3) : List.of(11, 12)));
    }

    @Test
    @Timeout(60)
    @DisplayName("a forced audit of a classpath root and its include reads each file as often as an unforced one")
    void readsClasspathFilesOnce(@TempDir @NotNull final Path directory) throws IOException {
        final Path marker = Files.writeString(directory.resolve("marker.xini"), "x", StandardCharsets.UTF_8);
        final CountingLoader counting = new CountingLoader(marker.toUri().toURL());
        final CountingLoader granted = new CountingLoader(marker.toUri().toURL());
        AuditSession.audit(LoadSettings.defaults().withScriptFallback(ScriptMode.ALLOW), LoadRoot.resource(
                ClasspathMember.loader(granted, ""), "root.xini"));
        final var outcome = AuditSession.audit(LoadSettings.defaults(), LoadRoot.resource(
                ClasspathMember.loader(counting, ""), "root.xini"));

        assertAll(
                () -> assertThat(outcome.forced()).isTrue(),
                () -> assertThat(counting.reads).containsOnlyKeys("root.xini", "b.xini"),
                () -> assertThat(granted.reads).containsOnlyKeys("root.xini", "b.xini"),
                () -> assertThat(counting.reads.entrySet()).allSatisfy(entry -> assertThat(entry.getValue().get())
                        .isEqualTo(granted.reads.get(entry.getKey()).get())));
    }

    /**
     * Class loader that serves two files, counts every open and serves other bytes on every later open.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingLoader extends ClassLoader {

        /**
         * Number of opens by resource name.
         */
        @NotNull
        private final Map<String, AtomicInteger> reads = new ConcurrentHashMap<>();

        /**
         * URL answered for every located resource.
         */
        @NotNull
        private final URL located;

        /**
         * Creates the loader.
         *
         * @param located URL of a regular file
         */
        private CountingLoader(@NotNull final URL located) {
            super(null);
            this.located = located;
        }

        /**
         * Creates a counter.
         *
         * @param name the resource name
         * @return a new counter
         */
        @NotNull
        private static AtomicInteger counter(@NotNull final String name) {
            return new AtomicInteger();
        }

        /**
         * Locates a known resource.
         *
         * @param name the resource name
         * @return a URL of a regular file, or {@code null}
         */
        @Nullable
        @Override
        public URL getResource(@NotNull final String name) {
            return name.equals("root.xini") || name.equals("b.xini") ? this.located : null;
        }

        /**
         * Opens a known resource and counts the open.
         *
         * @param name the resource name
         * @return the bytes, changed on every open, or {@code null}
         */
        @Nullable
        @Override
        public InputStream getResourceAsStream(@NotNull final String name) {
            if (!name.equals("root.xini") && !name.equals("b.xini")) {
                return null;
            }
            final int count = this.reads.computeIfAbsent(name, CountingLoader::counter).incrementAndGet();
            final String text = name.equals("root.xini")
                    ? "#xini 1\n#scripts allow\n#include 'b.xini'\na = ${ 1 + " + count + " }\n"
                    : "#xini 1\nb = ${ 1 + " + count + " }\n";
            return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("a granted file cannot call a function of a forced file, so its facts need nothing from the analysis")
    void granteeSeesNoFunctionOfForcedFile(@TempDir @NotNull final Path directory) throws IOException {
        Files.createDirectories(directory.resolve("sub"));
        Files.writeString(directory.resolve("sub").resolve("b.xini"), """
                #xini 1
                #scripts allow
                script {
                  extern fn lookup(name: string) -> string;
                  fn bfn() -> string = host::lookup("x");
                }
                bkey = ${ bfn() }
                """, StandardCharsets.UTF_8);
        Files.writeString(directory.resolve("a.xini"), """
                #xini 1
                #scripts allow
                #include 'sub/b.xini'
                akey = ${ bfn() }
                """, StandardCharsets.UTF_8);
        final XiniAudit audit = Xini.loader().scripts(ScriptMode.ALLOW)
                .scriptsBelow(directory.resolve("sub"), ScriptMode.DENY).audit(directory.resolve("a.xini"));
        assertAll(
                () -> assertThat(audit.diagnostics()).extracting(XiniDiagnostic::code).contains("XINI2201"),
                () -> assertThat(audit.scripts()).filteredOn(row -> row.file().name().endsWith("a.xini"))
                        .singleElement().satisfies(row -> assertAll(
                                () -> assertThat(row.mode()).isEqualTo(ScriptMode.ALLOW),
                                () -> assertThat(row.hostFunctions()).isEmpty(),
                                () -> assertThat(row.usesHost()).isFalse(),
                                () -> assertThat(row.readsSecret()).isFalse())),
                () -> assertThat(audit.scripts()).filteredOn(row -> row.file().name().endsWith("b.xini"))
                        .allSatisfy(row -> assertThat(row.mode()).isEqualTo(ScriptMode.DENY)));
    }

    @Test
    @DisplayName("a file that requests text and a silent file give sites only and are never forced")
    void textAndSilentFilesAreNotAnalysed() {
        final String text = "#xini 1\n#scripts text\nregion = ${ host::lookup(\"eu\") }\n";
        final String silent = "#xini 1\nregion = ${ host::lookup(\"eu\") }\n";
        for (final LoadSettings settings : List.of(LoadSettings.defaults(),
                LoadSettings.defaults().withScriptFallback(ScriptMode.ALLOW))) {
            for (final String file : List.of(text, silent)) {
                assertAll(
                        () -> assertThat(forced(settings, file)).isFalse(),
                        () -> assertThat(AuditSession.audit(settings, LoadRoot.memory("root.xini",
                                        name -> file.getBytes(StandardCharsets.UTF_8), null)).report().scripts())
                                .singleElement().satisfies(row -> assertThat(row.analysed()).isFalse()));
            }
        }
        for (final XiniLoader loader : List.of(Xini.loader().build(),
                Xini.loader().scripts(ScriptMode.ALLOW).build())) {
            for (final String file : List.of(text, silent)) {
                final XiniAudit audit = loader.audit(XiniSource.text("root.xini", file));
                assertAll(
                        () -> assertThat(audit.scripts()).extracting(ScriptItem::analysed, ScriptItem::hostFunctions)
                                .containsExactly(tuple(false, List.of())),
                        () -> assertThat(audit.hostFunctions()).isEmpty());
            }
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("a value that loops forever and one that divides by zero are analysed and never run")
    void runsNothing() {
        final String source = """
                #xini 1
                #scripts allow
                script {
                  fn spin() -> int { while true { } 0 }
                  fn zero() -> int = 0;
                }
                spin = ${ spin() }
                trap = ${ 1 / zero() }
                """;

        final XiniAudit audit = Xini.loader().scripts(ScriptMode.ALLOW).audit(XiniSource.text("root.xini",
                source));

        assertThat(audit.scripts()).filteredOn(row -> row.kind() == Kind.COMPUTED)
                .extracting(ScriptItem::path, ScriptItem::analysed)
                .containsExactly(tuple(XiniPath.of("spin"), true), tuple(XiniPath.of("trap"), true));
    }

    @Test
    @DisplayName("the audit path calls nothing of xini-runtime")
    void auditPathImportsNoRuntime() throws IOException {
        final Path main = Path.of("src", "main", "java", "de", "splatgames", "aether", "xini");
        for (final Path file : List.of(main.resolve("internal").resolve("audit").resolve("AuditSession.java"),
                main.resolve("internal").resolve("audit").resolve("AuditMerge.java"),
                main.resolve("internal").resolve("audit").resolve("AuditOutcome.java"),
                main.resolve("internal").resolve("session").resolve("PreparedLoad.java"),
                main.resolve("internal").resolve("session").resolve("LoadSession.java"),
                main.resolve("internal").resolve("view").resolve("AuditView.java"))) {
            assertThat(Files.readString(file, StandardCharsets.UTF_8)).as(file.toString())
                    .contains("package de.splatgames.aether.xini")
                    .doesNotContain("de.splatgames.aether.xini.runtime");
        }
    }

    @Test
    @DisplayName("a symbol that only a forced secret script reads is masked in every file")
    void masksSymbolsOfForcedSecretScripts() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("b.xini", "#xini 1\nr = ${REGION}\n"));
        final XiniAudit audit = Xini.loader().files(files).define("REGION", "qzjvwk-eu").audit(XiniSource.text(
                "root.xini", "#xini 1\n#scripts allow\n#include 'b.xini'\nsecret s = ${ REGION + \"x\" }\n"));
        final XiniAudit control = Xini.loader().files(files).define("REGION", "qzjvwk-eu").audit(XiniSource.text(
                "root.xini", "#xini 1\n#scripts allow\n#include 'b.xini'\nplain = ${ REGION + \"x\" }\n"));

        assertAll(
                () -> assertThat(audit.symbols()).filteredOn(read -> read.name().equals("REGION"))
                        .hasSize(2)
                        .allSatisfy(read -> assertThat(read).extracting(SymbolRead::masked, SymbolRead::value)
                                .containsExactly(true, null)),
                () -> assertThat(audit.toString()).doesNotContain("qzjvwk"),
                () -> assertThat(audit.render()).doesNotContain("qzjvwk"),
                () -> assertThat(audit.symbols().toString()).doesNotContain("qzjvwk"),
                () -> assertThat(control.symbols()).filteredOn(read -> read.name().equals("REGION"))
                        .hasSize(2)
                        .allSatisfy(read -> assertThat(read).extracting(SymbolRead::masked, SymbolRead::value)
                                .containsExactly(false, "qzjvwk-eu")));
    }

    @Test
    @Timeout(60)
    @DisplayName("5,000 computed keys in a forced file are analysed within the bound")
    void analysesManyKeys() {
        final StringBuilder source = new StringBuilder("#xini 1\n#scripts allow\n");
        for (int index = 0; index < 5_000; index++) {
            source.append('k').append(index).append(" = ${ ").append(index).append(" + 1 }\n");
        }

        final XiniAudit audit = Xini.audit(XiniSource.text("root.xini", source.toString()));

        assertAll(
                () -> assertThat(audit.scripts()).hasSize(5_000),
                () -> assertThat(audit.scripts()).allSatisfy(row -> assertThat(row.analysed()).isTrue()),
                () -> assertThat(audit.isComplete()).isTrue());
    }
}
