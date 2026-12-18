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

import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourcePolicy;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises the file-system root jail over deterministic combinations of hostile path tokens.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IncludeJailPropertyTest {

    /**
     * Fixed number of generated include requests.
     */
    private static final int ITERATIONS = 2_000;

    /**
     * Fixed random seed for reproducible request order.
     */
    private static final long SEED = 0xC5F5L;

    @Test
    @DisplayName("generated requests never read outside the granted root")
    void requestsStayInsideRoot(@NotNull @TempDir final Path temporary) throws IOException {
        final Path root = Files.createDirectories(temporary.resolve("root")).toRealPath();
        final Path outside = Files.createDirectories(temporary.resolve("outside")).toRealPath();
        final Path app = root.resolve("app.xini");
        Files.writeString(root.resolve("b.xini"), "#xini 1\ninside = 1\n", StandardCharsets.UTF_8);
        Files.writeString(outside.resolve("secret.xini"), "#xini 1\nleak = 1\n", StandardCharsets.UTF_8);
        final List<String> tokens = List.of(
                "a", "b.xini", ".", "..", "/", "\\", "C:", "//", "~", "nul", "secret.xini",
                root.toString(), outside.toString());
        final ResourcePolicy policy = ResourcePolicy.builder()
                .allowRoot(root)
                .loader(XiniResolvers.decoder(StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes()))
                .build();
        final Random random = new Random(SEED);

        assertJailed(app, root, policy, outside.resolve("secret.xini").toString());
        for (int iteration = 0; iteration < ITERATIONS; iteration++) {
            final int count = random.nextInt(1, 9);
            final StringBuilder requestBuilder = new StringBuilder();
            for (int token = 0; token < count; token++) {
                requestBuilder.append(tokens.get(random.nextInt(tokens.size())));
            }
            final String request = requestBuilder.toString();
            if (request.indexOf('\'') >= 0) {
                continue;
            }
            assertJailed(app, root, policy, request);
        }
    }

    /**
     * Loads one include request and verifies that it cannot disclose the sibling fixture.
     *
     * @param app root configuration path
     * @param root real granted root
     * @param policy file-system resource policy rooted at {@code root}
     * @param request include request to exercise
     * @throws IOException if the temporary root cannot be rewritten
     */
    private static void assertJailed(@NotNull final Path app, @NotNull final Path root,
                                     @NotNull final ResourcePolicy policy, @NotNull final String request)
            throws IOException {
        Files.writeString(app, "#xini 1\n#include '" + request + "'\n", StandardCharsets.UTF_8);
        final RecordingResolver resolver = new RecordingResolver(XiniResolvers.fileSystem(policy));
        final XiniResolvedSnapshot snapshot = load(app, resolver);

        assertThat(outside(resolver.found(), root)).as("found outside root for request <%s>", request).isEmpty();
        assertThat(outside(resolver.loaded(), root)).as("loaded outside root for request <%s>", request).isEmpty();
        assertThat(snapshot.entries()).as("leaked entry for request <%s>", request)
                .extracting(entry -> entry.path().toString())
                .doesNotContain("leak");
    }

    /**
     * Loads one root through a recording resolver and returns the resolved snapshot.
     *
     * @param app root configuration path
     * @param resolver recording file resolver
     * @return resolved snapshot, including an empty snapshot on malformed input
     * @throws AssertionError if the root fixture cannot be resolved
     */
    @NotNull
    private static XiniResolvedSnapshot load(@NotNull final Path app, @NotNull final RecordingResolver resolver) {
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup lookup = resources.resolve(app.toString(), null);
        if (!(lookup instanceof ResourceLookup.Found found)) {
            throw new AssertionError("property root not found: " + lookup);
        }
        final LoadKey key = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
                .build();
        evaluator.get(XiniModelQueries.MODEL_CHECK, key);
        return evaluator.get(XiniModelQueries.SNAPSHOT, key);
    }

    /**
     * Selects recorded file identities that fall outside one normalized root.
     *
     * @param resources recorded identities
     * @param root real granted root
     * @return outside identities
     */
    @NotNull
    private static List<ResourceId> outside(@NotNull final List<ResourceId> resources, @NotNull final Path root) {
        final List<ResourceId> result = new ArrayList<>();
        for (final ResourceId resource : resources) {
            final Path path = resource.toPath();
            if (path != null && !path.toAbsolutePath().normalize().startsWith(root)) {
                result.add(resource);
            }
        }
        return List.copyOf(result);
    }
}
