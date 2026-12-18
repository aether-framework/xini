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

import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * Builds deterministic in-memory model loads for scenario tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModelLoads {

    /**
     * Prevents construction of the test helper.
     */
    private ModelLoads() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds one UTF-8 load with default options.
     *
     * @param name resource name
     * @param text source text
     * @return load fixture
     */
    @NotNull
    public static Load load(@NotNull final String name, @NotNull final String text) {
        return load(name, text, UnaryOperator.identity());
    }

    /**
     * Builds one UTF-8 load with an explicit diagnostic policy.
     *
     * @param name resource name
     * @param text source text
     * @param policy diagnostic policy
     * @return load fixture
     */
    @NotNull
    public static Load load(@NotNull final String name, @NotNull final String text,
            @NotNull final DiagnosticPolicy policy) {
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceResolver resolver = XiniResolvers.memory(
                Map.of(name, text.getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(name, null);
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = XiniLoadOptions.of(resources);
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .diagnosticPolicy(policy)
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .build();
        return new Load(key, evaluator, options);
    }

    /**
     * Builds one UTF-8 load with transformed options.
     *
     * @param name resource name
     * @param text source text
     * @param configure option transformation
     * @return load fixture
     */
    @NotNull
    public static Load load(@NotNull final String name, @NotNull final String text,
                     @NotNull final UnaryOperator<XiniLoadOptions> configure) {
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceResolver resolver = XiniResolvers.memory(
                Map.of(name, text.getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(name, null);
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = configure.apply(XiniLoadOptions.of(resources));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .build();
        return new Load(key, evaluator, options);
    }

    /**
     * Builds one UTF-8 load with a decoder-specific byte limit.
     *
     * @param name resource name
     * @param text source text
     * @param decoderLimit maximum bytes accepted by the decoder
     * @param configure option transformation
     * @return load fixture
     */
    @NotNull
    public static Load load(@NotNull final String name, @NotNull final String text, final int decoderLimit,
                     @NotNull final UnaryOperator<XiniLoadOptions> configure) {
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8, decoderLimit);
        final ResourceResolver resolver = XiniResolvers.memory(
                Map.of(name, text.getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(name, null);
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = configure.apply(XiniLoadOptions.of(resources));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .build();
        return new Load(key, evaluator, options);
    }

    /**
     * Builds a multi-file UTF-8 load with transformed options.
     *
     * @param files normalized resource names and source text
     * @param rootName root resource name
     * @param configure option transformation
     * @return load fixture
     */
    @NotNull
    public static Load files(@NotNull final Map<String, String> files, @NotNull final String rootName,
                      @NotNull final UnaryOperator<XiniLoadOptions> configure) {
        final Map<String, byte[]> bytes = new LinkedHashMap<>();
        for (final Map.Entry<String, String> entry : files.entrySet()) {
            bytes.put(entry.getKey(), entry.getValue().getBytes(StandardCharsets.UTF_8));
        }
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceSnapshot resources = XiniResolvers.snapshot(XiniResolvers.memory(bytes, decoder));
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(rootName, null);
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = configure.apply(XiniLoadOptions.of(resources));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .build();
        return new Load(key, evaluator, options);
    }

    /**
     * Builds a multi-file UTF-8 load with transformed options and an explicit diagnostic policy.
     *
     * @param files normalized resource names and source text
     * @param rootName root resource name
     * @param configure option transformation
     * @param policy diagnostic policy
     * @return load fixture
     */
    @NotNull
    public static Load files(@NotNull final Map<String, String> files, @NotNull final String rootName,
                      @NotNull final UnaryOperator<XiniLoadOptions> configure,
                      @NotNull final DiagnosticPolicy policy) {
        final Map<String, byte[]> bytes = new LinkedHashMap<>();
        for (final Map.Entry<String, String> entry : files.entrySet()) {
            bytes.put(entry.getKey(), entry.getValue().getBytes(StandardCharsets.UTF_8));
        }
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceSnapshot resources = XiniResolvers.snapshot(XiniResolvers.memory(bytes, decoder));
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(rootName, null);
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = configure.apply(XiniLoadOptions.of(resources));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .diagnosticPolicy(policy)
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .build();
        return new Load(key, evaluator, options);
    }

    /**
     * Builds one load whose optional file-text input is supplied by the caller.
     *
     * @param rootName root resource name
     * @param image seeded image
     * @param configure option transformation
     * @return load fixture
     */
    @NotNull
    public static Load seeded(@NotNull final String rootName, @NotNull final XiniFileImage image,
                       @NotNull final UnaryOperator<XiniLoadOptions> configure) {
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceResolver resolver = XiniResolvers.memory(Map.of(rootName, new byte[0]), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceId root = ((ResourceLookup.Found) resources.resolve(rootName, null)).resource();
        final LoadKey key = LoadKey.of(root);
        final XiniLoadOptions options = configure.apply(XiniLoadOptions.of(resources));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .input(XiniModelQueries.FILE_TEXT, root, image)
                .build();
        return new Load(key, evaluator, options);
    }

    /**
     * Holds one load key, evaluator and options.
     *
     * @param key load key
     * @param evaluator query evaluator
     * @param options load options
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Load(@NotNull LoadKey key, @NotNull QueryEvaluator evaluator, @NotNull XiniLoadOptions options) {
    }
}
