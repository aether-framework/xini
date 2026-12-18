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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.store.ChangeLog;
import de.splatgames.aether.xini.store.SavePlan;
import de.splatgames.aether.xini.store.SaveResult;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import de.splatgames.aether.xini.store.XiniStore;
import de.splatgames.aether.xini.store.io.XiniFileStore;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * Computes the exact bytes an unchanged save of a root file writes, without touching a file system.
 *
 * <p>The load is the model load of the conformance harness, kept open so the store can plan on its evaluator. The
 * store plan of an empty change log does not copy the root: it applies no edit, reparses, verifies and re-encodes the
 * text, so its bytes are the bytes a save to another file writes. Those bytes are taken from the store's own write
 * path, through a file store that records them instead of writing, so the comparison sees exactly what a writer
 * would receive.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnchangedSave {

    /**
     * Code of the diagnostic that marks a file a save cannot write, such as bytes its charset cannot reproduce.
     */
    static final String NOT_WRITABLE_CODE = "XINI4003";

    /**
     * Name under which the capturing store receives the planned root bytes.
     */
    private static final Path TARGET = Path.of("unchanged-save.target");

    /**
     * Prevents instantiation of the stateless helper.
     */
    private UnchangedSave() {
    }

    /**
     * Loads one root file through the model query pipeline and keeps the evaluator.
     *
     * @param bytes complete encoded root file
     * @param name root name whose extension selects the language level
     * @param configure transformation applied to the default load options
     * @return the open load
     * @throws NullPointerException if an argument or the transformation result is {@code null}
     * @throws IllegalArgumentException if {@code name} is not a valid resource name
     * @throws AssertionError if the in-memory resolver does not find the root
     */
    @NotNull
    static Loaded load(@NotNull final byte[] bytes,
                       @NotNull final String name,
                       @NotNull final UnaryOperator<XiniLoadOptions> configure) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(name, "name");
        return load(Map.of(name, bytes), name, configure);
    }

    /**
     * Loads one root file among further in-memory files that it may include.
     *
     * <p>The decoder accepts the model's largest supported file, so the configured model limit owns an oversized input.
     * The resolver copies every array before it returns.
     *
     * @param files names mapped to exact encoded bytes, the root among them
     * @param root name of the root file; its extension selects the language level
     * @param configure transformation applied to the default load options
     * @return the open load
     * @throws NullPointerException if an argument, a key, a value or the transformation result is {@code null}
     * @throws IllegalArgumentException if a name is not a valid resource name
     * @throws AssertionError if the in-memory resolver does not find the root
     */
    @NotNull
    static Loaded load(@NotNull final Map<String, byte[]> files,
                       @NotNull final String root,
                       @NotNull final UnaryOperator<XiniLoadOptions> configure) {
        return load(files, root, UnaryOperator.identity(), configure);
    }

    /**
     * Loads one root file among further in-memory files through a wrapped resolver.
     *
     * <p>The wrapper sees every request of the load, the root's own included, so a test can record or refuse them. A
     * wrapper other than the identity makes every file a host resource, which a save plans as not writable.
     *
     * @param files names mapped to exact encoded bytes, the root among them
     * @param root name of the root file; its extension selects the language level
     * @param wrap transformation applied to the in-memory resolver
     * @param configure transformation applied to the default load options
     * @return the open load
     * @throws NullPointerException if an argument, a key, a value or a transformation result is {@code null}
     * @throws IllegalArgumentException if a name is not a valid resource name
     * @throws AssertionError if the resolver does not find the root
     */
    @NotNull
    static Loaded load(@NotNull final Map<String, byte[]> files,
                       @NotNull final String root,
                       @NotNull final UnaryOperator<ResourceResolver> wrap,
                       @NotNull final UnaryOperator<XiniLoadOptions> configure) {
        Objects.requireNonNull(files, "files");
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(wrap, "wrap");
        Objects.requireNonNull(configure, "configure");
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceResolver resolver = Objects.requireNonNull(
                wrap.apply(XiniResolvers.memory(files, decoder)), "wrap result");
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup lookup = resources.resolve(root, null);
        if (!(lookup instanceof final ResourceLookup.Found found)) {
            throw new AssertionError("the in-memory root was not found: " + lookup);
        }
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = Objects.requireNonNull(
                configure.apply(XiniLoadOptions.of(resources)), "configure result");
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .build();
        return new Loaded(evaluator, key);
    }

    /**
     * Loads one root file and returns the bytes an unchanged save writes.
     *
     * @param bytes complete encoded root file
     * @param name root name whose extension selects the language level
     * @param configure transformation applied to the default load options
     * @return the planned bytes, or {@code null} when the root carries a not-writable diagnostic
     * @throws NullPointerException if an argument or the transformation result is {@code null}
     * @throws IllegalStateException if the load did not complete or was truncated by a limit
     * @throws AssertionError if the plan of the root carries another error
     */
    static byte @Nullable [] plan(@NotNull final byte[] bytes,
                                  @NotNull final String name,
                                  @NotNull final UnaryOperator<XiniLoadOptions> configure) {
        return plan(load(bytes, name, configure));
    }

    /**
     * Returns the bytes an unchanged save of an open load writes.
     *
     * <p>Every call plans afresh and returns a new array.
     *
     * @param loaded open load
     * @return the planned bytes, or {@code null} when the root carries a not-writable diagnostic
     * @throws NullPointerException if {@code loaded} is {@code null}
     * @throws IllegalStateException if the load did not complete or was truncated by a limit
     * @throws AssertionError if the plan of the root carries another error
     */
    static byte @Nullable [] plan(@NotNull final Loaded loaded) {
        Objects.requireNonNull(loaded, "loaded");
        final SavePlan plan = XiniStore.disk().plan(loaded.evaluator(), loaded.key(), ChangeLog.empty());
        final Diagnostic error = firstError(plan.root());
        if (error != null) {
            if (error.code().id().equals(NOT_WRITABLE_CODE)) {
                return null;
            }
            throw new AssertionError("the unchanged root does not plan: " + error.code().id());
        }
        return written(plan);
    }

    /**
     * Hands the verified root bytes of a plan to a capturing store and returns what it received.
     *
     * @param plan plan whose root carries no error
     * @return a new array with the bytes the writer received
     * @throws AssertionError if the store did not receive the bytes
     */
    private static byte @NotNull [] written(@NotNull final SavePlan plan) {
        final CapturingStore capture = new CapturingStore();
        final SaveResult result = XiniStore.builder().fileStore(capture).build()
                .saveTo(plan, TARGET, XiniSaveOptions.defaults(), Cancellation.NONE);
        final byte[] written = capture.written;
        if (!result.isSuccess() || written == null) {
            throw new AssertionError("the planned root was not handed to the file store: " + result);
        }
        return written;
    }

    /**
     * Loads one root file and classifies its unchanged save against its own bytes.
     *
     * @param bytes complete encoded root file
     * @param name root name whose extension selects the language level
     * @param configure transformation applied to the default load options
     * @return the outcome
     * @throws NullPointerException if an argument or the transformation result is {@code null}
     */
    @NotNull
    static Outcome classify(@NotNull final byte[] bytes,
                            @NotNull final String name,
                            @NotNull final UnaryOperator<XiniLoadOptions> configure) {
        return classify(load(bytes, name, configure), bytes);
    }

    /**
     * Classifies the unchanged save of an open load against the bytes it should write.
     *
     * <p>A load that did not complete, or that a limit truncated, cannot be planned and is {@link Kind#NOT_LOADED}. A
     * root the store refuses with {@value #NOT_WRITABLE_CODE} is {@link Kind#NOT_WRITABLE}. Any other error on the
     * root plan, and any planned bytes unequal to {@code expected}, is {@link Kind#DIFFERENT}.
     *
     * @param loaded open load
     * @param expected bytes the save should write
     * @return the outcome
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Outcome classify(@NotNull final Loaded loaded, @NotNull final byte[] expected) {
        Objects.requireNonNull(loaded, "loaded");
        Objects.requireNonNull(expected, "expected");
        final XiniResolvedSnapshot snapshot = loaded.evaluator().get(XiniModelQueries.SNAPSHOT, loaded.key());
        if (!snapshot.isLoaded() || snapshot.isTruncated()) {
            return new Outcome(Kind.NOT_LOADED, null);
        }
        final SavePlan plan = XiniStore.disk().plan(loaded.evaluator(), loaded.key(), ChangeLog.empty());
        final Diagnostic error = firstError(plan.root());
        if (error != null) {
            final String code = error.code().id();
            return code.equals(NOT_WRITABLE_CODE)
                    ? new Outcome(Kind.NOT_WRITABLE, code) : new Outcome(Kind.DIFFERENT, code);
        }
        final byte[] planned = written(plan);
        return Arrays.equals(planned, expected) ? new Outcome(Kind.EQUAL, null) : new Outcome(Kind.DIFFERENT, null);
    }

    /**
     * Finds the first error among the diagnostics of a file plan.
     *
     * @param file file plan
     * @return the first error, or {@code null} when the plan has none
     */
    @Nullable
    private static Diagnostic firstError(@NotNull final SavePlan.FilePlan file) {
        for (final Diagnostic diagnostic : file.diagnostics()) {
            if (diagnostic.severity().isError()) {
                return diagnostic;
            }
        }
        return null;
    }

    /**
     * Keeps the evaluator and key of one load open for planning.
     *
     * @param evaluator evaluator that owns the load
     * @param key root load identity
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Loaded(@NotNull QueryEvaluator evaluator, @NotNull LoadKey key) {

        /**
         * Rejects missing components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Loaded {
            Objects.requireNonNull(evaluator, "evaluator");
            Objects.requireNonNull(key, "key");
        }
    }

    /**
     * Names how an unchanged save relates to the bytes it should write.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Kind {

        /**
         * The save writes exactly the expected bytes.
         */
        EQUAL,

        /**
         * The store refuses to write the root, so no different bytes can reach a file.
         */
        NOT_WRITABLE,

        /**
         * The load did not complete or was truncated, so nothing can be saved.
         */
        NOT_LOADED,

        /**
         * The save would write other bytes, or fails for a reason other than a refused write.
         */
        DIFFERENT
    }

    /**
     * Gives the outcome of one unchanged save.
     *
     * @param kind how the save relates to the expected bytes
     * @param code code of the root plan's error, or {@code null} when there is none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Outcome(@NotNull Kind kind, @Nullable String code) {

        /**
         * Rejects a missing kind.
         *
         * @throws NullPointerException if {@code kind} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Outcome {
            Objects.requireNonNull(kind, "kind");
        }
    }

    /**
     * Records the bytes a store write receives instead of writing them anywhere.
     *
     * <p>The store's writer creates a temporary file, writes the bytes to it and replaces the target; this store keeps
     * the bytes of that one write and performs every other step as a no-op.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CapturingStore implements XiniFileStore {

        /**
         * Bytes of the last write, or {@code null} before the first.
         */
        private byte @Nullable [] written;

        /**
         * Returns the path itself; nothing is a link here.
         *
         * @param file requested path
         * @return {@code file}
         */
        @NotNull
        @Override
        public Path realPath(@NotNull final Path file) {
            return file;
        }

        /**
         * Reports every path writable.
         *
         * @param file requested path
         * @return {@code true}
         */
        @Override
        public boolean isWritable(@NotNull final Path file) {
            return true;
        }

        /**
         * Refuses to read: an unchanged save to a target never probes it.
         *
         * @param file requested path
         * @return never
         * @throws NoSuchFileException always
         */
        @NotNull
        @Override
        public InputStream newInputStream(@NotNull final Path file) throws NoSuchFileException {
            throw new NoSuchFileException(file.toString());
        }

        /**
         * Names a sibling of the target as the temporary file.
         *
         * @param target replaced target
         * @return a path different from {@code target}
         */
        @NotNull
        @Override
        public Path createTemp(@NotNull final Path target) {
            return target.resolveSibling(target.getFileName() + ".tmp");
        }

        /**
         * Keeps a copy of the written bytes.
         *
         * @param file written path
         * @param bytes written bytes
         */
        @Override
        public void write(@NotNull final Path file, @NotNull final byte[] bytes) {
            this.written = bytes.clone();
        }

        /**
         * Does nothing; there are no permissions to copy.
         *
         * @param target replaced target
         * @param temp temporary file
         */
        @Override
        public void copyPermissions(@NotNull final Path target, @NotNull final Path temp) {
            Objects.requireNonNull(target, "target");
        }

        /**
         * Does nothing; the bytes were kept at the write.
         *
         * @param temp temporary file
         * @param target replaced target
         */
        @Override
        public void replace(@NotNull final Path temp, @NotNull final Path target) {
            Objects.requireNonNull(temp, "temp");
        }

        /**
         * Does nothing; there is no directory to force.
         *
         * @param directory directory to force
         */
        @Override
        public void forceDirectory(@NotNull final Path directory) {
            Objects.requireNonNull(directory, "directory");
        }

        /**
         * Does nothing; no temporary file exists.
         *
         * @param file file to delete
         */
        @Override
        public void delete(@NotNull final Path file) {
            Objects.requireNonNull(file, "file");
        }

        /**
         * Returns at once; the writer retries nothing against this store.
         *
         * @param millis requested delay
         */
        @Override
        public void sleep(final long millis) {
            // A no-op store has nothing to wait for.
        }
    }
}
