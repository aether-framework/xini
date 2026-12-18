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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.EnvironmentValue;
import de.splatgames.aether.nodes.source.resource.ListingResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Fuzzes arbitrary bytes read as an {@code INI-1} file: the load runs and includes nothing, and an unchanged save
 * writes the input bytes or refuses to write.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class Ini1SaveFuzzTest {

    /**
     * Maximum consumed fuzzer bytes.
     */
    private static final int MAX_INPUT_BYTES = 4_096;

    /**
     * Root name whose extension selects the INI level.
     */
    @NotNull
    private static final String ROOT = "input.ini";

    /**
     * Load options of the guarded load and of the classified load alike: profile {@code INI-1} at the forced INI level.
     */
    @NotNull
    private static final UnaryOperator<XiniLoadOptions> INI_LEVEL =
            options -> options.withProfile(XiniProfile.INI_1).withForcedLevel(XiniLevel.INI);

    /**
     * Committed seed names, at most 24, replayed on every build.
     */
    @NotNull
    private static final List<String> SEEDS = List.of(
            "backslashes", "blanks-trimmed", "directive-lookalikes", "empty-values", "example-crlf",
            "example-lone-cr", "example-no-final-terminator", "first-equals", "header-forms", "malformed-overlong",
            "marker-on-line-one",
            "max-size", "mixed", "quotes", "root-section", "trailing-empty-section", "two-at-end",
            "unicode-separators", "utf16le-mark-crlf", "utf16le-odd-length", "utf32be-mark", "utf8-mark",
            "valueless-then-valued", "xini-forms-are-data");

    @FuzzTest
    @DisplayName("arbitrary bytes at INI level have no effect beyond the root and never save differently")
    void loadAndSave(@NotNull final byte[] data) {
        final byte[] bounded = Arrays.copyOf(data, Math.min(data.length, MAX_INPUT_BYTES));
        final UnchangedSave.Outcome outcome = outcome(bounded);
        if (outcome.kind() == UnchangedSave.Kind.DIFFERENT) {
            throw new AssertionError("an unchanged save writes other bytes"
                    + (outcome.code() == null ? "" : ", root plan error " + outcome.code()) + ": "
                    + Arrays.toString(bounded));
        }
    }

    @Test
    @DisplayName("the committed seeds are at most 24, each at most 4,096 bytes, and the largest is exactly the cap")
    void seedsAreBounded() throws IOException {
        assertThat(SEEDS).hasSizeLessThanOrEqualTo(24).doesNotHaveDuplicates();
        int largest = 0;
        for (final String seed : SEEDS) {
            final int length = seed(seed).length;
            assertThat(length).as(seed).isLessThanOrEqualTo(MAX_INPUT_BYTES);
            largest = Math.max(largest, length);
        }
        assertThat(largest).isEqualTo(4_096);
    }

    @Test
    @DisplayName("seeds reach the plan: readable seeds save unchanged and malformed seeds are not loaded")
    void seedsReachThePlan() throws IOException {
        assertThat(outcome(seed("example-crlf")).kind()).isEqualTo(UnchangedSave.Kind.EQUAL);
        assertThat(outcome(seed("utf16le-mark-crlf")).kind()).isEqualTo(UnchangedSave.Kind.EQUAL);
        assertThat(outcome(seed("max-size")).kind()).isEqualTo(UnchangedSave.Kind.EQUAL);
        assertThat(outcome(seed("xini-forms-are-data")).kind()).isEqualTo(UnchangedSave.Kind.EQUAL);
        assertThat(outcome(seed("marker-on-line-one")).kind()).isEqualTo(UnchangedSave.Kind.EQUAL);
        assertThat(outcome(seed("malformed-overlong")).kind()).isEqualTo(UnchangedSave.Kind.NOT_LOADED);
        assertThat(outcome(seed("utf16le-odd-length")).kind()).isEqualTo(UnchangedSave.Kind.NOT_LOADED);
    }

    @Test
    @DisplayName("the options of the classified save are the INI level: the marker seed has effects without it")
    void classifiedSaveIsAtIniLevel() throws IOException {
        final byte[] marker = seed("marker-on-line-one");
        assertThat(EffectsRecorder.record(Map.of(ROOT, marker), ROOT, UnaryOperator.identity(),
                options -> options.withProfile(XiniProfile.INI_1)).effects()).isNotEmpty();
        assertThat(EffectsRecorder.record(Map.of(ROOT, marker), ROOT, UnaryOperator.identity(), INI_LEVEL)
                .effects()).isEmpty();
        assertThat(outcome(marker).kind()).isEqualTo(UnchangedSave.Kind.EQUAL);
    }

    @Test
    @DisplayName("a request other than the root fails the target")
    void foreignRequestFails() {
        final RootOnlyResolver resolver = new RootOnlyResolver(XiniResolvers.memory(Map.of(ROOT, new byte[0]),
                XiniResolvers.decoder(StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING)));
        resolver.resolve(ROOT, null);
        assertThat(resolver.requests()).containsExactly(ROOT);
        assertThatThrownBy(() -> resolver.resolve("other.ini", null))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("other.ini");
    }

    /**
     * Loads bytes at a forced INI level through a resolver that refuses every foreign request, records the effects
     * of that load, then classifies the save.
     *
     * <p>The level is forced because a {@code #xini} marker on line 1 makes even an {@code .ini} file a XINI file,
     * which the guarantee does not cover. The effects must be empty: no syntax outside the INI kinds, no script value,
     * no script or runtime query. The save is classified on a second, unwrapped load with ordinary level detection:
     * the model treats a file read through any resolver other than its own in-memory one as a host resource, which a
     * save never writes.
     *
     * @param bytes bounded input bytes
     * @return outcome of the unchanged save
     * @throws AssertionError if the load requests anything but the root or has any other effect
     */
    @NotNull
    private static UnchangedSave.Outcome outcome(@NotNull final byte[] bytes) {
        final EffectsRecorder.Recording guarded = EffectsRecorder.record(Map.of(ROOT, bytes), ROOT,
                RootOnlyResolver::new,
                INI_LEVEL);
        if (!guarded.effects().isEmpty()) {
            throw new AssertionError("an INI-level load had effects " + guarded.effects() + ": "
                    + Arrays.toString(bytes));
        }
        return UnchangedSave.classify(bytes, ROOT, INI_LEVEL);
    }

    /**
     * Reads one committed seed.
     *
     * @param name seed file name
     * @return seed bytes
     * @throws IOException if the seed is missing or cannot be read
     */
    private static byte @NotNull [] seed(@NotNull final String name) throws IOException {
        try (InputStream input = Ini1SaveFuzzTest.class.getResourceAsStream(
                "Ini1SaveFuzzTestInputs/loadAndSave/" + name)) {
            if (input == null) {
                throw new IOException("missing fuzz seed " + name);
            }
            return input.readAllBytes();
        }
    }

    /**
     * Delegates to an in-memory resolver and fails on every request other than the root.
     *
     * <p>An {@code INI-1} file includes nothing, so any second request is a defect. The resolver is used on one
     * thread by one load.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RootOnlyResolver implements ResourceResolver {

        /**
         * Resolver that answers the root.
         */
        @NotNull
        private final ResourceResolver delegate;

        /**
         * Requests seen in arrival order.
         */
        @NotNull
        private final List<String> requests = new ArrayList<>();

        /**
         * Wraps a resolver.
         *
         * @param delegate resolver that answers the root
         * @throws NullPointerException if {@code delegate} is {@code null}
         */
        RootOnlyResolver(@NotNull final ResourceResolver delegate) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
        }

        /**
         * Resolves the root through the delegate and fails on any other request.
         *
         * @param request request spelling
         * @param base containing resource, or {@code null}
         * @return delegate answer for the root
         * @throws AssertionError if {@code request} is not the root or has a base
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            this.requests.add(request);
            if (!request.equals(ROOT) || base != null) {
                throw new AssertionError("an INI-1 load requested '" + request + "' from " + base);
            }
            return this.delegate.resolve(request, base);
        }

        /**
         * Delegates one load.
         *
         * @param resource resolved identity
         * @param cancellation cooperative token
         * @return delegate load result
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            return this.delegate.load(resource, cancellation);
        }

        /**
         * Fails: an {@code INI-1} load lists no directory.
         *
         * @param directory requested directory
         * @param cancellation cooperative token
         * @return never
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public ListingResult list(@NotNull final ResourceId directory, @NotNull final Cancellation cancellation) {
            throw new AssertionError("an INI-1 load listed " + directory);
        }

        /**
         * Fails: an {@code INI-1} load reads no environment variable.
         *
         * @param name requested variable name
         * @return never
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public EnvironmentValue environment(@NotNull final String name) {
            throw new AssertionError("an INI-1 load read the environment variable " + name);
        }

        /**
         * Returns the requests seen so far.
         *
         * @return requests in arrival order
         */
        @NotNull
        List<String> requests() {
            return List.copyOf(this.requests);
        }
    }
}
