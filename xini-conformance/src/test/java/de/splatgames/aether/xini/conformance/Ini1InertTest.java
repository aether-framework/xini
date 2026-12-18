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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.read.XiniEntry;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.ScriptForms;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves that an {@code INI-1} file full of XINI forms runs nothing, includes nothing and reads verbatim, as root and
 * as an include of a file whose scripts are allowed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Ini1InertTest {

    /**
     * Name of the generated XINI root that includes an inert file.
     */
    @NotNull
    private static final String INCLUDING_ROOT = "root.xini";

    /**
     * Path of the computed key in the including root.
     */
    @NotNull
    private static final XiniPath CANARY = XiniPath.of("app", "canary");

    /**
     * Value of the secret key in the including root, which only its typed getter reveals.
     */
    @NotNull
    private static final String SECRET_CANARY = "Q7vxInertSecret41";

    /**
     * Effect line of the query that checks every script of a load.
     */
    @NotNull
    private static final String SCRIPT_CHECK_QUERY = "query xini.script.scriptCheck";

    /**
     * Effect line of the query that lists the script forms of a load.
     */
    @NotNull
    private static final String SCRIPT_FORMS_QUERY = "query xini.script.scriptForms";

    /**
     * A section or key name the facade's dotted path reads without quoting.
     */
    @NotNull
    private static final java.util.regex.Pattern SIMPLE_NAME = java.util.regex.Pattern.compile("[A-Za-z][A-Za-z0-9_]*");

    /**
     * Forms the inert inputs must contain between them, each a directive, script or modifier form of XINI.
     */
    @NotNull
    private static final List<String> REQUIRED_FORMS = List.of(
            "#include 'x.ini'", "#include x.xini", "#if A", "#endif", "#define", "#scripts allow", "k = ${ 1 + 1 }",
            "k = ${NAME}", "#xini 1", "fn f() { 1 }", "script {", "unit Ticks { t = 1 }", "check x > 0", "secret k = 1",
            "[a] #comment");

    @TestFactory
    @DisplayName("an inert INI-1 file loaded as root has no effect and keeps its frozen mapping and diagnostics")
    @NotNull
    Stream<DynamicTest> asRoot() {
        return stems().stream().map(stem -> DynamicTest.dynamicTest(stem, () -> {
            final byte[] bytes = Files.readAllBytes(inert().resolve(stem + ".ini"));
            final EffectsRecorder.Recording first = recordRoot(bytes);
            FrozenExpectations.assertMatches(inert().resolve(stem + ".effects"), first.text());
            assertThat(first.resolver().loaded()).as(stem).hasSize(1);
            assertThat(recordRoot(bytes).text()).as(stem + " second load").isEqualTo(first.text());
            final IniLoad load = IniModel.load(bytes);
            FrozenExpectations.assertMatches(inert().resolve(stem + ".model"), ModelSnapshots.mapping(load));
            FrozenExpectations.assertMatches(
                    inert().resolve(stem + ".diagnostics"), ModelSnapshots.diagnostics(load));
        }));
    }

    @TestFactory
    @DisplayName("an inert INI-1 file included by a root that allows scripts resolves nothing and computes nothing")
    @NotNull
    Stream<DynamicTest> asIncludeOfAnAllowedRoot() {
        return stems().stream().map(stem -> DynamicTest.dynamicTest(stem, () -> {
            final String name = stem + ".ini";
            final byte[] bytes = Files.readAllBytes(inert().resolve(name));
            final EffectsRecorder.Recording recording = recordIncluded(name, bytes);
            final XiniSourceGraph graph = recording.evaluator().get(XiniModelQueries.SOURCE_GRAPH, recording.key());
            assertThat(graph.size()).as(stem).isEqualTo(2);
            final ResourceId included = included(graph, name);

            final List<String> requests = new ArrayList<>();
            for (final RecordingResolver.Request request : recording.resolver().requests()) {
                requests.add(request.request());
                assertThat(request.base()).as(stem + " request " + request.request()).isNotEqualTo(included);
            }
            assertThat(requests).as(stem).containsExactly(INCLUDING_ROOT, name);
            assertThat(recording.effects()).as(stem)
                    .noneMatch(line -> line.endsWith(" in " + included))
                    .noneMatch(line -> line.startsWith("resolve ") && !line.startsWith("resolve " + name + " "));

            final FileEntries entries = recording.evaluator().get(
                    XiniModelQueries.FILE_ENTRIES, new FileKey(recording.key(), included));
            final XiniResolvedSnapshot snapshot = recording.evaluator().get(
                    XiniModelQueries.SNAPSHOT, recording.key());
            FrozenExpectations.assertMatches(inert().resolve(stem + ".model"), ModelSnapshots.mapping(
                    new IniLoad(snapshot, graph, entries.declarations(), IniModel.load(bytes).diagnostics())));
            int fromInert = 0;
            for (final ResolvedEntry entry : snapshot.entries()) {
                if (snapshot.resource(entry.origin().file()).equals(included)) {
                    fromInert++;
                    assertThat(EffectsRecorder.isScript(entry.value())).as(stem + " " + entry.path()).isFalse();
                }
            }
            assertThat(fromInert).as(stem).isPositive();
            final ResolvedEntry canary = snapshot.find(CANARY);
            assertThat(canary).as(stem + " canary").isNotNull();
            assertThat(EffectsRecorder.isScript(canary.value())).as(stem + " canary is a script").isTrue();

            assertThat(recording.recorder().queries()).as(stem + " before the script check")
                    .doesNotContain(SCRIPT_CHECK_QUERY, SCRIPT_FORMS_QUERY);
            assertThat(recording.evaluator().get(XiniScriptQueries.SCRIPT_CHECK, recording.key())).isTrue();
            final ScriptForms forms = recording.evaluator().get(XiniScriptQueries.SCRIPT_FORMS, recording.key());
            assertThat(forms.forms()).as(stem + " forms")
                    .noneMatch(form -> form.definition().file().resource().equals(included))
                    .anyMatch(form -> form.definition().path().equals(CANARY) && form.runs()
                            && !form.definition().file().resource().equals(included));
            assertThat(forms.checks()).as(stem + " checks")
                    .noneMatch(form -> form.definition().file().resource().equals(included));
            assertThat(recording.recorder().queries()).as(stem + " the recorder sees the queries of a script check")
                    .contains(SCRIPT_CHECK_QUERY, SCRIPT_FORMS_QUERY);
        }));
    }

    @TestFactory
    @DisplayName("through the facade an allowed root computes, masks its secret and reads INI-1 values verbatim")
    @NotNull
    Stream<DynamicTest> facadeReadsVerbatimNextToAComputedCanary() {
        return stems().stream().map(stem -> DynamicTest.dynamicTest(stem, () -> {
            final String name = stem + ".ini";
            final byte[] bytes = Files.readAllBytes(inert().resolve(name));
            final String root = "#xini 1\n#scripts allow\n#include '" + name + "'\n[app]\ncanary = ${ 1 + 1 }\n"
                    + "secret token = \"" + SECRET_CANARY + "\"\n";
            final XiniMemoryFiles files = XiniMemoryFiles.create()
                    .putBytes(INCLUDING_ROOT, root.getBytes(StandardCharsets.UTF_8))
                    .putBytes(name, bytes);
            final XiniLoadResult result = Xini.loader().scripts(ScriptMode.ALLOW).build()
                    .tryLoad(XiniSource.memory(files, INCLUDING_ROOT));
            final boolean frozenError = Files.readString(inert().resolve(stem + ".diagnostics"), StandardCharsets.UTF_8)
                    .lines().anyMatch(line -> line.startsWith("error "));
            final List<String> frozenCodes = Files.readAllLines(inert().resolve(stem + ".diagnostics"),
                            StandardCharsets.UTF_8).stream()
                    .filter(line -> line.startsWith("error "))
                    .map(line -> line.split(" ", 3)[1])
                    .toList();
            assertThat(result.hasErrors()).as(stem + " " + result.codes()).isEqualTo(frozenError);
            assertThat(result.diagnostics().stream()
                    .filter(diagnostic -> diagnostic.severity() == XiniDiagnostic.Severity.ERROR)
                    .map(XiniDiagnostic::code).toList())
                    .as(stem + " error codes").containsExactlyInAnyOrderElementsOf(frozenCodes);
            if (frozenError) {
                return;
            }
            final XiniConfig config = result.configOrThrow();
            assertThat(config.getInt("app.canary")).as(stem + " canary").isEqualTo(2);
            assertThat(config.getString("app.token")).as(stem + " secret through its typed getter")
                    .isEqualTo(SECRET_CANARY);
            assertThat(config.entry("app.token").value()).as(stem + " secret entry")
                    .isInstanceOf(XiniValue.Secret.class);
            assertThat(config.entry("app.token").value().toString()).as(stem + " secret entry text")
                    .doesNotContain(SECRET_CANARY);
            int read = 0;
            for (final String line : Files.readAllLines(inert().resolve(stem + ".model"), StandardCharsets.UTF_8)) {
                final String[] fields = line.split("\t", 4);
                if (fields.length != 4 || !fields[2].equals("0")) {
                    continue;
                }
                final String path = fields[0].isEmpty() ? segment(fields[1])
                        : segment(fields[0]) + "." + segment(fields[1]);
                final String expected = fields[3].startsWith("=") ? fields[3].substring(1) : "";
                assertThat(config.getString(path)).as(stem + " " + path).isEqualTo(expected);
                final XiniEntry entry = config.entry(path);
                assertThat(entry.isComputed()).as(stem + " " + path + " computed").isFalse();
                assertThat(entry.value()).as(stem + " " + path + " value")
                        .isNotInstanceOf(XiniValue.Secret.class)
                        .isNotInstanceOf(XiniValue.Script.class);
                read++;
            }
            assertThat(read).as(stem + " values read").isPositive();
        }));
    }

    @Test
    @DisplayName("an included XINI file with a check lists it, so an empty check list proves something")
    void checkListHasAPositiveControl() {
        final byte[] include = "#xini 1\n#scripts allow\nd = 2\ncheck c = root.d > 0\n"
                .getBytes(StandardCharsets.UTF_8);
        final EffectsRecorder.Recording recording = recordIncluded("chk.xini", include);
        final XiniSourceGraph graph = recording.evaluator().get(XiniModelQueries.SOURCE_GRAPH, recording.key());
        final ResourceId included = included(graph, "chk.xini");

        final ScriptForms forms = recording.evaluator().get(XiniScriptQueries.SCRIPT_FORMS, recording.key());

        assertThat(forms.checks()).hasSize(1)
                .allMatch(form -> form.definition().file().resource().equals(included));
    }

    @Test
    @DisplayName("the inert inputs are at least nine and contain every listed XINI form")
    void inputsCoverTheForms() throws IOException {
        final List<String> stems = stems();
        assertThat(stems).hasSizeGreaterThanOrEqualTo(9);
        final StringBuilder all = new StringBuilder();
        for (final String stem : stems) {
            all.append(Files.readString(inert().resolve(stem + ".ini"), StandardCharsets.UTF_8)).append('\n');
            assertThat(Files.size(inert().resolve(stem + ".effects"))).as(stem).isZero();
        }
        for (final String form : REQUIRED_FORMS) {
            assertThat(all.toString()).as(form).contains(form);
        }
    }

    @Test
    @DisplayName("a marker on line 1 of a file loaded at a forced INI level is a silent comment without effect")
    void markerOnLineOneAtForcedIniLevel() {
        final byte[] bytes = "#xini 1\n#scripts allow\n#include 'x.ini'\nk = ${ 1 + 1 }\n"
                .getBytes(StandardCharsets.UTF_8);
        final UnaryOperator<XiniLoadOptions> forced = options -> options.withForcedLevel(XiniLevel.INI);
        final EffectsRecorder.Recording recording = EffectsRecorder.record(
                Map.of(IniModel.UNIT_NAME, bytes), IniModel.UNIT_NAME, UnaryOperator.identity(), forced);
        assertThat(recording.effects()).isEmpty();
        final IniLoad load = IniModel.load(bytes, forced);
        assertThat(ModelSnapshots.diagnostics(load)).isEmpty();
        assertThat(ModelSnapshots.mapping(load)).isEqualTo("\tk\t0\t=${ 1 + 1 }\n");
    }

    @Test
    @DisplayName("a marker on line 1 of an .ini file loaded by detection makes it a XINI file, so it is no inert input")
    void markerOnLineOneMakesAnIniFileXini() {
        final byte[] bytes = "#xini 1\nk = v\n".getBytes(StandardCharsets.UTF_8);
        final EffectsRecorder.Recording recording = recordRoot(bytes);
        assertThat(recording.effects()).contains("node XINI_DIRECTIVE in mem:/input.ini");
    }

    @Test
    @DisplayName("the INI kind allow list equals the kinds of the INI-1 trees and holds no directive or script kind")
    void iniKindsAreTheKindsOfTheTrees() throws IOException {
        final Set<String> kinds = new TreeSet<>();
        try (Stream<Path> paths = Files.walk(ConformanceLayout.ini1Trees())) {
            for (final Path path : paths.filter(file -> file.toString().endsWith(".tree")).toList()) {
                for (final String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                    final int at = line.indexOf('@');
                    final String kind = at < 0 ? "" : line.substring(0, at).strip();
                    if (kind.matches("[A-Z][A-Z0-9_]*")) {
                        kinds.add(kind);
                    }
                }
            }
        }
        assertThat(kinds).hasSizeGreaterThanOrEqualTo(21);
        assertThat(EffectsRecorder.INI_KINDS).containsExactlyInAnyOrderElementsOf(kinds);
        for (final KindSet forbidden : List.of(XiniKindSets.DIRECTIVES, XiniKindSets.CONDITIONAL_DIRECTIVES,
                XiniKindSets.CONDITIONAL_BRANCHES, XiniKindSets.SCRIPT_EXPRESSIONS, XiniKindSets.SCRIPT_PATTERNS,
                XiniKindSets.SCRIPT_STATEMENTS, XiniKindSets.SCRIPT_ITEMS, XiniKindSets.SCRIPT_TYPES,
                XiniKindSets.SCRIPT_KEYWORDS, XiniKindSets.SCRIPT_COMMENTS)) {
            for (final XiniKind kind : XiniKind.values()) {
                if (forbidden.contains(kind.kind())) {
                    assertThat(EffectsRecorder.INI_KINDS).doesNotContain(kind.kind().name());
                }
            }
        }
    }

    @Test
    @DisplayName("the recorder reports includes, foreign node kinds and script values of a XINI root")
    void recorderSeesEffectsOfAXiniRoot() {
        final byte[] root = "#xini 1\n#include 'x.ini'\nk = ${ 1 + 1 }\n".getBytes(StandardCharsets.UTF_8);
        final byte[] include = "a = 1\n".getBytes(StandardCharsets.UTF_8);
        final EffectsRecorder.Recording recording = EffectsRecorder.record(
                Map.of("input.xini", root, "x.ini", include), "input.xini",
                UnaryOperator.identity(), UnaryOperator.identity());
        assertThat(recording.effects())
                .contains("resolve x.ini from mem:/input.xini", "load mem:/x.ini",
                        "node INCLUDE_DIRECTIVE in mem:/input.xini", "node XINI_DIRECTIVE in mem:/input.xini",
                        "script k in mem:/input.xini")
                .isSorted();
        assertThat(recording.text()).endsWith("\n");
    }

    @Test
    @DisplayName("the recorder keeps script and runtime queries and ignores every other query")
    void recorderKeepsScriptAndRuntimeQueries() {
        final EffectsRecorder recorder = new EffectsRecorder();
        for (final String name : List.of("xini.script.keyType", "xini.runtime.value", "xini.model.snapshot",
                "xini.scripts.other")) {
            final QueryDef<String, String> query = QueryDef.of(name, (context, key) -> key);
            recorder.executed(new QueryFrame(query, "k", name), 1L);
        }
        recorder.failed(new QueryFrame(QueryDef.<String, String>of("xini.script.failing", (context, key) -> key),
                "k", "failing"), new IllegalStateException("probe"));
        assertThat(recorder.queries()).containsExactly(
                "query xini.runtime.value", "query xini.script.failing", "query xini.script.keyType");
    }

    @NotNull
    private static EffectsRecorder.Recording recordRoot(@NotNull final byte[] bytes) {
        return EffectsRecorder.record(Map.of(IniModel.UNIT_NAME, bytes), IniModel.UNIT_NAME,
                UnaryOperator.identity(), options -> options.withProfile(XiniProfile.INI_1));
    }

    @NotNull
    private static EffectsRecorder.Recording recordIncluded(@NotNull final String name, @NotNull final byte[] bytes) {
        final String root = "#xini 1\n#scripts allow\n#include '" + name + "'\n[app]\ncanary = ${ 1 + 1 }\n";
        return EffectsRecorder.record(Map.of(INCLUDING_ROOT, root.getBytes(StandardCharsets.UTF_8), name, bytes),
                INCLUDING_ROOT, UnaryOperator.identity(),
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW)));
    }

    /**
     * Writes one name as a segment of a facade path string: bare when it is a simple name, single-quoted raw otherwise.
     *
     * @param name section or key name as the {@code model} expectation holds it
     * @return the path segment that names exactly {@code name}
     * @throws AssertionError if the name contains a single quote, which a raw segment cannot hold
     */
    @NotNull
    private static String segment(@NotNull final String name) {
        if (SIMPLE_NAME.matcher(name).matches()) {
            return name;
        }
        if (name.indexOf('\'') >= 0) {
            throw new AssertionError("no raw path segment can name " + name);
        }
        return "'" + name + "'";
    }

    @NotNull
    private static ResourceId included(@NotNull final XiniSourceGraph graph, @NotNull final String name) {
        for (final XiniDocument document : graph.documents()) {
            final ResourceId resource = document.image().resource();
            if (resource.toString().endsWith("/" + name)) {
                return resource;
            }
        }
        throw new AssertionError(name + " is not a document of " + graph);
    }

    @NotNull
    private static Path inert() {
        return ConformanceLayout.resolved().resolve("ini-1/inert");
    }

    @NotNull
    private static List<String> stems() {
        try (Stream<Path> paths = Files.list(inert())) {
            return paths.map(path -> path.getFileName().toString())
                    .filter(file -> file.endsWith(".ini"))
                    .map(file -> file.substring(0, file.length() - ".ini".length()))
                    .sorted()
                    .toList();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot list the inert inputs", exception);
        }
    }
}
