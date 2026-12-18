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

package de.splatgames.aether.xini.model.internal.modifier;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.internal.merge.ModelQueries;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies graph-wide protection scanning, local exclusion, and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProtectionScanTest {

    @Test
    @DisplayName("a single document keeps the load-wide protection query empty")
    void singleDocumentIsEmpty() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\nsecret k = 1\n");

        assertThat(load.evaluator().get(ModelQueries.PROTECTION, load.key())).isSameAs(LoadProtection.empty());
    }

    @Test
    @DisplayName("INI does not contribute protection and unsupported XINI makes masks incomplete")
    void ineligibleDocumentsDoNotContributeProtection() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'legacy.ini'\n#include 'future.xini'\n",
                "legacy.ini", "secret k = 1\n",
                "future.xini", "#xini 9\nsecret k = 2\n"), "input.xini", options -> options);
        final LoadProtection protection = load.evaluator().get(ModelQueries.PROTECTION, load.key());

        assertThat(protection.isEmpty()).isTrue();
        assertThat(protection.masksComplete()).isFalse();
    }

    @Test
    @DisplayName("local definitions and locally covered headers do not cross file boundaries")
    void localContributionsAreExcludedBothWays() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\nsecret [s]\nx = 2\nk = 2\n",
                "base.xini", "#xini 1\nlocal secret k = 1\n[s]\nlocal x = 1\n"),
                "input.xini", options -> options);
        final LoadProtection protection = load.evaluator().get(ModelQueries.PROTECTION, load.key());
        final FileEntries base = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), ResourceId.parse("mem:/base.xini")));

        assertAll(
                () -> assertThat(protection.at(XiniPath.of("k")).contains(XiniModifier.SECRET)).isFalse(),
                () -> assertThat(base.find(XiniPath.of("s", "x"))).singleElement()
                        .satisfies(declaration -> assertThat(declaration.isSecret()).isFalse()),
                () -> assertThat(protection.coveringSection(XiniPath.of("s"))
                        .contains(XiniModifier.SECRET)).isTrue());
    }

    @Test
    @DisplayName("a frontend limit in one XINI document makes every file mask incomplete")
    void frontendLimitMakesEveryFileMaskIncomplete() {
        final String base = "#xini 1\n" + "k = 0\n".repeat(200) + "secret [db]\nseed = 0\n";
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\n[db]\npassword = \"s3\\qcr\"\n",
                "base.xini", base), "input.xini", options -> options.withSyntaxLimits(
                options.syntaxLimits().withMaxTokens(300)));
        final var graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());

        assertThat(graph.documents()).allSatisfy(document -> assertThat(load.evaluator().get(
                XiniModelQueries.FILE_ENTRIES, new FileKey(load.key(), document.image().resource()))
                .maskedRangesComplete()).isFalse());
    }

    @Test
    @DisplayName("an unsupported XINI document makes every file mask incomplete")
    void unsupportedVersionMakesEveryFileMaskIncomplete() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\n[db]\npassword = \"s3\\qcr\"\n",
                "base.xini", "#xini 9\nsecret [db]\nseed = 0\n"), "input.xini", options -> options);
        final var graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());

        assertThat(graph.documents()).allSatisfy(document -> assertThat(load.evaluator().get(
                XiniModelQueries.FILE_ENTRIES, new FileKey(load.key(), document.image().resource()))
                .maskedRangesComplete()).isFalse());
    }

    @Test
    @DisplayName("protection scanning polls cancellation after the graph has been built")
    void cancellationStopsTheScan() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\nsecret root = 1\n",
                "base.xini", "#xini 1\nsecret [base]\nvalue = 1\n"), "input.xini", options -> options);
        final AtomicBoolean armed = new AtomicBoolean();
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> armed.get() && polls.incrementAndGet() > 3;
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load.key(), load.options())
                .cancellation(cancellation)
                .build();
        evaluator.get(XiniModelQueries.SOURCE_GRAPH, load.key());
        armed.set(true);

        assertThatThrownBy(() -> evaluator.get(ModelQueries.PROTECTION, load.key()))
                .isInstanceOf(CancelledException.class);
        assertThat(polls.get()).isGreaterThan(3);
    }
}
