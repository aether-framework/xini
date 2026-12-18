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

package de.splatgames.aether.xini.script.support;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.type.HostGrants;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Creates deterministic in-memory query evaluators for script tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScriptLoads {
    /**
     * Prevents construction of the fixture helper.
     */
    private ScriptLoads() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads one UTF-8 source while granting script execution.
     *
     * @param name root resource name
     * @param text root text
     * @return evaluator fixture
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Load load(@NotNull final String name, @NotNull final String text) {
        return files(Map.of(name, text), name);
    }

    /**
     * Loads one UTF-8 source with an explicit host script ceiling.
     *
     * @param name root resource name
     * @param text root text
     * @param ceiling maximum script mode granted by the host
     * @return evaluator fixture
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Load load(@NotNull final String name, @NotNull final String text,
                            @NotNull final ScriptCeiling ceiling) {
        return files(Map.of(name, text), name, XiniSymbols.platform(), Cancellation.NONE, ceiling);
    }

    /**
     * Loads UTF-8 sources while granting script execution.
     *
     * @param files resource names and source text
     * @param rootName root resource name
     * @return evaluator fixture
     * @throws NullPointerException if an argument, map key, or map value is {@code null}
     */
    @NotNull
    public static Load files(@NotNull final Map<String, String> files, @NotNull final String rootName) {
        return files(files, rootName, XiniSymbols.platform());
    }

    /**
     * Loads UTF-8 sources with explicit host symbols while granting script execution.
     *
     * @param files resource names and source text
     * @param rootName root resource name
     * @param symbols host and built-in symbols
     * @return evaluator fixture
     * @throws NullPointerException if an argument, map key, or map value is {@code null}
     */
    @NotNull
    public static Load files(@NotNull final Map<String, String> files, @NotNull final String rootName,
                             @NotNull final XiniSymbols symbols) {
        return files(files, rootName, symbols, Cancellation.NONE);
    }

    /**
     * Loads UTF-8 sources with explicit symbols and cancellation while granting script execution.
     *
     * @param files resource names and source text
     * @param rootName root resource name
     * @param symbols host and built-in symbols
     * @param cancellation evaluator cancellation token
     * @return evaluator fixture
     * @throws NullPointerException if an argument, map key, or map value is {@code null}
     */
    @NotNull
    public static Load files(@NotNull final Map<String, String> files, @NotNull final String rootName,
                             @NotNull final XiniSymbols symbols, @NotNull final Cancellation cancellation) {
        return files(files, rootName, symbols, cancellation, ScriptCeiling.of(ScriptMode.ALLOW));
    }

    /**
     * Loads UTF-8 sources with explicit symbols, cancellation, and a host script ceiling.
     *
     * @param files resource names and source text
     * @param rootName root resource name
     * @param symbols host and built-in symbols
     * @param cancellation evaluator cancellation token
     * @param ceiling maximum script mode granted by the host
     * @return evaluator fixture
     * @throws NullPointerException if an argument, map key, or map value is {@code null}
     */
    @NotNull
    public static Load files(@NotNull final Map<String, String> files, @NotNull final String rootName,
                             @NotNull final XiniSymbols symbols, @NotNull final Cancellation cancellation,
                             @NotNull final ScriptCeiling ceiling) {
        return files(files, rootName, symbols, cancellation, ceiling, null);
    }

    /**
     * Loads UTF-8 sources with explicit symbols, cancellation, a host script ceiling, and host grants.
     *
     * @param files resource names and source text
     * @param rootName root resource name
     * @param symbols host and built-in symbols
     * @param cancellation evaluator cancellation token
     * @param ceiling maximum script mode granted by the host
     * @param grants host functions and capabilities, or {@code null} to leave the input out
     * @return evaluator fixture
     * @throws NullPointerException if an argument other than {@code grants}, a map key, or a map value is {@code null}
     */
    @NotNull
    public static Load files(@NotNull final Map<String, String> files, @NotNull final String rootName,
                             @NotNull final XiniSymbols symbols, @NotNull final Cancellation cancellation,
                             @NotNull final ScriptCeiling ceiling, @Nullable final HostGrants grants) {
        Objects.requireNonNull(files, "files");
        Objects.requireNonNull(rootName, "rootName");
        Objects.requireNonNull(symbols, "symbols");
        Objects.requireNonNull(cancellation, "cancellation");
        Objects.requireNonNull(ceiling, "ceiling");
        final Map<String, byte[]> bytes = new LinkedHashMap<>();
        for (final Map.Entry<String, String> entry : files.entrySet()) {
            bytes.put(entry.getKey(), entry.getValue().getBytes(StandardCharsets.UTF_8));
        }
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8,
                LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceResolver resolver = XiniResolvers.memory(bytes, decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found root = (ResourceLookup.Found) resources.resolve(rootName, null);
        final LoadKey key = LoadKey.of(root.resource());
        final XiniLoadOptions options = XiniLoadOptions.of(resources)
                .withScriptCeiling(ceiling)
                .withSymbols(symbols);
        final QueryEvaluator.Builder builder = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .cancellation(cancellation);
        final QueryEvaluator evaluator = (grants == null ? builder
                : builder.input(XiniScriptQueries.HOST_GRANTS, key, grants)).build();
        return new Load(key, evaluator);
    }

    /**
     * Couples a load key with its evaluator.
     *
     * @param key load key
     * @param evaluator evaluator configured for the load
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Load(@NotNull LoadKey key, @NotNull QueryEvaluator evaluator) {
        /**
         * Validates fixture components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Load {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(evaluator, "evaluator");
        }
    }
}
