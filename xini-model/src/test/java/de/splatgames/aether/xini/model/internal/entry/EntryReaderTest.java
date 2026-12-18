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
package de.splatgames.aether.xini.model.internal.entry;

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies lossless entry extraction from typed syntax views.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EntryReaderTest {
    @Test
    @DisplayName("XINI dotted paths charge one step per section and entry")
    void xiniDottedPathsPreserveWalkAccounting() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "[a.b]\nc.d = 1\n");
        final FileEntries entries = entries(load);

        assertAll(
                () -> assertThat(entries.steps()).isEqualTo(2),
                () -> assertThat(entries.paths()).containsExactly(XiniPath.of("a", "b", "c", "d")),
                () -> assertThat(entries.sections()).extracting(section -> section.path())
                        .containsExactly(XiniPath.of("a", "b")));
    }

    @Test
    @DisplayName("XINI headers and body directives define no model keys")
    void xiniHeadersAndBodyDirectivesDefineNoModelKeys() {
        final ModelLoads.Load withoutHeader = ModelLoads.load("app.xini", "root = 1\n[server]\nport = 2\n");
        final ModelLoads.Load withHeader = ModelLoads.load("app.xini", """
                #xini 1
                #module a.b
                #define port 8080
                root = 1
                [server]
                #warning "notice"
                port = 2
                """);
        final FileEntries baseline = entries(withoutHeader);
        final FileEntries entries = entries(withHeader);

        assertAll(
                () -> assertThat(entries.paths()).containsExactlyElementsOf(baseline.paths()),
                () -> assertThat(entries.paths()).containsExactly(XiniPath.of("root"), XiniPath.of("server", "port")),
                () -> assertThat(entries.sections()).extracting(section -> section.path())
                        .containsExactly(XiniPath.of("server")),
                () -> assertThat(entries.steps()).isEqualTo(baseline.steps()));
    }

    @Test
    @DisplayName("entry extraction preserves profile text and no-value declarations")
    void preservesTextAndNoValue() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "[s]\na = \"x\"\nflag\n");
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));
        final Declaration value = entries.find(XiniPath.of("s", "a")).getFirst();
        final Declaration flag = entries.find(XiniPath.of("s", "flag")).getFirst();
        assertAll(
                () -> assertThat(entries.steps()).isEqualTo(3),
                () -> assertThat(((XiniValue.Text) value.value()).value()).isEqualTo("x"),
                () -> assertThat(((XiniValue.Text) value.value()).sourceText()).isEqualTo("\"x\""),
                () -> assertThat(flag.value()).isNull(),
                () -> assertThat(flag.valueSpan()).isNull(),
                () -> assertThat(value.line()).isEqualTo(2),
                () -> assertThat(value.column()).isEqualTo(1));
    }

    @Test
    @DisplayName("quote stripping follows the selected INI profile")
    void quoteStrippingFollowsProfile() {
        final ModelLoads.Load reference = ModelLoads.load("app.ini",
                "a = \"x\" \"y\"\nq = \"\ne = \"\"\nmsg = \"unterminated\n");
        final FileEntries entries = reference.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(reference.key(), reference.key().root()));
        final ModelLoads.Load configParser = ModelLoads.load("app.ini", "title = \"x\"\n",
                options -> options.withProfile(XiniProfile.CONFIGPARSER));
        final FileEntries configEntries = configParser.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(configParser.key(), configParser.key().root()));
        assertAll(
                () -> assertThat(text(entries, "a")).isEqualTo("x\" \"y"),
                () -> assertThat(text(entries, "q")).isEqualTo("\""),
                () -> assertThat(text(entries, "e")).isEmpty(),
                () -> assertThat(text(entries, "msg")).isEqualTo("\"unterminated"),
                () -> assertThat(text(configEntries, "title")).isEqualTo("\"x\""));
    }

    @Test
    @DisplayName("root sections, repeated sections and normalized names retain mapping semantics")
    void sectionAndNameSemantics() {
        final ModelLoads.Load load = ModelLoads.load("app.ini",
                "a=1\n[]\na=2\n[s]\nx=1\n[t]\ny=1\n[s]\nx=2\n[café]\nk=1\n[café]\nk=2\n");
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));
        assertAll(
                () -> assertThat(entries.find(XiniPath.of("a"))).hasSize(2),
                () -> assertThat(entries.find(XiniPath.of("s", "x"))).hasSize(2),
                () -> assertThat(entries.find(XiniPath.of("t", "y"))).hasSize(1),
                () -> assertThat(entries.find(XiniPath.of("café", "k"))).hasSize(2));
    }

    @Test
    @DisplayName("a key without a delimiter differs from an empty value")
    void distinguishesNoValueFromEmptyValue() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "key\nempty =\n");
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));
        final Declaration noValue = entries.find(XiniPath.of("key")).getFirst();
        final Declaration emptyValue = entries.find(XiniPath.of("empty")).getFirst();

        assertAll(
                () -> assertThat(noValue.value()).isNull(),
                () -> assertThat(emptyValue.value()).isInstanceOf(XiniValue.Text.class),
                () -> assertThat(((XiniValue.Text) emptyValue.value()).value()).isEmpty(),
                () -> assertThat(noValue).isNotEqualTo(emptyValue));
    }

    @Test
    @DisplayName("a root key and an equally named section retain separate paths")
    void rootKeyAndSectionAreSeparatePaths() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "x=1\n[x]\nk=2\n");
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));

        assertThat(entries.paths()).containsExactly(XiniPath.of("x"), XiniPath.of("x", "k"));
    }

    @Test
    @DisplayName("empty and malformed entries consume their walk steps without declarations")
    void invalidAndRecoveredEntriesAreCharged() {
        final ModelLoads.Load emptyKey = ModelLoads.load("app.ini", "= x\na=1\n");
        final ModelLoads.Load recovered = ModelLoads.load("app.ini", "[\n");
        final FileEntries emptyKeyEntries = emptyKey.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(emptyKey.key(), emptyKey.key().root()));
        final FileEntries recoveredEntries = recovered.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(recovered.key(), recovered.key().root()));

        assertAll(
                () -> assertThat(emptyKeyEntries.steps()).isEqualTo(2),
                () -> assertThat(emptyKeyEntries.paths()).containsExactly(XiniPath.of("a")),
                () -> assertThat(recoveredEntries.paths()).isEmpty());
    }

    @Test
    @DisplayName("empty comment-only and byte-order-mark-only files have no declarations")
    void emptyFilesHaveNoDeclarations() {
        final ModelLoads.Load empty = ModelLoads.load("app.ini", "");
        final ModelLoads.Load comments = ModelLoads.load("app.ini", "; comment\n# comment\n");
        final ModelLoads.Load mark = ModelLoads.load("app.ini", "﻿");

        assertAll(
                () -> assertThat(entries(empty).size()).isZero(),
                () -> assertThat(entries(comments).size()).isZero(),
                () -> assertThat(entries(mark).size()).isZero());
    }

    @Test
    @DisplayName("line endings and Unicode columns retain source positions")
    void lineEndingsAndColumnsRemainAccurate() {
        final ModelLoads.Load lines = ModelLoads.load("app.ini", "\t  key=1\r\nx=😀😀\rnext=2\n");
        final FileEntries entries = entries(lines);

        assertAll(
                () -> assertThat(entries.find(XiniPath.of("key")).getFirst().column()).isEqualTo(4),
                () -> assertThat(entries.find(XiniPath.of("next")).getFirst().line()).isEqualTo(3),
                () -> assertThat(entries.steps()).isEqualTo(3));
    }

    @Test
    @DisplayName("path-depth rejections skip the entry and report their configured limit")
    void pathDepthRejectionsAreReported() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "root=1\n[s]\nk=2\n",
                options -> options.withSyntaxLimits(options.syntaxLimits().withMaxPathDepth(1)));
        final FileEntries entries = entries(load);
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(entries.paths()).containsExactly(XiniPath.of("root")),
                () -> assertThat(entries.steps()).isEqualTo(3),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.message().toPlainString())
                        .contains("`mem:/app.ini` exceeds the limit of 1 path segments"),
                () -> assertThat(diagnostics.getFirst().notes())
                        .extracting(note -> note.message().toPlainString())
                        .contains("raise the limit with `SyntaxLimits.withMaxPathDepth(int)`"));
    }

    @Test
    @DisplayName("unpaired surrogates in XINI header and key paths report their UTF-16 and byte offsets")
    void surrogateLoadReportsXiniPathOffsets() {
        final ModelLoads.Load key = surrogateLoad("app.xini", "\"a\uD800b\" = 1\n");
        final ModelLoads.Load header = surrogateLoad("app.xini", "[\"a\uD800b\"]\nk = 1\n");
        final var keyDiagnostic = diagnostics(key).getLast();
        final var headerDiagnostic = diagnostics(header).getLast();

        assertAll(
                () -> assertThat(keyDiagnostic.code().id()).isEqualTo("XINI0010"),
                () -> assertThat(keyDiagnostic.message().toPlainString()).isEqualTo("malformed UTF-16 input at byte 4"),
                () -> assertThat(keyDiagnostic.labels().getFirst().span().range().start()).isEqualTo(2),
                () -> assertThat(keyDiagnostic.labels().getFirst().span().range().end()).isEqualTo(3),
                () -> assertThat(headerDiagnostic.code().id()).isEqualTo("XINI0010"),
                () -> assertThat(headerDiagnostic.message().toPlainString())
                        .isEqualTo("malformed UTF-16 input at byte 6"),
                () -> assertThat(headerDiagnostic.labels().getFirst().span().range().start()).isEqualTo(3),
                () -> assertThat(headerDiagnostic.labels().getFirst().span().range().end()).isEqualTo(4));
    }

    @Test
    @DisplayName("unpaired surrogates in computed values are rejected in every source-retention mode")
    void computedValueSurrogateIsRejectedInEveryMode() {
        final String source = "#xini 1\n#scripts text\nq = ${ \"a\uD800b\" }\n";
        final ModelLoads.Load denied = surrogateLoad("app.xini", source, ScriptMode.DENY);
        final ModelLoads.Load text = surrogateLoad("app.xini", source, ScriptMode.TEXT);

        assertAll(
                () -> assertThat(entries(denied).paths()).isEmpty(),
                () -> assertThat(entries(text).paths()).isEmpty(),
                () -> assertThat(diagnostics(denied)).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI0010"),
                () -> assertThat(diagnostics(text)).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI0010"));
    }

    @Test
    @DisplayName("unpaired surrogates in names and values are diagnosed without constructing entries")
    void skipsUnpairedSurrogates() {
        final ModelLoads.Load key = surrogateLoad("key\uD800=1\n");
        final ModelLoads.Load value = surrogateLoad("key=value\uD800\n");
        final ModelLoads.Load section = surrogateLoad("[section\uD800]\nkey=1\n");

        assertAll(
                () -> assertThat(key.evaluator().get(XiniModelQueries.SNAPSHOT, key.key()).entries()).isEmpty(),
                () -> assertThat(value.evaluator().get(XiniModelQueries.SNAPSHOT, value.key()).entries()).isEmpty(),
                () -> assertThat(section.evaluator().get(XiniModelQueries.SNAPSHOT, section.key()).entries()).isEmpty(),
                () -> assertThat(key.evaluator().accumulated(
                        XiniModelQueries.MODEL_CHECK, key.key(), Accumulator.DIAGNOSTICS))
                        .extracting(diagnostic -> diagnostic.code().id()).contains("XINI0010"),
                () -> assertThat(value.evaluator().accumulated(
                        XiniModelQueries.MODEL_CHECK, value.key(), Accumulator.DIAGNOSTICS))
                        .extracting(diagnostic -> diagnostic.code().id()).contains("XINI0010"),
                () -> assertThat(section.evaluator().accumulated(
                        XiniModelQueries.MODEL_CHECK, section.key(), Accumulator.DIAGNOSTICS))
                        .extracting(diagnostic -> diagnostic.code().id()).contains("XINI0010"));
    }

    @Test
    @DisplayName("conditional sections preserve source order, activity, and opener section restoration")
    void conditionalSectionsPreserveEntryFacts() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #define T
                [a]
                #if T
                x = 1
                [b]
                y = 1
                #else
                z = 1
                #endif
                after = 2
                """);
        final FileEntries entries = entries(load);

        assertAll(
                () -> assertThat(entries.declarations()).extracting(Declaration::path).containsExactly(
                        XiniPath.of("a", "x"), XiniPath.of("b", "y"), XiniPath.of("a", "after")),
                () -> assertThat(entries.declarations()).extracting(Declaration::ordinal).containsExactly(0, 1, 2),
                () -> assertThat(entries.isConditional(entries.declarations().get(0))).isTrue(),
                () -> assertThat(entries.isConditional(entries.declarations().get(1))).isTrue(),
                () -> assertThat(entries.isConditional(entries.declarations().get(2))).isFalse(),
                () -> assertThat(entries.inactive()).extracting(Declaration::path)
                        .containsExactly(XiniPath.of("a", "z")),
                () -> assertThat(entries.inactive()).extracting(Declaration::ordinal).containsExactly(0));
    }

    @Test
    @DisplayName("active and inactive duplicate participants receive their distinct diagnostics")
    void duplicatesRespectMutuallyExclusiveBranches() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #define PROFILE "prod"
                #if PROFILE == "prod"
                workers = 8
                #else
                workers = 4
                #endif
                workers = 2
                """);
        final FileEntries entries = entries(load);
        final var diagnostics = diagnostics(load);

        assertAll(
                () -> assertThat(entries.find(XiniPath.of("workers"))).hasSize(2),
                () -> assertThat(entries.inactive()).hasSize(1),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI1716", "XINI1201"),
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1716"))
                        .singleElement().satisfies(diagnostic -> assertThat(diagnostic.labels()).hasSize(2)));
    }

    @Test
    @DisplayName("two duplicate declarations in one inactive branch produce one warning")
    void duplicateInsideInactiveBranchProducesOneWarning() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #if false
                x = 1
                x = 2
                #endif
                """);

        assertAll(
                () -> assertThat(entries(load).declarations()).isEmpty(),
                () -> assertThat(entries(load).inactive()).hasSize(2),
                () -> assertThat(diagnostics(load)).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI1716"));
    }

    @Test
    @DisplayName("inactive declarations consume ordinary load steps without entering active indexes")
    void inactiveDeclarationConsumesOneStep() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #if false
                hidden = 1
                #endif
                visible = 2
                """);
        final FileEntries entries = entries(load);

        assertAll(
                () -> assertThat(entries.steps()).isEqualTo(2),
                () -> assertThat(entries.paths()).containsExactly(XiniPath.of("visible")),
                () -> assertThat(entries.inactive()).extracting(Declaration::path)
                        .containsExactly(XiniPath.of("hidden")));
    }

    @Test
    @DisplayName("a repaired opener after a branch section change is not linted as reopened")
    void repairedSectionOpenerSuppressesOnlyItsReopeningLint() {
        final ModelLoads.Load repaired = ModelLoads.load("app.xini", """
                #xini 1
                [a]
                #if true
                [b]
                x = 1
                #endif
                [a]
                y = 2
                """);
        final ModelLoads.Load ordinary = ModelLoads.load("app.xini", """
                #xini 1
                [a]
                x = 1
                [a]
                y = 2
                """);

        assertAll(
                () -> assertThat(diagnostics(repaired)).extracting(diagnostic -> diagnostic.code().id())
                        .doesNotContain("XINI1203"),
                () -> assertThat(diagnostics(ordinary)).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI1203"));
    }

    @Test
    @DisplayName("quadratic inactive duplicate candidates stop at the finite load-step budget")
    void inactiveDuplicateCheckIsCharged() {
        final StringBuilder source = new StringBuilder("#xini 1\n#if false\nx = 0\n");
        for (int index = 1; index < 20; index++) {
            source.append("#elif false\nx = ").append(index).append('\n');
        }
        source.append("#endif\n");
        final ModelLoads.Load load = ModelLoads.load("app.xini", source.toString(),
                options -> options.withLimits(options.limits().withMaxLoadSteps(60)));

        assertAll(
                () -> assertThat(entries(load).isTruncated()).isTrue(),
                () -> assertThat(diagnostics(load)).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI0040"));
    }

    /**
     * Supplies decoded host text without a lossy UTF-8 encoding pass.
     *
     * @param text text containing a malformed UTF-16 unit
     * @return load with the text seeded as a file image
     */
    @NotNull
    private static ModelLoads.Load surrogateLoad(@NotNull final String text) {
        return surrogateLoad("app.ini", text);
    }

    /**
     * Supplies decoded host text for a named file without a lossy UTF-8 encoding pass.
     *
     * @param name root file name
     * @param text text containing a malformed UTF-16 unit
     * @return load with the text seeded as a file image
     */
    @NotNull
    private static ModelLoads.Load surrogateLoad(@NotNull final String name, @NotNull final String text) {
        final ResourceId resource = ResourceId.parse("mem:/" + name);
        final XiniFileImage image = XiniFileImage.ofText(resource, OriginKind.HOST,
                new LoadResult.Loaded(SourceText.of("mem:/" + name, text), StandardCharsets.UTF_8, false));
        return ModelLoads.seeded(name, image, options -> options);
    }

    /**
     * Supplies decoded host text with one host script grant.
     *
     * @param name root file name
     * @param text text containing a malformed UTF-16 unit
     * @param fallback host script fallback
     * @return load with the text seeded as a file image
     */
    @NotNull
    private static ModelLoads.Load surrogateLoad(@NotNull final String name, @NotNull final String text,
                                                 @NotNull final ScriptMode fallback) {
        final ResourceId resource = ResourceId.parse("mem:/" + name);
        final XiniFileImage image = XiniFileImage.ofText(resource, OriginKind.HOST,
                new LoadResult.Loaded(SourceText.of("mem:/" + name, text), StandardCharsets.UTF_8, false));
        return ModelLoads.seeded(name, image,
                options -> options.withScriptCeiling(ScriptCeiling.of(fallback)));
    }

    /**
     * Accumulates model diagnostics from one load.
     *
     * @param load prepared query load
     * @return diagnostics in reported order
     */
    @NotNull
    private static java.util.List<de.splatgames.aether.nodes.diagnostic.Diagnostic> diagnostics(
            @NotNull final ModelLoads.Load load) {
        return load.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
    }

    /**
     * Demands the root entry result of one prepared load.
     *
     * @param load prepared query load
     * @return extracted root entries
     */
    @NotNull
    private static FileEntries entries(@NotNull final ModelLoads.Load load) {
        return load.evaluator().get(XiniModelQueries.FILE_ENTRIES, new FileKey(load.key(), load.key().root()));
    }

    /**
     * Returns the decoded text of one root declaration.
     *
     * @param entries extracted entries
     * @param key root key
     * @return decoded text
     */
    @NotNull
    private static String text(@NotNull final FileEntries entries, @NotNull final String key) {
        return ((XiniValue.Text) entries.find(XiniPath.of(key)).getFirst().value()).value();
    }
}
