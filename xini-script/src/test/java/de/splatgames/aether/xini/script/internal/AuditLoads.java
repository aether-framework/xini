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

package de.splatgames.aether.xini.script.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.pipeline.query.QueryListener;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.audit.AuditedFile;
import de.splatgames.aether.xini.script.audit.XiniAuditReport;
import de.splatgames.aether.xini.script.type.HostGrants;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Loads files given as bytes and audits them.
 *
 * <p>The audit hashes the bytes that the resolver returned, so the fixtures are bytes: a test that wants text encodes
 * it itself, in the charset it names. The first file is the root.
 *
 * @param key the load key
 * @param evaluator the evaluator of the load
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record AuditLoads(@NotNull LoadKey key, @NotNull QueryEvaluator evaluator) {

    /**
     * Header of a file whose scripts run when the host grants them.
     */
    public static final String ALLOW = "#xini 1\n#scripts allow\n";

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AuditLoads {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(evaluator, "evaluator");
    }

    /**
     * Encodes names and texts as UTF-8 files.
     *
     * @param namesAndTexts names and texts in turn, the root first
     * @return the files in the given order
     */
    @NotNull
    public static Map<String, byte[]> utf8(@NotNull final String... namesAndTexts) {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        for (int index = 0; index < namesAndTexts.length; index += 2) {
            files.put(namesAndTexts[index], namesAndTexts[index + 1].getBytes(StandardCharsets.UTF_8));
        }
        return files;
    }

    /**
     * Loads UTF-8 files with every script granted.
     *
     * @param namesAndTexts names and texts in turn, the root first
     * @return the load
     */
    @NotNull
    public static AuditLoads files(@NotNull final String... namesAndTexts) {
        return bytes(utf8(namesAndTexts), StandardCharsets.UTF_8, XiniSymbols.builder().build(),
                ScriptCeiling.of(ScriptMode.ALLOW), LoadLimits.defaults());
    }

    /**
     * Loads files from bytes.
     *
     * @param files names and bytes, the root first
     * @param charset the charset of the decoder
     * @param symbols the host symbols
     * @param ceiling the script mode that the host grants at most
     * @param limits the load limits
     * @return the load
     */
    @NotNull
    public static AuditLoads bytes(@NotNull final Map<String, byte[]> files, @NotNull final Charset charset,
                            @NotNull final XiniSymbols symbols, @NotNull final ScriptCeiling ceiling,
                            @NotNull final LoadLimits limits) {
        return bytes(files, XiniResolvers.decoder(charset, LoadLimits.MAX_FILE_BYTES_CEILING), symbols, ceiling,
                limits);
    }

    /**
     * Loads files from bytes with a decoder of the test's choice.
     *
     * @param files names and bytes, the root first
     * @param decoder the decoder
     * @param symbols the host symbols
     * @param ceiling the script mode that the host grants at most
     * @param limits the load limits
     * @return the load
     */
    @NotNull
    public static AuditLoads bytes(@NotNull final Map<String, byte[]> files, @NotNull final SourceLoader decoder,
                            @NotNull final XiniSymbols symbols, @NotNull final ScriptCeiling ceiling,
                            @NotNull final LoadLimits limits) {
        return of(XiniResolvers.memory(files, decoder), files.keySet().iterator().next(), symbols, ceiling, limits);
    }

    /**
     * Loads files through a resolver.
     *
     * @param resolver the resolver
     * @param root the request of the root
     * @param symbols the host symbols
     * @param ceiling the script mode that the host grants at most
     * @param limits the load limits
     * @return the load
     */
    @NotNull
    public static AuditLoads of(@NotNull final ResourceResolver resolver, @NotNull final String root,
                         @NotNull final XiniSymbols symbols, @NotNull final ScriptCeiling ceiling,
                         @NotNull final LoadLimits limits) {
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(root, null);
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = XiniLoadOptions.of(resources).withScriptCeiling(ceiling)
                .withSymbols(symbols).withLimits(limits);
        return new AuditLoads(key, QueryEvaluator.builder().input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .cancellation(Cancellation.NONE).build());
    }

    /**
     * Loads the same files again with the grants of a host and a listener.
     *
     * @param grants the grants of the host
     * @param listener records the executed queries
     * @return the load with a fresh evaluator
     */
    @NotNull
    public AuditLoads granted(@NotNull final HostGrants grants, @NotNull final QueryListener listener) {
        return new AuditLoads(this.key, QueryEvaluator.builder().input(XiniModelQueries.LOAD_OPTIONS, this.key,
                        Objects.requireNonNull(this.evaluator.inputOrNull(XiniModelQueries.LOAD_OPTIONS, this.key),
                                "options"))
                .input(XiniScriptQueries.HOST_GRANTS, this.key, grants).listener(listener)
                .cancellation(Cancellation.NONE).build());
    }

    /**
     * Audits the load.
     *
     * @return the report
     */
    @NotNull
    public XiniAuditReport audit() {
        return this.evaluator.get(XiniScriptQueries.AUDIT, this.key);
    }

    /**
     * Returns the row of one file.
     *
     * @param name the name of the file, without the scheme
     * @return the row
     * @throws AssertionError if the report has no such file
     */
    @NotNull
    public AuditedFile file(@NotNull final String name) {
        return this.audit().files().stream().filter(file -> file.resource().equals(id(name))).findFirst()
                .orElseThrow(() -> new AssertionError("no file " + name));
    }

    /**
     * Returns the identity of an in-memory file.
     *
     * @param name the name of the file
     * @return the identity
     */
    @NotNull
    public static ResourceId id(@NotNull final String name) {
        return ResourceId.parse(XiniResolvers.MEMORY_SCHEME + ":/" + name);
    }

    /**
     * Resolves requests from a fixed table, as a host does that supplies decoded text instead of bytes.
     *
     * <p>Identities use the in-memory scheme, so that tests compare them as they do for the memory resolver. A name
     * in {@code denied} is refused by policy, a name in {@code unreadable} is found but cannot be read, and every
     * other name that is not in {@code texts} does not exist.
     *
     * @param texts names and the text of each file
     * @param denied names that the policy refuses
     * @param unreadable names whose reading fails
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record HostResolver(@NotNull Map<String, String> texts, @NotNull Set<String> denied,
                        @NotNull Set<String> unreadable) implements ResourceResolver {

        /**
         * Copies the tables.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public HostResolver {
            texts = Map.copyOf(texts);
            denied = Set.copyOf(denied);
            unreadable = Set.copyOf(unreadable);
        }

        /**
         * Looks a request up in the tables.
         *
         * @param request the request
         * @param base the ignored base
         * @return the answer of the table
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            if (this.denied.contains(request)) {
                return new ResourceLookup.Denied("outside the roots");
            }
            if (this.texts.containsKey(request) || this.unreadable.contains(request)) {
                return new ResourceLookup.Found(id(request));
            }
            return new ResourceLookup.NotFound(List.of(request));
        }

        /**
         * Supplies the text of a file, or fails for an unreadable one.
         *
         * @param resource the identity
         * @param cancellation the ignored token
         * @return the decoded text or the failure
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            final String name = resource.toString().substring(XiniResolvers.MEMORY_SCHEME.length() + 2);
            final String text = this.texts.get(name);
            if (text == null) {
                return new LoadResult.Failed(new LoadProblem(name, LoadProblem.Kind.IO, -1,
                        "disk QZJVWK failed"), null);
            }
            return new LoadResult.Loaded(SourceText.of(name, text), StandardCharsets.UTF_8, false);
        }
    }
}
