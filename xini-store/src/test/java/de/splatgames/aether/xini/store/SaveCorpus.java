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

package de.splatgames.aether.xini.store;

import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.io.MemoryFileStore;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Generates bounded save fixtures for both deterministic and fuzz-driven property checks.
 *
 * <p>The reader consumes at most 4,096 bytes and has no unbounded value. Generated files contain at most eight sections
 * and six keys per section; the current corpus uses a smaller representative subset so each seed remains readable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SaveCorpus {

    /**
     * Greatest accepted generator input.
     */
    static final int MAX_INPUT = 4_096;

    /**
     * Prevents construction of the generator namespace.
     */
    private SaveCorpus() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds one bounded generated root and update operation.
     *
     * @param input arbitrary generator bytes
     * @return generated sample
     * @throws NullPointerException if {@code input} is {@code null}
     */
    @NotNull
    static Sample from(@NotNull final byte[] input) {
        Objects.requireNonNull(input, "input");
        final byte[] bounded = Arrays.copyOf(input, Math.min(input.length, MAX_INPUT));
        final Reader reader = new Reader(bounded);
        final boolean ini = reader.nextBoolean();
        final String lineEnding = switch (reader.nextInt(3)) {
            case 0 -> "\n";
            case 1 -> "\r\n";
            default -> "\r";
        };
        final int sections = 1 + reader.nextInt(4);
        final StringBuilder text = new StringBuilder();
        if (!ini) {
            text.append("#xini 1").append(ending(reader, lineEnding));
        }
        if (reader.nextBoolean()) {
            text.append("# generated").append(ending(reader, lineEnding));
        }
        for (int section = 0; section < sections; section++) {
            final int keys = 1 + reader.nextInt(6);
            text.append('[').append(section == 0 ? "s" : "section" + section).append(']')
                    .append(ending(reader, lineEnding));
            for (int index = 0; index < keys; index++) {
                if (reader.nextBoolean()) {
                    text.append(ending(reader, lineEnding));
                }
                text.append(reader.nextBoolean() ? "\t" : "")
                        .append("key").append(index).append(" = ")
                        .append(ini ? "value" + index : Integer.toString(index + 1));
                if (reader.nextBoolean()) {
                    text.append(ini ? " ; tail" : " # tail");
                }
                if (section + 1 < sections || index + 1 < keys || reader.nextBoolean()) {
                    text.append(ending(reader, lineEnding));
                }
            }
        }
        final byte[] body = text.toString().getBytes(StandardCharsets.UTF_8);
        final byte[] bytes;
        if (reader.nextBoolean()) {
            bytes = new byte[body.length + 3];
            bytes[0] = (byte) 0xEF;
            bytes[1] = (byte) 0xBB;
            bytes[2] = (byte) 0xBF;
            System.arraycopy(body, 0, bytes, 3, body.length);
        } else {
            bytes = body;
        }
        final XiniValue original = ini ? XiniValue.of("value0") : XiniValue.of(1);
        final XiniValue replacement = ini ? XiniValue.of("changed" + reader.nextInt(100))
                : XiniValue.of(100 + reader.nextInt(100));
        return new Sample(bytes, XiniPath.of("s", "key0"), original, replacement);
    }

    /**
     * Selects either the file's dominant ending or a bounded alternative for one generated line.
     *
     * @param reader bounded random-input reader
     * @param dominant file-wide primary ending
     * @return one supported line ending
     */
    @NotNull
    private static String ending(@NotNull final Reader reader, @NotNull final String dominant) {
        if (!reader.nextBoolean()) {
            return dominant;
        }
        return switch (reader.nextInt(3)) {
            case 0 -> "\n";
            case 1 -> "\r\n";
            default -> "\r";
        };
    }

    /**
     * Loads one UTF-8 root and prepares a matching memory file store.
     *
     * @param bytes exact root bytes
     * @return reusable test state
     */
    @NotNull
    static State load(@NotNull final byte[] bytes) {
        return load(Map.of("app.xini", Objects.requireNonNull(bytes, "bytes")), "app.xini");
    }

    /**
     * Loads UTF-8 memory files and prepares matching store paths.
     *
     * @param files exact bytes by resolver name
     * @param root root resolver name
     * @return reusable test state
     */
    @NotNull
    static State load(@NotNull final Map<String, byte[]> files, @NotNull final String root) {
        return load(files, root, XiniProfile.INI_1);
    }

    /**
     * Loads UTF-8 memory files under one INI profile and prepares matching store paths.
     *
     * @param files exact bytes by resolver name
     * @param root root resolver name
     * @param profile INI profile of the load
     * @return reusable test state
     */
    @NotNull
    static State load(@NotNull final Map<String, byte[]> files, @NotNull final String root,
                      @NotNull final XiniProfile profile) {
        final Map<String, byte[]> copied = new LinkedHashMap<>();
        for (final Map.Entry<String, byte[]> entry : files.entrySet()) {
            copied.put(entry.getKey(), Arrays.copyOf(entry.getValue(), entry.getValue().length));
        }
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8,
                LoadLimits.defaults().maxFileBytes());
        final ResourceResolver resolver = XiniResolvers.memory(copied, decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(root, null);
        final LoadKey load = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, load, XiniLoadOptions.of(resources).withProfile(profile))
                .build();
        final MemoryFileStore store = new MemoryFileStore();
        final Map<ResourceId, Path> paths = new LinkedHashMap<>();
        int index = 0;
        for (final de.splatgames.aether.xini.model.load.XiniDocument document
                : evaluator.get(XiniModelQueries.SOURCE_GRAPH, load).documents()) {
            final ResourceId resource = document.image().resource();
            final Path path = Path.of("/mem/file-" + index++ + ".xini");
            paths.put(resource, path);
            final String canonical = resource.canonical();
            final int slash = canonical.lastIndexOf('/');
            final String name = slash < 0 ? canonical : canonical.substring(slash + 1);
            final byte[] content = copied.get(name);
            if (content == null) {
                throw new IllegalStateException("generated file has no source bytes");
            }
            store.put(path, content);
        }
        final EditPlanner planner = EditPlanner.builder(evaluator, load).build();
        return new State(evaluator, load, planner, store, paths);
    }

    /**
     * Describes one generated update input.
     *
     * @param bytes exact root bytes
     * @param path existing generated key
     * @param original original model value
     * @param replacement replacement model value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ArrayRecordComponent")
    record Sample(byte @NotNull [] bytes, @NotNull XiniPath path, @NotNull XiniValue original,
                  @NotNull XiniValue replacement) {

        /**
         * Copies and validates generated components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Sample {
            bytes = Arrays.copyOf(Objects.requireNonNull(bytes, "bytes"), bytes.length);
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(original, "original");
            Objects.requireNonNull(replacement, "replacement");
        }
    }

    /**
     * Retains one loaded evaluator, planner, memory store and resource-path map.
     *
     * @param evaluator configured query evaluator
     * @param load root load identity
     * @param planner default edit planner
     * @param store exact in-memory file store
     * @param paths store paths by resource
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record State(@NotNull QueryEvaluator evaluator, @NotNull LoadKey load, @NotNull EditPlanner planner,
                 @NotNull MemoryFileStore store, @NotNull Map<ResourceId, Path> paths) {

        /**
         * Copies required components and the path map.
         *
         * @throws NullPointerException if a component or path-map entry is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        State {
            Objects.requireNonNull(evaluator, "evaluator");
            Objects.requireNonNull(load, "load");
            Objects.requireNonNull(planner, "planner");
            Objects.requireNonNull(store, "store");
            paths = Map.copyOf(Objects.requireNonNull(paths, "paths"));
        }

        /**
         * Returns the mapped store path for a resource.
         *
         * @param resource resource identity
         * @return mapped path, or {@code null}
         */
        @Nullable
        Path path(@NotNull final ResourceId resource) {
            return this.paths.get(Objects.requireNonNull(resource, "resource"));
        }

        /**
         * Returns a store configured with this fixture's operations and mapping.
         *
         * @return immutable XINI store
         */
        @NotNull
        XiniStore xiniStore() {
            return XiniStore.builder().fileStore(this.store).paths(this::path).build();
        }
    }

    /**
     * Reads unsigned choices from a bounded byte array.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Reader {

        /**
         * Bounded input bytes.
         */
        private final byte @NotNull [] bytes;

        /**
         * Next byte index.
         */
        private int index;

        /**
         * Stores one bounded input.
         *
         * @param bytes owned input bytes
         */
        private Reader(@NotNull final byte[] bytes) {
            this.bytes = bytes;
        }

        /**
         * Reads one bounded integer choice.
         *
         * @param bound exclusive positive bound
         * @return choice from zero through {@code bound - 1}
         */
        private int nextInt(final int bound) {
            if (bound < 1) {
                throw new IllegalArgumentException("bound must be positive");
            }
            if (this.bytes.length == 0) {
                return 0;
            }
            final int value = Byte.toUnsignedInt(this.bytes[this.index % this.bytes.length]);
            this.index++;
            return value % bound;
        }

        /**
         * Reads one boolean choice.
         *
         * @return boolean choice
         */
        private boolean nextBoolean() {
            return this.nextInt(2) == 1;
        }
    }
}
