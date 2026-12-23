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

package de.splatgames.aether.xini.model.query;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the end-to-end model query graph.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniModelQueriesTest {

    /**
     * Canonical reference-profile mapping fixture.
     */
    private static final String FIXTURE = "; settings\nname = demo\n[paths]\nhome = \"C:\\Users\\bob\"\n"
            + "tmp=C:\\temp\\\ntmp = D:\\temp\n[*.md]\nindent size = 2\nflag\n";

    @Test
    @DisplayName("an INI file resolves to its ordered mapping and provenance")
    void iniFileResolvesToItsMapping() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", FIXTURE);
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final ResolvedEntry home = snapshot.find(XiniPath.of("paths", "home"));
        final ResolvedEntry temporary = snapshot.find(XiniPath.of("paths", "tmp"));
        final ResolvedEntry flag = snapshot.find(XiniPath.of("*.md", "flag"));

        assertAll(
                () -> assertThat(snapshot.paths()).containsExactly(
                        XiniPath.of("name"), XiniPath.of("paths", "home"), XiniPath.of("paths", "tmp"),
                        XiniPath.of("*.md", "indent size"), XiniPath.of("*.md", "flag")),
                () -> assertThat(((XiniValue.Text) home.value()).value()).isEqualTo("C:\\Users\\bob"),
                () -> assertThat(((XiniValue.Text) home.value()).sourceText()).isEqualTo("\"C:\\Users\\bob\""),
                () -> assertThat(((XiniValue.Text) temporary.value()).value()).isEqualTo("D:\\temp"),
                () -> assertThat(temporary.provenance()).hasSize(2),
                () -> assertThat(temporary.winner().occurrence()).isEqualTo(1),
                () -> assertThat(flag.hasValue()).isFalse(),
                () -> assertThat(flag.origin().line()).isEqualTo(9),
                () -> assertThat(snapshot)
                        .hasToString("XiniResolvedSnapshot[mem:/app.ini, 5 keys, 2 sections]"));
    }

    @Test
    @DisplayName("snapshot query carries dotted XINI sections and keys")
    void dottedXiniPathsReachTheSnapshot() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "[server.http]\nport.tls = true\n");
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final FileEntries entries = load.evaluator().get(
                XiniModelQueries.FILE_ENTRIES, new FileKey(load.key(), load.key().root()));

        assertAll(
                () -> assertThat(entries.steps()).isEqualTo(2),
                () -> assertThat(snapshot.paths()).containsExactly(
                        XiniPath.of("server", "http", "port", "tls")),
                () -> assertThat(snapshot.sectionDeclarations()).extracting(section -> section.path())
                        .containsExactly(XiniPath.of("server", "http")),
                () -> assertThat(snapshot.childSections(XiniPath.of("server", "http")))
                        .containsExactly(XiniPath.of("server", "http", "port")));
    }

    @Test
    @DisplayName("model check accumulates syntax then model diagnostics")
    void modelCheckCollectsDiagnosticsInExecutionOrder() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", FIXTURE);

        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI0022", "XINI1202"),
                () -> assertThat(diagnostics.getFirst().anchorSpan().range().start()).isEqualTo(103),
                () -> assertThat(diagnostics.getFirst().anchorSpan().range().end()).isEqualTo(107),
                () -> assertThat(diagnostics.get(1).anchorSpan().range().start()).isEqualTo(66),
                () -> assertThat(diagnostics.get(1).anchorSpan().range().end()).isEqualTo(69),
                () -> assertThat(diagnostics.get(1).labels().get(1).span().range().start()).isEqualTo(53),
                () -> assertThat(diagnostics.get(1).labels().get(1).span().range().end()).isEqualTo(56),
                () -> assertThat(diagnostics.get(1).message().toPlainString())
                        .isEqualTo("key `tmp` is defined again; the last value is used"));
    }

    @Test
    @DisplayName("duplicate winner policy follows level and INI profile")
    void duplicateWinnerPolicy() {
        final ModelLoads.Load ini = ModelLoads.load("app.ini", "a=first\na=last\n");
        final ModelLoads.Load windows = ModelLoads.load("app.ini", "[]\na=first\na=last\n",
                options -> options.withProfile(de.splatgames.aether.xini.syntax.profile.XiniProfile.WINDOWS));
        final ModelLoads.Load xini = ModelLoads.load("app.xini", "a=first\na=last\n");
        final ResolvedEntry iniEntry = ini.evaluator().get(XiniModelQueries.SNAPSHOT, ini.key())
                .find(XiniPath.of("a"));
        final ResolvedEntry windowsEntry = windows.evaluator().get(XiniModelQueries.SNAPSHOT, windows.key())
                .find(XiniPath.of("a"));
        final var xiniDiagnostics = xini.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, xini.key(), Accumulator.DIAGNOSTICS);
        assertAll(
                () -> assertThat(((XiniValue.Text) iniEntry.value()).value()).isEqualTo("last"),
                () -> assertThat(((XiniValue.Text) windowsEntry.value()).value()).isEqualTo("first"),
                () -> assertThat(xiniDiagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI0005", "XINI1201"));
    }

    @Test
    @DisplayName("seeded text validates its claimed root and source-map unit length")
    void seededTextIsValidatedBeforeBuildingTheSourceMap() {
        final String text = "a=1\nb=2\nc=3\n";
        final XiniFileImage tooLong = XiniFileImage.ofBytes(ResourceId.parse("mem:/app.ini"), OriginKind.MEMORY,
                new byte[]{'a'}, new LoadResult.Loaded(SourceText.of("mem:/app.ini", text), StandardCharsets.UTF_8,
                false));
        final ModelLoads.Load oversized = ModelLoads.seeded("app.ini", tooLong,
                options -> options.withLimits(options.limits().withMaxFileBytes(4)));
        final XiniFileImage otherRoot = XiniFileImage.ofBytes(ResourceId.parse("mem:/other.ini"), OriginKind.MEMORY,
                new byte[]{'a'}, new LoadResult.Loaded(SourceText.of("mem:/other.ini", "a=1\n"),
                StandardCharsets.UTF_8, false));
        final ModelLoads.Load mismatched = ModelLoads.seeded("app.ini", otherRoot, options -> options);

        assertAll(
                () -> assertThat(oversized.evaluator().get(XiniModelQueries.SOURCE_GRAPH, oversized.key()).root())
                        .isNull(),
                () -> assertThat(oversized.evaluator().get(XiniModelQueries.SNAPSHOT, oversized.key()).isLoaded())
                        .isFalse(),
                () -> assertThat(mismatched.evaluator().get(XiniModelQueries.SOURCE_GRAPH, mismatched.key()).root())
                        .isNull(),
                () -> assertThat(mismatched.evaluator().get(XiniModelQueries.SOURCE_GRAPH, mismatched.key())
                        .rootResource()).isEqualTo(mismatched.key().root()));
    }

    @Test
    @DisplayName("entries omitted by a syntax limit truncate the snapshot")
    void syntaxLimitTruncatesSnapshot() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "r=1\n[s]\na=1\n",
                options -> options.withSyntaxLimits(options.syntaxLimits().withMaxPathDepth(1)));
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());

        assertAll(
                () -> assertThat(snapshot.paths()).containsExactly(XiniPath.of("r")),
                () -> assertThat(snapshot.isTruncated()).isTrue(),
                () -> assertThat(load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                        new FileKey(load.key(), load.key().root())).isTruncated()).isTrue());
    }

    @Test
    @DisplayName("a token-limited tree does not synthesize a partial no-value entry")
    void tokenLimitDoesNotCreateNoValueMapping() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "name = demo\na=1\nb=2\nc=3\nd=4\n",
                options -> options.withSyntaxLimits(options.syntaxLimits().withMaxTokens(4)));
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());

        assertAll(
                () -> assertThat(snapshot.isTruncated()).isTrue(),
                () -> assertThat(snapshot.entries()).isEmpty(),
                () -> assertThat(snapshot.find(XiniPath.of("name"))).isNull());
    }

    @Test
    @DisplayName("documents with different level detection are not equal")
    void detectionParticipatesInDocumentEquality() {
        final ModelLoads.Load detected = ModelLoads.load("app.xini", "a=1\n");
        final ModelLoads.Load forced = ModelLoads.load("app.xini", "a=1\n",
                options -> options.withForcedLevel(de.splatgames.aether.xini.syntax.XiniLevel.XINI));
        final var detectedDocument = detected.evaluator().get(XiniModelQueries.DOCUMENT,
                new FileKey(detected.key(), detected.key().root()));
        final var forcedDocument = forced.evaluator().get(XiniModelQueries.DOCUMENT,
                new FileKey(forced.key(), forced.key().root()));

        assertAll(
                () -> assertThat(detectedDocument.detection()).isNotEqualTo(forcedDocument.detection()),
                () -> assertThat(detectedDocument).isNotEqualTo(forcedDocument));
    }

    @Test
    @DisplayName("equal evaluators produce structurally equal query results")
    void equalInputsGiveEqualResults() {
        final ModelLoads.Load first = ModelLoads.load("app.ini", FIXTURE);
        final ModelLoads.Load second = ModelLoads.load("app.ini", FIXTURE);
        final FileKey firstFile = new FileKey(first.key(), first.key().root());
        final FileKey secondFile = new FileKey(second.key(), second.key().root());
        final KeyRef firstReference = new KeyRef(first.key(), XiniPath.of("paths", "tmp"));
        final KeyRef secondReference = new KeyRef(second.key(), XiniPath.of("paths", "tmp"));

        assertAll(
                () -> assertThat(first.evaluator().get(XiniModelQueries.SOURCE_GRAPH, first.key()))
                        .isEqualTo(second.evaluator().get(XiniModelQueries.SOURCE_GRAPH, second.key())),
                () -> assertThat(first.evaluator().get(XiniModelQueries.DOCUMENT, firstFile))
                        .isEqualTo(second.evaluator().get(XiniModelQueries.DOCUMENT, secondFile)),
                () -> assertThat(first.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, firstFile))
                        .isEqualTo(second.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, secondFile)),
                () -> assertThat(first.evaluator().get(XiniModelQueries.FILE_ENTRIES, firstFile))
                        .isEqualTo(second.evaluator().get(XiniModelQueries.FILE_ENTRIES, secondFile)),
                () -> assertThat(first.evaluator().get(XiniModelQueries.DECLARATION_CHAIN, firstReference))
                        .isEqualTo(second.evaluator().get(XiniModelQueries.DECLARATION_CHAIN, secondReference)),
                () -> assertThat(first.evaluator().get(XiniModelQueries.SNAPSHOT, first.key()))
                        .isEqualTo(second.evaluator().get(XiniModelQueries.SNAPSHOT, second.key())));
    }

    @Test
    @DisplayName("seeded file text bypasses an unavailable resolver")
    void seededFileTextBypassesTheResolver() {
        final ResourceId root = ResourceId.parse("mem:/app.ini");
        final XiniFileImage image = XiniFileImage.ofText(root, OriginKind.MEMORY,
                new LoadResult.Loaded(SourceText.of("mem:/app.ini", "a=1\n"), StandardCharsets.UTF_8, false));
        final LoadKey key = LoadKey.of(root);
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key,
                        XiniLoadOptions.of(XiniResolvers.snapshot(ResourceResolvers.denyAll())))
                .input(XiniModelQueries.FILE_TEXT, root, image)
                .build();

        assertThat(evaluator.get(XiniModelQueries.SNAPSHOT, key).find(XiniPath.of("a")).value().text())
                .isEqualTo("1");
    }

    @Test
    @DisplayName("missing load options remain an explicit query misuse")
    void missingOptionsIsMisuse() {
        final LoadKey key = LoadKey.of(ResourceId.parse("mem:/app.ini"));
        final QueryEvaluator evaluator = QueryEvaluator.builder().build();

        assertThatThrownBy(() -> evaluator.get(XiniModelQueries.SNAPSHOT, key))
                .isInstanceOf(QueryFailedException.class)
                .hasCauseInstanceOf(java.util.NoSuchElementException.class);
    }

    @Test
    @DisplayName("a cancelled load leaves the query boundary as cancellation")
    void cancelledLoadThrows() {
        final CancellationSource cancellation = CancellationSource.create();
        cancellation.cancel();
        final ModelLoads.Load load = ModelLoads.load("app.ini", "a=1\n");
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load.key(), load.options())
                .cancellation(cancellation.token())
                .build();

        assertThatThrownBy(() -> evaluator.get(XiniModelQueries.SNAPSHOT, load.key()))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("unknown paths have empty chains and unknown files have poison documents")
    void unknownPathsAndFilesUsePoisonResults() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "a=1\n");
        final KeyRef unknownPath = new KeyRef(load.key(), XiniPath.of("missing"));
        final ResourceId unknownResource = ResourceId.parse("mem:/missing.ini");
        final FileKey unknownFile = new FileKey(load.key(), unknownResource);

        assertAll(
                () -> assertThat(load.evaluator().get(XiniModelQueries.DECLARATION_CHAIN, unknownPath).isEmpty())
                        .isTrue(),
                () -> assertThat(load.evaluator().get(XiniModelQueries.DOCUMENT, unknownFile).image()).isNull(),
                () -> assertThat(load.evaluator().get(XiniModelQueries.DOCUMENT, unknownFile).text()).isEmpty());
    }

    @Test
    @DisplayName("three declarations report the later duplicates with their first-definition labels")
    void duplicateOccurrencesCarryFirstDefinitionLabels() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "a=1\na=2\na=3\n");
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI1202", "XINI1202"),
                () -> assertThat(diagnostics).allSatisfy(diagnostic -> {
                    assertThat(diagnostic.labels()).hasSize(2);
                    assertThat(diagnostic.labels().getFirst().isPrimary()).isTrue();
                    assertThat(diagnostic.labels().get(1).message().toPlainString()).isEqualTo("first defined here");
                }));
    }

    @Test
    @DisplayName("a directly demanded duplicate chain reports each later occurrence once")
    void directlyDemandedDuplicateChainReportsEachLaterOccurrenceOnce() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "a=1\na=2\na=3\n");
        final KeyRef reference = new KeyRef(load.key(), XiniPath.of("a"));

        load.evaluator().get(XiniModelQueries.DECLARATION_CHAIN, reference);
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.DECLARATION_CHAIN, reference, Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI1202", "XINI1202");
    }

    @Test
    @DisplayName("equal keys hit the same batch evaluator memo")
    void equalKeysHitTheMemo() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", FIXTURE);
        load.evaluator().get(XiniModelQueries.MODEL_CHECK, load.key());
        final long memoHits = load.evaluator().statistics().memoHits();

        load.evaluator().get(XiniModelQueries.SNAPSHOT, new LoadKey(load.key().root(), ""));
        load.evaluator().get(XiniModelQueries.DECLARATION_CHAIN,
                new KeyRef(new LoadKey(load.key().root(), ""), XiniPath.of("paths", "tmp")));

        assertAll(
                () -> assertThat(load.evaluator().statistics().executions()).isEqualTo(16),
                () -> assertThat(load.evaluator().statistics().memoHits()).isEqualTo(memoHits + 2));
    }
}
