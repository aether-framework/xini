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

package de.splatgames.aether.xini.model.internal.header;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.internal.merge.ModelQueries;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies quoted open-target resolution and immutable grant lookup.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GrantsTest {

    /**
     * XINI marker shared by fixtures.
     */
    private static final String MARKER = "#xini 1\n";

    @Test
    @DisplayName("a quoted target resolves relative to the granting file")
    void resolvesRelativeTarget() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'base.xini'\n",
                "base.xini", MARKER + "open('input.xini') value = ${ 1 }\n"),
                "input.xini", options -> options);
        final FileGrants grants = load.evaluator().get(ModelQueries.GRANTS,
                new FileKey(load.key(), ResourceId.parse("mem:/base.xini")));

        assertAll(
                () -> assertThat(grants.target("input.xini")).isEqualTo(ResourceId.parse("mem:/input.xini")),
                () -> assertThat(grants.target("missing.xini")).isNull(),
                () -> assertThat(grants.toString()).isEqualTo("FileGrants[1 target]"),
                () -> assertThat(grants).isEqualTo(FileGrants.of(Map.of(
                        "input.xini", ResourceId.parse("mem:/input.xini"))))
                        .hasSameHashCodeAs(FileGrants.of(Map.of(
                                "input.xini", ResourceId.parse("mem:/input.xini")))));
    }

    @Test
    @DisplayName("an empty target map reuses the shared empty grant set")
    void emptyTargetMapUsesSharedGrantSet() {
        assertThat(FileGrants.of(Map.of())).isSameAs(FileGrants.empty());
    }

    @Test
    @DisplayName("a missing quoted target warns at each distinct written site and grants nothing")
    void missingTargetWarnsPerSite() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER
                        + "open('missing.xini') first = ${ 1 }\nopen('./missing.xini') second = ${ 2 }\n"),
                "input.xini", options -> options);
        final FileGrants grants = load.evaluator().get(ModelQueries.GRANTS,
                new FileKey(load.key(), load.key().root()));
        final List<Diagnostic> diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(grants).isEqualTo(FileGrants.empty()),
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1605"))
                        .hasSize(2));
    }

    @Test
    @DisplayName("equivalent target spellings preserve text keys and share canonical identity")
    void equivalentSpellingsShareIdentity() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER
                        + "open('input.xini') first = ${ 1 }\nopen('./input.xini') second = ${ 2 }\n"),
                "input.xini", options -> options);
        final FileGrants grants = load.evaluator().get(ModelQueries.GRANTS,
                new FileKey(load.key(), load.key().root()));

        assertAll(
                () -> assertThat(grants.target("input.xini")).isEqualTo(load.key().root()),
                () -> assertThat(grants.target("./input.xini")).isEqualTo(load.key().root()),
                () -> assertThat(grants.toString()).isEqualTo("FileGrants[2 targets]"));
    }

    @Test
    @DisplayName("a denied target reuses the include-root diagnostic and grants nothing")
    void deniedTargetUsesIncludeDiagnostic() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "open('../../outside.xini') value = ${ 1 }\n"),
                "input.xini", options -> options);
        final FileGrants grants = load.evaluator().get(ModelQueries.GRANTS,
                new FileKey(load.key(), load.key().root()));

        assertAll(
                () -> assertThat(grants).isEqualTo(FileGrants.empty()),
                () -> assertThat(codes(load)).contains("XINI1404").doesNotContain("XINI1605"));
    }

    @Test
    @DisplayName("a non-portable accepted target keeps its portability warning")
    void nonPortableTargetWarns() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "open('conf\\target.xini') value = ${ 1 }\n"),
                "input.xini", options -> options);

        assertThat(codes(load)).contains("XINI1415");
    }

    @Test
    @DisplayName("an invalid quoted target reuses include validation and performs no grant")
    void invalidTargetUsesIncludeDiagnostic() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "open('../*.xini') value = ${ 1 }\n"),
                "input.xini", options -> options);
        final FileGrants grants = load.evaluator().get(ModelQueries.GRANTS,
                new FileKey(load.key(), load.key().root()));

        assertAll(
                () -> assertThat(grants).isEqualTo(FileGrants.empty()),
                () -> assertThat(codes(load)).contains("XINI1401").doesNotContain("XINI1605"));
    }

    @Test
    @DisplayName("quoted-target discovery polls cancellation while traversing many active declarations")
    void quotedTargetDiscoveryPollsCancellation() {
        final StringBuilder text = new StringBuilder(MARKER);
        for (int index = 0; index < 1_024; index++) {
            text.append("open(app.target) key").append(index).append(" = 1\n");
        }
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceSnapshot resources = XiniResolvers.snapshot(XiniResolvers.memory(
                Map.of("input.xini", text.toString().getBytes(StandardCharsets.UTF_8)), decoder));
        final ResourceId root = ((ResourceLookup.Found) resources.resolve("input.xini", null)).resource();
        final LoadKey key = LoadKey.of(root);
        final CountingCancellation cancellation = new CountingCancellation();
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .cancellation(cancellation)
                .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
                .build();
        final FileKey file = new FileKey(key, root);
        final FileEntries entries = evaluator.get(XiniModelQueries.FILE_ENTRIES, file);
        final QueryDef<String, Boolean> scan = QueryDef.of("test.grants.quotedTargetScan",
                (context, ignored) -> GrantsReader.hasQuotedTarget(context, entries));

        cancellation.arm();

        assertThatThrownBy(() -> evaluator.get(scan, "scan"))
                .isInstanceOf(CancelledException.class);
    }

    /**
     * Returns complete load diagnostic identifiers.
     *
     * @param load load fixture
     * @return identifiers in report order
     */
    @NotNull
    private static List<String> codes(@NotNull final ModelLoads.Load load) {
        return load.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS)
                .stream().map(diagnostic -> diagnostic.code().id()).toList();
    }

    /**
     * Defers cancellation until target scanning has started.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingCancellation implements Cancellation {

        /**
         * Enables cancellation checks after fixture parsing has completed.
         */
        @NotNull
        private final AtomicBoolean armed = new AtomicBoolean();
        /**
         * Counts explicit polling calls after arming.
         */
        @NotNull
        private final AtomicInteger checks = new AtomicInteger();

        /**
         * Enables the next bounded scan to observe cancellation.
         */
        void arm() {
            this.armed.set(true);
        }

        /**
         * Remains false so post-provider evaluator checks cannot replace an explicit polling check.
         *
         * @return always {@code false}
         */
        @Override
        public boolean isCancelled() {
            return false;
        }

        /**
         * Aborts on the second explicit poll after arming.
         *
         * @throws CancelledException when target scanning reaches its bounded poll
         */
        @Override
        public void checkCancelled() {
            if (this.armed.get() && this.checks.incrementAndGet() >= 2) {
                throw CancelledException.shared();
            }
        }
    }
}
