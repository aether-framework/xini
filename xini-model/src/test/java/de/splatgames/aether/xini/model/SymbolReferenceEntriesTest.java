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

package de.splatgames.aether.xini.model;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.condition.SymbolReference;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies symbol-reference values, diagnostics and authority through model queries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SymbolReferenceEntriesTest {

    /**
     * Common symbol-reference fixture after an optional script directive.
     */
    private static final String BODY = """
            #define MAX_WORKERS 64
            #define REGION "eu-1"
            [pool]
            workers: int = ${MAX_WORKERS}
            region: string = ${ REGION }
            double = ${ MAX_WORKERS * 2 }
            """;

    @Test
    @DisplayName("defined symbol references are data in deny, text and allow modes")
    void symbolReferenceIsDataInEveryMode() {
        final ModelLoads.Load denied = ModelLoads.load("app.xini", "#xini 1\n" + BODY);
        final ModelLoads.Load text = ModelLoads.load("app.xini", "#xini 1\n#scripts text\n" + BODY,
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.TEXT)));
        final ModelLoads.Load allowed = ModelLoads.load("app.xini", "#xini 1\n#scripts allow\n" + BODY,
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW)));

        for (final ModelLoads.Load load : List.of(denied, text, allowed)) {
            final FileEntries entries = entries(load);
            final Declaration workers = entries.find(XiniPath.of("pool", "workers")).getFirst();
            final Declaration region = entries.find(XiniPath.of("pool", "region")).getFirst();
            final Declaration script = entries.find(XiniPath.of("pool", "double")).getFirst();
            assertAll(
                    () -> assertThat(workers.value()).isEqualTo(
                            new XiniValue.Int(BigInteger.valueOf(64),
                                    de.splatgames.aether.xini.model.type.XiniType.INT, true, "64")),
                    () -> assertThat(region.value()).isEqualTo(
                            new XiniValue.Text("eu-1", de.splatgames.aether.xini.model.type.XiniType.STRING,
                                    "\"eu-1\"")),
                    () -> assertThat(entries.symbolReference(workers).origin())
                            .isEqualTo(XiniSymbols.Origin.FILE),
                    () -> assertThat(entries.symbolReference(region)).isNotNull(),
                    () -> assertThat(entries.symbolReferenceCount()).isEqualTo(2),
                    () -> assertThat(script.value()).isInstanceOf(XiniValue.Script.class));
        }
    }

    @Test
    @DisplayName("undefined one-name bodies warn only when scripts do not run")
    void undefinedNameWarnsOnlyWithoutScripts() {
        final ModelLoads.Load denied = ModelLoads.load("app.xini", "#xini 1\nk = ${ NOPE }\n");
        final ModelLoads.Load text = ModelLoads.load("app.xini",
                "#xini 1\n#scripts text\nk = ${ NOPE }\n",
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.TEXT)));
        final ModelLoads.Load allowed = ModelLoads.load("app.xini",
                "#xini 1\n#scripts allow\nk = ${ NOPE }\n",
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW)));

        final Diagnostic deniedWarning = only(diagnostics(denied), "XINI1727");
        final Diagnostic textWarning = only(diagnostics(text), "XINI1727");
        assertAll(
                () -> assertThat(deniedWarning.anchorSpan().start())
                        .isEqualTo("#xini 1\nk = ${ NOPE }\n".indexOf("NOPE")),
                () -> assertThat(textWarning.anchorSpan().start())
                        .isEqualTo("#xini 1\n#scripts text\nk = ${ NOPE }\n".indexOf("NOPE")),
                () -> assertThat(diagnostics(allowed)).noneMatch(
                        diagnostic -> diagnostic.code().id().equals("XINI1727")));
    }

    @Test
    @DisplayName("dotted file symbols require a contiguous body name")
    void dottedFileSymbolRequiresContiguousName() {
        final ModelLoads.Load contiguous = ModelLoads.load("app.xini", "#xini 1\n#define a.b 1\nk = ${a.b}\n");
        final ModelLoads.Load spaced = ModelLoads.load("app.xini", "#xini 1\n#define a.b 1\nk = ${ a . b }\n");
        final FileEntries contiguousEntries = entries(contiguous);
        final FileEntries spacedEntries = entries(spaced);

        assertAll(
                () -> assertThat(contiguousEntries.symbolReference(contiguousEntries.declarations().getFirst()).name())
                        .isEqualTo("a.b"),
                () -> assertThat(spacedEntries.declarations().getFirst().value()).isInstanceOf(XiniValue.Script.class),
                () -> assertThat(spacedEntries.symbolReferenceCount()).isZero());
    }

    @Test
    @DisplayName("a 255-unit host symbol name is data")
    void maximumLengthHostSymbolNameIsData() {
        final String name = "A".repeat(255);
        final XiniSymbols symbols = XiniSymbols.platform().toBuilder().define(name, 64L).build();
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\nk = ${" + name + "}\n",
                options -> options.withSymbols(symbols));
        final FileEntries entries = entries(load);

        assertAll(
                () -> assertThat(entries.declarations().getFirst().value()).isNotInstanceOf(XiniValue.Script.class),
                () -> assertThat(entries.symbolReference(entries.declarations().getFirst()).name()).isEqualTo(name),
                () -> assertThat(diagnostics(load)).noneMatch(diagnostic -> diagnostic.code().id().equals("XINI1727")));
    }

    @Test
    @DisplayName("an undefined file symbol after undef becomes a script")
    void undefinitionMakesAReferenceScript() {
        final ModelLoads.Load load = ModelLoads.load("app.xini",
                "#xini 1\n#define MAX 64\n#undef MAX\nk = ${MAX}\n");
        final FileEntries entries = entries(load);

        assertAll(
                () -> assertThat(entries.declarations().getFirst().value()).isInstanceOf(XiniValue.Script.class),
                () -> assertThat(entries.symbolReferenceCount()).isZero(),
                () -> assertThat(diagnostics(load)).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI1727"));
    }

    @Test
    @DisplayName("an inactive file definition does not make a reference data")
    void inactiveDefinitionMakesAReferenceScript() {
        final ModelLoads.Load load = ModelLoads.load("app.xini",
                "#xini 1\n#if false\n#define MAX 64\n#endif\nk = ${MAX}\n");
        final FileEntries entries = entries(load);

        assertAll(
                () -> assertThat(entries.declarations().getFirst().value()).isInstanceOf(XiniValue.Script.class),
                () -> assertThat(entries.symbolReferenceCount()).isZero(),
                () -> assertThat(diagnostics(load)).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI1727"));
    }

    @Test
    @DisplayName("a misplaced file definition does not make a reference data")
    void misplacedDefinitionMakesAReferenceScript() {
        final ModelLoads.Load load = ModelLoads.load("app.xini",
                "#xini 1\nfirst = 1\n#define MAX 64\nk = ${MAX}\n");
        final FileEntries entries = entries(load);

        assertAll(
                () -> assertThat(entries.find(XiniPath.of("k")).getFirst().value())
                        .isInstanceOf(XiniValue.Script.class),
                () -> assertThat(entries.symbolReferenceCount()).isZero(),
                () -> assertThat(diagnostics(load)).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI0210", "XINI1727"));
    }

    @Test
    @DisplayName("secret symbol references retain only a masked public value")
    void secretSymbolReferenceIsMasked() {
        final XiniSymbols symbols = XiniSymbols.platform().toBuilder().define("TOKEN", "hunter2").build();
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\nsecret token = ${TOKEN}\n",
                options -> options.withSymbols(symbols));
        final Declaration declaration = entries(load).declarations().getFirst();
        final XiniValue value = Objects.requireNonNull(declaration.value(), "value");
        final List<Diagnostic> diagnostics = diagnostics(load);

        assertAll(
                () -> assertThat(value).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(value.text()).isEqualTo(XiniValue.MASK),
                () -> assertThat(value).hasToString(XiniValue.MASK),
                () -> assertDiagnosticsHide(diagnostics, "hunter2"));
    }

    @Test
    @DisplayName("an undefined name in a secret computed value never appears in a diagnostic")
    void secretUndefinedNameStaysOutOfDiagnostics() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\nsecret password = ${hunter2}\n");
        final List<Diagnostic> diagnostics = diagnostics(load);

        assertAll(
                () -> assertThat(diagnostics).noneMatch(diagnostic -> diagnostic.code().id().equals("XINI1727")),
                () -> assertDiagnosticsHide(diagnostics, "hunter2"));
    }

    @Test
    @DisplayName("a secret file-symbol reference masks the definition literal")
    void secretFileSymbolReferenceMasksDefinitionLiteral() {
        final String marker = "file-symbol-secret-marker";
        final String source = "#xini 1\n#define TOKEN \"" + marker + "\"\nsecret token = ${TOKEN}\n";
        final FileEntries entries = entries(ModelLoads.load("app.xini", source));
        final int markerStart = source.indexOf(marker);

        assertThat(entries.maskedRanges()).anySatisfy(range -> {
            assertThat(range.start()).isLessThanOrEqualTo(markerStart);
            assertThat(range.end()).isGreaterThanOrEqualTo(markerStart + marker.length());
        });
    }

    @Test
    @DisplayName("host symbol conformance masks the value while file symbols remain explainable")
    void hostValueIsMaskedInConformance() {
        final XiniSymbols host = XiniSymbols.platform().toBuilder().define("PORT", 70_000L).build();
        final ModelLoads.Load hostLoad = ModelLoads.load("app.xini", "#xini 1\nport: u16 = ${PORT}\n",
                options -> options.withSymbols(host));
        final ModelLoads.Load fileLoad = ModelLoads.load("app.xini",
                "#xini 1\n#define PORT 70000\nport: u16 = ${PORT}\n");
        final Diagnostic hostFailure = only(diagnostics(hostLoad), "XINI1104");
        final Diagnostic fileFailure = only(diagnostics(fileLoad), "XINI1104");

        assertAll(
                () -> assertDiagnosticsHide(List.of(hostFailure), "70000"),
                () -> assertThat(fileFailure.message().toPlainString()).contains("70000"),
                () -> assertThat(hostFailure.notes()).extracting(note -> note.message().toPlainString())
                        .contains("the value is the symbol `PORT`"),
                () -> assertThat(fileFailure.notes()).extracting(note -> note.message().toPlainString())
                        .contains("the value is the symbol `PORT`"));
    }

    @Test
    @DisplayName("local host references stay masked while the public definition remains visible")
    void localHostReferenceIsMaskedAndExcluded() {
        final XiniSymbols host = XiniSymbols.platform().toBuilder().define("PORT", 70_000L).build();
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\nlocal port: u16 = ${PORT}\n",
                "base.xini", "#xini 1\nport: u16 = 1\n"), "input.xini",
                options -> options.withSymbols(host));
        final List<Diagnostic> diagnostics = diagnostics(load);
        final Diagnostic mismatch = only(diagnostics, "XINI1104");
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());

        assertAll(
                () -> assertDiagnosticsHide(diagnostics, "70000"),
                () -> assertThat(mismatch.notes()).extracting(note -> note.message().toPlainString())
                        .contains("the value is the symbol `PORT`"),
                () -> assertThat(snapshot.find(XiniPath.of("port")).value().text()).isEqualTo("1"));
    }

    @Test
    @DisplayName("masked host symbols retain their actual value kind in mismatch diagnostics")
    void hostValueKindIsNotSecret() {
        final String marker = "fast-secretish";
        final XiniSymbols host = XiniSymbols.platform().toBuilder().define("MODE", marker).build();
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\nk: int = ${MODE}\n",
                options -> options.withSymbols(host));
        final Diagnostic mismatch = only(diagnostics(load), "XINI1102");

        assertAll(
                () -> assertThat(mismatch.message().toPlainString()).contains("found string")
                        .doesNotContain("found secret", marker),
                () -> assertDiagnosticsHide(List.of(mismatch), marker),
                () -> assertThat(mismatch.notes()).extracting(note -> note.message().toPlainString())
                        .contains("the value is the symbol `MODE`"));
    }

    @Test
    @DisplayName("symbol tables cannot change a file's script request or effective mode")
    void scriptRequestIndependentOfSymbols() {
        final String source = "#xini 1\n#scripts text\nk = ${MAX}\n";
        final ModelLoads.Load empty = ModelLoads.load("app.xini", source,
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.TEXT))
                        .withSymbols(XiniSymbols.platform()));
        final ModelLoads.Load integer = ModelLoads.load("app.xini", source,
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.TEXT))
                        .withSymbols(XiniSymbols.platform().toBuilder().define("MAX", 64L).build()));
        final ModelLoads.Load text = ModelLoads.load("app.xini", source,
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.TEXT))
                        .withSymbols(XiniSymbols.platform().toBuilder().define("MAX", "x").build()));
        final XiniHeader expectedHeader = empty.evaluator().get(XiniModelQueries.HEADER, file(empty));
        final EffectiveScriptMode expectedMode = empty.evaluator().get(XiniModelQueries.SCRIPT_MODE, file(empty));

        for (final ModelLoads.Load load : List.of(integer, text)) {
            assertAll(
                    () -> assertThat(load.evaluator().get(XiniModelQueries.HEADER, file(load)))
                            .isEqualTo(expectedHeader),
                    () -> assertThat(load.evaluator().get(XiniModelQueries.SCRIPT_MODE, file(load)))
                            .isEqualTo(expectedMode));
        }
        assertThat(entries(empty)).isNotEqualTo(entries(integer));
        assertThat(entries(integer)).isNotEqualTo(entries(text));
    }

    @Test
    @DisplayName("undefined references in inactive branches do not warn")
    void inactiveBranchReferenceIsQuiet() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #if false
                k = ${NOPE}
                #endif
                visible = 1
                """);

        assertThat(diagnostics(load)).noneMatch(diagnostic -> diagnostic.code().id().equals("XINI1727"));
    }

    @Test
    @DisplayName("file-defined symbols do not cross an include boundary")
    void symbolsDoNotCrossIncludes() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#define PARENT 7\n#include 'child.xini'\nroot = ${PARENT}\n",
                "child.xini", "#xini 1\nchild = ${PARENT}\n"), "input.xini", options -> options);
        final FileEntries root = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), ResourceId.parse("mem:/input.xini")));
        final FileEntries child = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), ResourceId.parse("mem:/child.xini")));

        assertAll(
                () -> assertThat(root.declarations().getFirst().value()).isNotInstanceOf(XiniValue.Script.class),
                () -> assertThat(root.symbolReferenceCount()).isEqualTo(1),
                () -> assertThat(child.declarations().getFirst().value()).isInstanceOf(XiniValue.Script.class),
                () -> assertThat(child.symbolReferenceCount()).isZero(),
                () -> assertThat(diagnostics(load)).filteredOn(
                        diagnostic -> diagnostic.code().id().equals("XINI1727")).hasSize(1));
    }

    @Test
    @DisplayName("symbol references are data that an includer may override without an override modifier")
    void snapshotTreatsReferenceAsData() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", """
                        #xini 1
                        #define MAX 64
                        #include 'base.xini'
                        [pool]
                        workers: int = ${MAX}
                        """,
                "base.xini", "#xini 1\n[pool]\nworkers: int = 8\n"), "input.xini", options -> options);
        final FileEntries entries = entries(load);
        final Declaration declaration = entries.find(XiniPath.of("pool", "workers")).getFirst();
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());

        assertAll(
                () -> assertThat(declaration.value()).isEqualTo(new XiniValue.Int(BigInteger.valueOf(64),
                        de.splatgames.aether.xini.model.type.XiniType.INT, true, "64")),
                () -> assertThat(entries.symbolReference(declaration)).isNotNull(),
                () -> assertThat(snapshot.find(XiniPath.of("pool", "workers")).value().text()).isEqualTo("64"),
                () -> assertThat(diagnostics(load)).isEmpty());
    }

    @Test
    @DisplayName("a platform built-in produces a built-in symbol reference")
    void builtInReference() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\nfeature = ${java.version}\n");
        final FileEntries entries = entries(load);
        final SymbolReference reference = entries.symbolReference(entries.declarations().getFirst());

        assertThat(reference).isNotNull();
        assertThat(reference.origin()).isEqualTo(XiniSymbols.Origin.BUILT_IN);
    }

    /**
     * Returns root-file entries.
     *
     * @param load load fixture
     * @return immutable file entries
     */
    @NotNull
    private static FileEntries entries(@NotNull final ModelLoads.Load load) {
        return load.evaluator().get(XiniModelQueries.FILE_ENTRIES, file(load));
    }

    /**
     * Returns the root file key.
     *
     * @param load load fixture
     * @return root file key
     */
    @NotNull
    private static FileKey file(@NotNull final ModelLoads.Load load) {
        return new FileKey(load.key(), load.key().root());
    }

    /**
     * Returns complete model-check diagnostics.
     *
     * @param load load fixture
     * @return diagnostics in execution order
     */
    @NotNull
    private static List<Diagnostic> diagnostics(@NotNull final ModelLoads.Load load) {
        return load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
    }

    /**
     * Returns the only diagnostic with one code.
     *
     * @param diagnostics diagnostics to search
     * @param code wire code
     * @return only matching diagnostic
     */
    @NotNull
    private static Diagnostic only(@NotNull final List<Diagnostic> diagnostics, @NotNull final String code) {
        return diagnostics.stream().filter(diagnostic -> diagnostic.code().id().equals(code))
                .reduce((first, second) -> {
                    throw new AssertionError("more than one " + code);
                }).orElseThrow();
    }

    /**
     * Verifies that diagnostic text does not disclose one marker.
     *
     * @param diagnostics diagnostics to inspect
     * @param marker forbidden marker
     */
    private static void assertDiagnosticsHide(@NotNull final List<Diagnostic> diagnostics,
                                              @NotNull final String marker) {
        assertThat(diagnostics).allSatisfy(diagnostic -> {
            assertThat(diagnostic.message().toPlainString()).doesNotContain(marker);
            assertThat(diagnostic.labels()).filteredOn(label -> label.message() != null).allSatisfy(label ->
                    assertThat(Objects.requireNonNull(label.message(), "label.message").toPlainString())
                            .doesNotContain(marker));
            assertThat(diagnostic.notes()).allSatisfy(note ->
                    assertThat(note.message().toPlainString()).doesNotContain(marker));
        });
    }
}
