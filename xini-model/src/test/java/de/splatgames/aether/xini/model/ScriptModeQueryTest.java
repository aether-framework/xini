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
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies effective script modes, computed sites and their diagnostics through real model loads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptModeQueryTest {

    @Test
    @DisplayName("the three requests and three fallback grants form the complete effective lattice")
    void completeLattice() {
        assertMode("deny", ScriptMode.DENY, ScriptMode.DENY,
                EffectiveScriptMode.Reason.HEADER_REQUESTS_DENY);
        assertMode("deny", ScriptMode.TEXT, ScriptMode.DENY,
                EffectiveScriptMode.Reason.HEADER_REQUESTS_DENY);
        assertMode("deny", ScriptMode.ALLOW, ScriptMode.DENY,
                EffectiveScriptMode.Reason.HEADER_REQUESTS_DENY);
        assertMode("text", ScriptMode.DENY, ScriptMode.DENY,
                EffectiveScriptMode.Reason.HOST_GRANTS_DENY);
        assertMode("text", ScriptMode.TEXT, ScriptMode.TEXT,
                EffectiveScriptMode.Reason.HEADER_REQUESTS_TEXT);
        assertMode("text", ScriptMode.ALLOW, ScriptMode.TEXT,
                EffectiveScriptMode.Reason.HEADER_REQUESTS_TEXT);
        assertMode("allow", ScriptMode.DENY, ScriptMode.DENY,
                EffectiveScriptMode.Reason.HOST_GRANTS_DENY);
        assertMode("allow", ScriptMode.TEXT, ScriptMode.TEXT,
                EffectiveScriptMode.Reason.HOST_GRANTS_TEXT);
        assertMode("allow", ScriptMode.ALLOW, ScriptMode.ALLOW,
                EffectiveScriptMode.Reason.ALLOWED);
    }

    @Test
    @DisplayName("deny withholds source while text and allow retain exact delimiter contents")
    void computedSourceRetention() {
        final String source = "#xini 1\n#scripts text\nx = ${ 1 + 2 }\n";
        final ModelLoads.Load denied = load(source, ScriptMode.DENY);
        final ModelLoads.Load text = load(source, ScriptMode.TEXT);
        final ModelLoads.Load allowed = ModelLoads.load("app.xini",
                "#xini 1\n#scripts allow\nx = ${ 1 + 2 }\n",
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW)));
        final ScriptText deniedText = script(denied);
        final ScriptText retainedText = script(text);
        final ScriptText allowedText = script(allowed);

        assertAll(
                () -> assertThat(deniedText.source()).isEmpty(),
                () -> assertThat(deniedText.line()).isEqualTo(3),
                () -> assertThat(deniedText.column()).isEqualTo(7),
                () -> assertThat(retainedText.source()).isEqualTo(" 1 + 2 "),
                () -> assertThat(retainedText.line()).isEqualTo(3),
                () -> assertThat(retainedText.column()).isEqualTo(7),
                () -> assertThat(allowedText.source()).isEqualTo(" 1 + 2 "));
    }

    @Test
    @DisplayName("a forced XINI level recognizes a computed value in an INI-named file")
    void forcedXiniLevelRecognizesComputedValue() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "x = ${ 1 }\n",
                options -> options.withForcedLevel(XiniLevel.XINI));

        assertThat(script(load).source()).isEmpty();
    }

    @Test
    @DisplayName("a retained byte-order mark shifts a first-line script location")
    void byteOrderMarkShiftsScriptLocation() {
        final ModelLoads.Load load = seededLoad("﻿x = ${ 1 }\n", ScriptMode.TEXT);
        final ScriptText script = script(load);

        assertAll(
                () -> assertThat(script.source()).isEmpty(),
                () -> assertThat(script.line()).isEqualTo(1),
                () -> assertThat(script.column()).isEqualTo(8));
    }

    @Test
    @DisplayName("computed source preserves CRLF and locations count Unicode code points")
    void exactSourceAndCodePointLocations() {
        final ModelLoads.Load multiline = ModelLoads.load("app.xini",
                "#xini 1\r\n#scripts text\r\nx = ${\r\n 3 }\r\n",
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.TEXT)));
        final ModelLoads.Load astral = ModelLoads.load("app.xini",
                "#xini 1\n#scripts text\n\"k😀\" = ${ 1 }\n",
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.TEXT)));
        final ScriptText multilineText = script(multiline, XiniPath.of("x"));
        final ScriptText astralText = script(astral, XiniPath.of("k😀"));

        assertAll(
                () -> assertThat(multilineText.source()).isEqualTo("\r\n 3 "),
                () -> assertThat(multilineText.line()).isEqualTo(3),
                () -> assertThat(multilineText.column()).isEqualTo(7),
                () -> assertThat(astralText.source()).isEqualTo(" 1 "),
                () -> assertThat(astralText.line()).isEqualTo(3),
                () -> assertThat(astralText.column()).isEqualTo(10));
    }

    @Test
    @DisplayName("an unterminated computed site retains no source under text or allow")
    void unterminatedComputedSourceIsWithheld() {
        final String source = "#xini 1\n#scripts allow\nq = ${ 1\nsecret pw = marker\n[s]\nk = v\n";
        final ModelLoads.Load text = load(source, ScriptMode.TEXT);
        final ModelLoads.Load allowed = load(source, ScriptMode.ALLOW);

        assertAll(
                () -> assertThat(script(text, XiniPath.of("q")).source()).isEmpty(),
                () -> assertThat(script(allowed, XiniPath.of("q")).source()).isEmpty());
    }

    @Test
    @DisplayName("diagnostics exclude retained script source in every effective mode")
    void reducedRequestDiagnostics() {
        final String marker = "PRIVATE_MARKER_7f31";
        final ModelLoads.Load denied = ModelLoads.load("app.xini",
                "#xini 1\n#scripts allow\nx = ${ " + marker + " }\n",
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.DENY)));
        final ModelLoads.Load text = ModelLoads.load("app.xini",
                "#xini 1\n#scripts text\nx = ${ " + marker + " + 0 }\n",
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.TEXT)));
        final ModelLoads.Load allowed = ModelLoads.load("app.xini",
                "#xini 1\n#scripts allow\nx = ${ " + marker + " }\n",
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW)));
        final List<Diagnostic> diagnostics = diagnostics(denied);
        final Diagnostic reduced = diagnostics.stream()
                .filter(diagnostic -> diagnostic.code().id().equals("XINI0241")).findFirst().orElseThrow();
        final Diagnostic forms = diagnostics.stream()
                .filter(diagnostic -> diagnostic.code().id().equals("XINI2015")).findFirst().orElseThrow();

        assertAll(
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI0241", "XINI1727", "XINI2015"),
                () -> assertThat(reduced.message().toPlainString())
                        .isEqualTo("scripts of `mem:/app.xini` requested `allow` and run as `deny`"),
                () -> assertThat(reduced.anchorSpan().range().start()).isEqualTo(17),
                () -> assertThat(reduced.labels().getFirst().message().toPlainString())
                        .isEqualTo("requested here"),
                () -> assertThat(reduced.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("the host grants `deny` for this file"),
                () -> assertThat(forms.message().toPlainString())
                        .isEqualTo("1 script in this file will not run: the host grants `deny`"),
                () -> assertThat(forms.labels().getFirst().message().toPlainString())
                        .isEqualTo("first script"),
                () -> assertThat(forms.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("the host application decides whether the scripts of a file run"),
                () -> assertThat(script(text).source()).contains(marker),
                () -> assertThat(script(allowed).source()).contains(marker));
        assertDiagnosticsHide(diagnostics.stream()
                .filter(diagnostic -> !diagnostic.code().id().equals("XINI1727")).toList(), marker);
        assertDiagnosticsHide(diagnostics(text).stream()
                .filter(diagnostic -> !diagnostic.code().id().equals("XINI1727")).toList(), marker);
        assertDiagnosticsHide(diagnostics(allowed), marker);
    }

    @Test
    @DisplayName("one-name script diagnostics identify the undefined symbol")
    void oneNameScriptDiagnosticNamesUndefinedSymbol() {
        final String name = "NOPE";
        final ModelLoads.Load denied = ModelLoads.load("app.xini",
                "#xini 1\n#scripts allow\nx = ${ " + name + " }\n",
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.DENY)));
        final ModelLoads.Load text = ModelLoads.load("app.xini",
                "#xini 1\n#scripts text\nx = ${ " + name + " }\n",
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.TEXT)));
        final ModelLoads.Load allowed = ModelLoads.load("app.xini",
                "#xini 1\n#scripts allow\nx = ${ " + name + " }\n",
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW)));

        assertAll(
                () -> assertThat(diagnostics(denied).stream()
                        .filter(diagnostic -> diagnostic.code().id().equals("XINI1727")).findFirst().orElseThrow()
                        .message().toPlainString())
                        .isEqualTo("`NOPE` is not a defined symbol; this value is a script and scripts are not enabled "
                                + "for this file"),
                () -> assertThat(diagnostics(text).stream()
                        .filter(diagnostic -> diagnostic.code().id().equals("XINI1727")).findFirst().orElseThrow()
                        .message().toPlainString())
                        .isEqualTo("`NOPE` is not a defined symbol; this value is a script and scripts are not enabled "
                                + "for this file"),
                () -> assertThat(diagnostics(allowed)).extracting(diagnostic -> diagnostic.code().id())
                        .doesNotContain("XINI1727"));
    }

    @Test
    @DisplayName("beside an unknown modifier the warning stays at the key")
    void unknownModifierKeepsTheWarningAtTheKey() {
        final String source = "#xini 1\nsecrte pw     =     ${ \"hunter2\" }\n";

        final Diagnostic warning = blocked(source, ScriptMode.DENY);

        assertThat(warning.anchorSpan().range().start()).isEqualTo(source.indexOf("pw"));
    }

    @Test
    @DisplayName("a computed entry rejected for its path still counts as a script form")
    void unusablePathStillCountsAsScriptForm() {
        final ModelLoads.Load load = ModelLoads.load("app.xini",
                "#xini 1\n#scripts deny\na.b = ${ 1 }\n",
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW))
                        .withSyntaxLimits(options.syntaxLimits().withMaxPathDepth(1)));
        final List<Diagnostic> diagnostics = diagnostics(load);

        assertAll(
                () -> assertThat(load.evaluator().get(XiniModelQueries.FILE_ENTRIES, file(load)).paths()).isEmpty(),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI0040", "XINI2015"),
                () -> assertThat(diagnostics.getLast().message().toPlainString())
                        .isEqualTo("1 script in this file will not run: the header requests `deny`"));
    }

    @Test
    @DisplayName("all committed script forms produce one diagnostic that states their literal count")
    void allFormsDiagnosticCountsFourForms() {
        final ModelLoads.Load load = load("#xini 1\n#scripts deny\n[s]\na = ${ 1 }\nfn f() = 1\n"
                + "check c = true\nscript { }\n", ScriptMode.ALLOW);

        final List<Diagnostic> diagnostics = diagnostics(load);

        assertAll(
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI2015"),
                () -> assertThat(diagnostics.getFirst().message().toPlainString())
                        .isEqualTo("4 scripts in this file will not run: the header requests `deny`"));
    }

    @Test
    @DisplayName("every non-running reason has stable diagnostic text and actionable help")
    void allNonRunningReasons() {
        final Diagnostic silent = blocked("#xini 1\nx = ${ 1 }\n", ScriptMode.ALLOW);
        final Diagnostic headerDeny = blocked("#xini 1\n#scripts deny\nx = ${ 1 }\n", ScriptMode.ALLOW);
        final Diagnostic headerText = blocked("#xini 1\n#scripts text\nx = ${ 1 }\n", ScriptMode.ALLOW);
        final Diagnostic hostDeny = blocked("#xini 1\n#scripts allow\nx = ${ 1 }\n", ScriptMode.DENY);
        final Diagnostic hostText = blocked("#xini 1\n#scripts allow\nx = ${ 1 }\n", ScriptMode.TEXT);

        assertAll(
                () -> assertThat(silent.message().toPlainString()).isEqualTo(
                        "1 script in this file will not run: "
                                + "the header has no valid `#scripts` directive"),
                () -> assertThat(headerDeny.message().toPlainString()).isEqualTo(
                        "1 script in this file will not run: the header requests `deny`"),
                () -> assertThat(headerText.message().toPlainString()).isEqualTo(
                        "1 script in this file will not run: the header requests `text`"),
                () -> assertThat(hostDeny.message().toPlainString()).isEqualTo(
                        "1 script in this file will not run: the host grants `deny`"),
                () -> assertThat(hostText.message().toPlainString()).isEqualTo(
                        "1 script in this file will not run: the host grants `text`"),
                () -> assertThat(silent.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("request execution with `#scripts allow` in the header; "
                                + "the host must grant it"),
                () -> assertThat(headerDeny.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("request execution with `#scripts allow` in the header; "
                                + "the host must grant it"),
                () -> assertThat(headerText.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("request execution with `#scripts allow` in the header; "
                                + "the host must grant it"),
                () -> assertThat(hostDeny.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("the host application decides whether the scripts of a file run"),
                () -> assertThat(hostText.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("the host application decides whether the scripts of a file run"));
    }

    @Test
    @DisplayName("an includer's allow request never grants authority to a silent included file")
    void includedFileDoesNotInheritScriptAuthority() {
        final ModelLoads.Load load = ModelLoads.files(java.util.Map.of(
                "input.xini", "#xini 1\n#scripts allow\n#include 'lib.xini'\n",
                "lib.xini", "#xini 1\ncomputed = ${ PRIVATE_INCLUDED_SCRIPT }\n"),
                "input.xini", options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW)));
        final FileKey included = new FileKey(load.key(), ResourceId.parse("mem:/lib.xini"));
        final EffectiveScriptMode mode = load.evaluator().get(XiniModelQueries.SCRIPT_MODE, included);
        final Declaration declaration = load.evaluator().get(XiniModelQueries.FILE_ENTRIES, included)
                .find(XiniPath.of("computed")).getFirst();
        final XiniValue value = declaration.value();

        assertAll(
                () -> assertThat(mode.effective()).isEqualTo(ScriptMode.DENY),
                () -> assertThat(value).isInstanceOf(XiniValue.Script.class),
                () -> assertThat(value.text()).isEmpty(),
                () -> assertThat(diagnostics(load)).filteredOn(
                        diagnostic -> diagnostic.code().id().equals("XINI2015")).hasSize(1));
    }

    @Test
    @DisplayName("equal inputs produce equal header, mode, entries and diagnostics")
    void equalEvaluators() {
        final String source = "#xini 1\n#scripts allow\nx = ${ 1 }\n";
        final ModelLoads.Load first = load(source, ScriptMode.TEXT);
        final ModelLoads.Load second = load(source, ScriptMode.TEXT);
        final FileKey firstFile = file(first);
        final FileKey secondFile = file(second);

        assertAll(
                () -> assertThat(first.evaluator().get(XiniModelQueries.HEADER, firstFile))
                        .isEqualTo(second.evaluator().get(XiniModelQueries.HEADER, secondFile)),
                () -> assertThat(first.evaluator().get(XiniModelQueries.SCRIPT_MODE, firstFile))
                        .isEqualTo(second.evaluator().get(XiniModelQueries.SCRIPT_MODE, secondFile)),
                () -> assertThat(first.evaluator().get(XiniModelQueries.FILE_ENTRIES, firstFile))
                        .isEqualTo(second.evaluator().get(XiniModelQueries.FILE_ENTRIES, secondFile)),
                () -> assertThat(diagnostics(first)).isEqualTo(diagnostics(second)));
    }

    @Test
    @DisplayName("a claimed module grant cannot raise the directory answer")
    void moduleGrantOnlyLowersDirectoryAnswer() {
        final ScriptCeiling ceiling = ScriptCeiling.of(ScriptMode.DENY)
                .withBelow(ResourceId.parse("mem:/conf/"), ScriptMode.TEXT)
                .withModule(ModuleName.of("app.base"), ScriptMode.ALLOW);
        final ModelLoads.Load load = ModelLoads.load("conf/app.xini",
                "#xini 1\n#module app.base\n#scripts allow\nx = ${ 1 }\n",
                options -> options.withScriptCeiling(ceiling));
        final EffectiveScriptMode scripts = load.evaluator().get(XiniModelQueries.SCRIPT_MODE, file(load));
        assertAll(
                () -> assertThat(scripts.grant()).isEqualTo(ScriptMode.TEXT),
                () -> assertThat(scripts.effective()).isEqualTo(ScriptMode.TEXT),
                () -> assertThat(scripts.reason()).isEqualTo(EffectiveScriptMode.Reason.HOST_GRANTS_TEXT));
    }

    @Test
    @DisplayName("a ceiling without module grants does not demand the module table")
    void resourceOnlyCeilingDoesNotDemandModuleTable() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#module app.base\n#scripts allow\n#include 'a.xini'\n",
                "a.xini", "#xini 1\n#module app.base\n"), "input.xini",
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW)));
        final FileKey root = file(load);
        final EffectiveScriptMode scripts = load.evaluator().get(XiniModelQueries.SCRIPT_MODE, root);
        final List<Diagnostic> local = load.evaluator().accumulated(
                XiniModelQueries.SCRIPT_MODE, root, Accumulator.DIAGNOSTICS);
        assertAll(
                () -> assertThat(scripts.effective()).isEqualTo(ScriptMode.ALLOW),
                () -> assertThat(local).extracting(diagnostic -> diagnostic.code().id())
                        .doesNotContain("XINI1502"),
                () -> assertThat(diagnostics(load)).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI1502"));
    }

    @Test
    @DisplayName("an unrelated module grant does not demand the module table")
    void unmatchedModuleGrantDoesNotDemandModuleTable() {
        final ScriptCeiling ceiling = ScriptCeiling.of(ScriptMode.ALLOW)
                .withModule(ModuleName.of("other.name"), ScriptMode.TEXT);
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#module app.base\n#scripts allow\n#include 'a.xini'\n",
                "a.xini", "#xini 1\n#module app.base\n"), "input.xini",
                options -> options.withScriptCeiling(ceiling));
        final FileKey root = file(load);
        final EffectiveScriptMode scripts = load.evaluator().get(XiniModelQueries.SCRIPT_MODE, root);
        final List<Diagnostic> local = load.evaluator().accumulated(
                XiniModelQueries.SCRIPT_MODE, root, Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(scripts.effective()).isEqualTo(ScriptMode.ALLOW),
                () -> assertThat(local).extracting(diagnostic -> diagnostic.code().id())
                        .doesNotContain("XINI1502"));
    }

    @Test
    @DisplayName("snapshot file descriptors expose request and effective modes")
    void snapshotFileModesAndDirectoryGrant() {
        final ModelLoads.Load load = ModelLoads.load("conf/app.xini",
                "#xini 1\n#scripts allow\nx = ${ 1 }\n",
                options -> options.withScriptCeiling(ScriptCeiling.silent()
                        .withBelow(de.splatgames.aether.nodes.source.ResourceId.parse("mem:/conf/"),
                                ScriptMode.ALLOW)));
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final XiniFile file = snapshot.files().getFirst();

        assertAll(
                () -> assertThat(file.requestedScriptMode()).isEqualTo(ScriptMode.ALLOW),
                () -> assertThat(file.scriptMode()).isEqualTo(ScriptMode.ALLOW),
                () -> assertThat(diagnostics(load)).isEmpty());
    }

    @Test
    @DisplayName("snapshot file descriptors retain a host-reduced effective mode")
    void snapshotFileModesReflectHostReduction() {
        final ModelLoads.Load load = load("#xini 1\n#scripts allow\nx = ${ 1 }\n", ScriptMode.TEXT);
        final XiniFile file = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key()).files().getFirst();

        assertAll(
                () -> assertThat(file.requestedScriptMode()).isEqualTo(ScriptMode.ALLOW),
                () -> assertThat(file.scriptMode()).isEqualTo(ScriptMode.TEXT));
    }

    /**
     * Verifies that diagnostics do not disclose an in-file script marker.
     *
     * @param diagnostics diagnostics to inspect
     * @param marker script-only marker text
     */
    private static void assertDiagnosticsHide(@NotNull final List<Diagnostic> diagnostics,
                                              @NotNull final String marker) {
        assertThat(diagnostics).allSatisfy(diagnostic -> {
            assertThat(diagnostic.message().toPlainString()).doesNotContain(marker);
            assertThat(diagnostic.labels()).filteredOn(label -> label.message() != null).allSatisfy(label ->
                    assertThat(label.message().toPlainString()).doesNotContain(marker));
            assertThat(diagnostic.notes()).allSatisfy(note ->
                    assertThat(note.message().toPlainString()).doesNotContain(marker));
        });
    }

    /**
     * Returns the one non-running-script diagnostic for a scenario.
     *
     * @param source complete source
     * @param fallback host fallback grant
     * @return script denial diagnostic
     */
    @NotNull
    private static Diagnostic blocked(@NotNull final String source, @NotNull final ScriptMode fallback) {
        return diagnostics(load(source, fallback)).stream()
                .filter(diagnostic -> diagnostic.code().id().equals("XINI2015"))
                .findFirst().orElseThrow();
    }

    /**
     * Loads one explicit request under one fallback and checks its expected derivation.
     *
     * @param request exact directive keyword
     * @param grant fallback host grant
     * @param effective expected effective mode
     * @param reason expected reason
     */
    private static void assertMode(@NotNull final String request, @NotNull final ScriptMode grant,
                                   @NotNull final ScriptMode effective,
                                   @NotNull final EffectiveScriptMode.Reason reason) {
        final ModelLoads.Load load = load("#xini 1\n#scripts " + request + "\nx = 1\n", grant);
        final EffectiveScriptMode scripts = load.evaluator().get(XiniModelQueries.SCRIPT_MODE, file(load));
        assertAll(
                () -> assertThat(scripts.effective()).isEqualTo(effective),
                () -> assertThat(scripts.reason()).isEqualTo(reason));
    }

    /**
     * Supplies text directly so a leading byte-order-mark character remains in the parsed source.
     *
     * @param text complete source text
     * @param fallback host fallback mode
     * @return load fixture with retained text
     */
    @NotNull
    private static ModelLoads.Load seededLoad(@NotNull final String text, @NotNull final ScriptMode fallback) {
        final ResourceId resource = ResourceId.parse("mem:/app.xini");
        final XiniFileImage image = XiniFileImage.ofText(resource, OriginKind.HOST,
                new LoadResult.Loaded(SourceText.of("mem:/app.xini", text), StandardCharsets.UTF_8, false));
        return ModelLoads.seeded("app.xini", image,
                options -> options.withScriptCeiling(ScriptCeiling.of(fallback)));
    }

    /**
     * Loads text with one fallback script ceiling.
     *
     * @param source complete source
     * @param fallback host fallback
     * @return load fixture
     */
    @NotNull
    private static ModelLoads.Load load(@NotNull final String source, @NotNull final ScriptMode fallback) {
        return ModelLoads.load("app.xini", source,
                options -> options.withScriptCeiling(ScriptCeiling.of(fallback)));
    }

    /**
     * Returns the root file key of one load.
     *
     * @param load load fixture
     * @return root file key
     */
    @NotNull
    private static FileKey file(@NotNull final ModelLoads.Load load) {
        return new FileKey(load.key(), load.key().root());
    }

    /**
     * Returns the script carrier of path {@code x}.
     *
     * @param load load fixture
     * @return retained script source
     */
    @NotNull
    private static ScriptText script(@NotNull final ModelLoads.Load load) {
        return script(load, XiniPath.of("x"));
    }

    /**
     * Returns one path's script carrier from the snapshot.
     *
     * @param load load fixture
     * @param path computed key path
     * @return retained script source
     */
    @NotNull
    private static ScriptText script(@NotNull final ModelLoads.Load load, @NotNull final XiniPath path) {
        final ResolvedEntry entry = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key()).find(path);
        final XiniValue.Script value = (XiniValue.Script) entry.value();
        return value.script();
    }

    /**
     * Returns complete model diagnostics after demanding the snapshot.
     *
     * @param load load fixture
     * @return diagnostics in execution order
     */
    @NotNull
    private static List<Diagnostic> diagnostics(@NotNull final ModelLoads.Load load) {
        return load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
    }
}
