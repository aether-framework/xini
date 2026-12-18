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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.entry.KeyProvenance;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes arbitrary root bytes through the complete model query graph.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniModelQueriesFuzzTest {

    @FuzzTest
    @SuppressWarnings("CheckReturnValue")
    void arbitraryBytesProduceAConsistentResult(@NotNull final byte[] bytes) {
        final byte[] bounded = bytes.length <= 4_096 ? bytes : java.util.Arrays.copyOf(bytes, 4_096);
        final Load load = load(bounded, XiniProfile.INI_1, null, 128, 4_096);
        assertThat(load.evaluator().get(XiniModelQueries.MODEL_CHECK, load.key())).isTrue();
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        assertThat(snapshot.size()).isLessThanOrEqualTo(128);
        if (snapshot.isLoaded()) {
            final var document = load.evaluator().get(XiniModelQueries.DOCUMENT,
                    new FileKey(load.key(), load.key().root()));
            assertThat(document.syntax().text()).isEqualTo(document.text());
        }
        snapshot.entries().forEach(entry -> {
            assertThat(entry.provenance()).isNotEmpty();
            assertThat(entry.provenance().stream().filter(KeyProvenance::isWinner)).hasSize(1);
        });
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
        assertThat(diagnostics).allSatisfy(diagnostic -> {
            assertThat(diagnostic.code()).isNotNull();
            assertThat(diagnostic.code().id()).startsWith("XINI");
        });
        final Load second = load(bounded, XiniProfile.INI_1, null, 128, 4_096);
        assertThat(second.evaluator().get(XiniModelQueries.SNAPSHOT, second.key())).isEqualTo(snapshot);
        assertThat(second.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, second.key(), Accumulator.DIAGNOSTICS)).isEqualTo(diagnostics);
    }

    @FuzzTest
    void profilesAndSmallLimitsRemainBounded(@NotNull final FuzzedDataProvider data) {
        final XiniProfile[] profiles = XiniProfile.values();
        final XiniProfile profile = profiles[data.consumeInt(0, profiles.length - 1)];
        final XiniLevel forced = data.consumeBoolean() ? XiniLevel.values()[data.consumeInt(0, 1)] : null;
        final int maxKeys = data.consumeInt(1, 32);
        final long maxSteps = data.consumeLong(1, 128);
        final byte[] bytes = data.consumeBytes(2_048);
        final Load load = load(bytes, profile, forced, maxKeys, maxSteps);
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        assertThat(snapshot.size()).isLessThanOrEqualTo(maxKeys);
        if (snapshot.isLoaded()) {
            final FileEntries entries = load.evaluator().get(
                    XiniModelQueries.FILE_ENTRIES, new FileKey(load.key(), load.key().root()));
            final var document = load.evaluator().get(XiniModelQueries.DOCUMENT,
                    new FileKey(load.key(), load.key().root()));
            assertThat(entries.steps()).isLessThanOrEqualTo(maxSteps);
            assertThat(document.syntax().text()).isEqualTo(document.text());
        }
    }

    /**
     * Builds one bounded arbitrary-byte load.
     *
     * @param bytes root bytes
     * @param profile profile
     * @param forced forced level, or {@code null}
     * @param maxKeys key limit
     * @param maxSteps step limit
     * @return query fixture
     */
    @NotNull
    private static Load load(@NotNull final byte[] bytes, @NotNull final XiniProfile profile,
                             @Nullable final XiniLevel forced, final int maxKeys, final long maxSteps) {
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8, 4_096);
        final ResourceResolver resolver = XiniResolvers.memory(Map.of("app.ini", bytes), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.ini", null);
        final LoadKey key = LoadKey.of(found.resource());
        final LoadLimits limits = LoadLimits.defaults().withMaxFileBytes(4_096)
                .withMaxKeys(maxKeys).withMaxLoadSteps(maxSteps);
        final XiniLoadOptions options = XiniLoadOptions.of(resources).withProfile(profile)
                .withForcedLevel(forced).withLimits(limits);
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options).build();
        return new Load(key, evaluator);
    }

    /**
     * Holds one fuzz evaluator and key.
     *
     * @param key load key
     * @param evaluator evaluator
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Load(@NotNull LoadKey key, @NotNull QueryEvaluator evaluator) {
    }
}
