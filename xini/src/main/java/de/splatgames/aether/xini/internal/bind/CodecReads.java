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

package de.splatgames.aether.xini.internal.bind;

import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniDecodeException;
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.call.FunctionCalls;
import de.splatgames.aether.xini.internal.failure.BindFailures;
import de.splatgames.aether.xini.internal.read.EntryRead;
import de.splatgames.aether.xini.internal.script.ComputedReads;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.internal.view.ReadView;
import de.splatgames.aether.xini.internal.view.SnapshotView;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Decodes arbitrary codec nodes while preserving facade failures, secret masking and one dynamic depth bound.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CodecReads {

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private CodecReads() {
        throw new AssertionError("no instances");
    }

    /**
     * Decodes one absolute value or section node.
     *
     * @param view owning facade view
     * @param absolute absolute node path
     * @param codec application or built-in codec
     * @return classified decode result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Decoded decode(@NotNull final ReadView view, @NotNull final XiniPath absolute,
                          @NotNull final XiniCodec<?> codec) {
        Objects.requireNonNull(view, "view");
        return decode(view.state(), absolute, codec);
    }

    /**
     * Decodes one absolute node for a getter, evaluating a computed key whose scripts run.
     *
     * <p>A computed key reads as a typed getter reads it: its result is decoded, a result of {@code None} is absent,
     * and a failing script becomes a failed decode that carries the script failure. A computed key whose scripts do
     * not run stays {@link Decoded.Computed}.
     *
     * @param state captured immutable state
     * @param base absolute path of the reading view
     * @param absolute absolute node path
     * @param codec application or built-in codec
     * @param operation accessor name
     * @return classified decode result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the calling thread evaluates this configuration already
     * @throws XiniTypeException {@code XINI5005} if a function is defined at the path, which no value read reaches
     */
    @NotNull
    public static Decoded decode(@NotNull final PublishedState state, @NotNull final XiniPath base,
                          @NotNull final XiniPath absolute, @NotNull final XiniCodec<?> codec,
                          @NotNull final String operation) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(absolute, "absolute");
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(operation, "operation");
        final EntryRead located = state.read(absolute);
        if (located.kind() == EntryRead.Kind.ABSENT && !located.isSection()) {
            FunctionCalls.refuseValueRead(state, absolute);
        }
        if (!ComputedReads.evaluates(state, located)) {
            return decode(state, absolute, codec, located);
        }
        final EntryRead read;
        try {
            read = ReadView.evaluate(state, base, located, operation);
        } catch (final XiniScriptFailedException exception) {
            return new Decoded.Failed(exception, Objects.requireNonNull(located.entry(), "computed entry").isSecret(),
                    false);
        }
        if (read.kind() == EntryRead.Kind.ABSENT) {
            return new Decoded.Absent(false);
        }
        return decode(state, absolute, codec, read);
    }

    /**
     * Decodes one absolute node against a state already captured by the facade operation, evaluating no script.
     *
     * <p>The node is classified through every layer of the state, so a value set or removed in the live layer counts
     * exactly as a typed getter sees it, and a secret live value taints the result as a secret file value does. A
     * computed key is {@link Decoded.Computed}; schema and write checks, which must not run scripts, decode here.
     *
     * @param state captured immutable state
     * @param absolute absolute node path
     * @param codec application or built-in codec
     * @return classified decode result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Decoded decode(@NotNull final PublishedState state, @NotNull final XiniPath absolute,
                          @NotNull final XiniCodec<?> codec) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(absolute, "absolute");
        Objects.requireNonNull(codec, "codec");
        return decode(state, absolute, codec, state.read(absolute));
    }

    /**
     * Decodes one absolute node from its located or evaluated read.
     *
     * @param state captured immutable state
     * @param absolute absolute node path
     * @param codec application or built-in codec
     * @param read the located read, or the read of an evaluated computed key
     * @return classified decode result
     */
    @NotNull
    private static Decoded decode(@NotNull final PublishedState state, @NotNull final XiniPath absolute,
                                  @NotNull final XiniCodec<?> codec, @NotNull final EntryRead read) {
        if (read.kind() == EntryRead.Kind.COMPUTED) {
            return new Decoded.Computed(Objects.requireNonNull(read.entry(), "computed entry"));
        }
        if (read.kind() == EntryRead.Kind.ABSENT && !read.isSection()) {
            return new Decoded.Absent(false);
        }
        final BindSession session = new BindSession(state, new SnapshotView(state));
        final boolean secret = (read.entry() != null && read.entry().isSecret())
                || (read.kind() == EntryRead.Kind.VALUE && read.value() instanceof XiniValue.Secret)
                || RecordBinder.secretBelow(session, absolute);
        final int depth = RecordBinder.activeCodecDepth();
        final Usage usage = new Usage();
        if (depth >= RecordBinder.MAX_DEPTH) {
            session.report(BindFailures.tooDeep(absolute, RecordBinder.MAX_DEPTH));
            return new Decoded.Failed(failure(session), secret, usage.readSection());
        }
        final Integer previous = RecordBinder.enterCodecDepth(depth + 1);
        try {
            final Object value = codec.decode(new NodeView(session, absolute, depth, usage));
            if (value == null) {
                session.report(BindFailures.rejected(span(read.entry()), absolute,
                        "the codec refused it", secret ? null : "the codec returned no value"));
                return new Decoded.Failed(failure(session), secret, usage.readSection());
            }
            return new Decoded.Value(value, secret, read.entry(), usage.readSection());
        } catch (final XiniDecodeException exception) {
            session.report(BindFailures.rejected(span(read.entry()), absolute,
                    "the codec refused it", secret ? null : exception.reason()));
            if (!secret) {
                session.cause(exception);
            }
            return new Decoded.Failed(failure(session), secret, usage.readSection());
        } catch (final XiniException exception) {
            return new Decoded.Failed(exception, secret, usage.readSection());
        } catch (final RuntimeException exception) {
            session.report(BindFailures.rejected(span(read.entry()), absolute,
                    "the codec refused it", secret ? null : RecordBinder.reason(exception)));
            if (!secret) {
                session.cause(exception);
            }
            return new Decoded.Failed(failure(session), secret, usage.readSection());
        } finally {
            RecordBinder.leaveCodecDepth(previous);
        }
    }

    /**
     * Creates a binding exception from one failed codec session.
     *
     * @param session session containing an error
     * @return safe facade exception with an untainted cause when available
     */
    @NotNull
    private static XiniBindException failure(@NotNull final BindSession session) {
        final XiniBindException failure = Exceptions.bind(session.failure(), null);
        final Throwable cause = session.cause();
        if (cause != null) {
            failure.initCause(cause);
        }
        return failure;
    }

    /**
     * Returns the best source span for a codec node.
     *
     * @param entry resolved entry, or {@code null} for a section-only node
     * @return value or key span, or {@code null}
     */
    @Nullable
    private static de.splatgames.aether.nodes.source.Span span(@Nullable final ResolvedEntry entry) {
        if (entry == null) {
            return null;
        }
        final de.splatgames.aether.nodes.source.Span value = entry.winner().declaration().valueSpan();
        return value == null ? entry.winner().declaration().keySpan() : value;
    }

    /**
     * Records whether one codec entered the section view of its supplied node.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Usage {

        /**
         * Whether the codec entered a section view.
         */
        private boolean sectionRead;

        /**
         * Records one section-view access.
         */
        void recordSectionRead() {
            this.sectionRead = true;
        }

        /**
         * Reports whether the codec entered a section view.
         *
         * @return whether a section view was read
         */
        boolean readSection() {
            return this.sectionRead;
        }
    }

    /**
     * Classifies one codec read without throwing for configuration content.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface Decoded {

        /**
         * Reports whether the codec entered a section view.
         *
         * @return whether a section view was read
         */
        default boolean readSection() {
            return false;
        }

        /**
         * Carries a successfully decoded value.
         *
         * @param value non-null decoded value
         * @param secret whether the node is secret-tainted
         * @param entry resolved entry, or {@code null} for a section-only node
         * @param readSection whether the codec entered a section view
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Value(@NotNull Object value, boolean secret, @Nullable ResolvedEntry entry,
                     boolean readSection) implements Decoded {
        }

        /**
         * Carries node absence.
         *
         * @param sectionExists whether a section node exists at the path
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Absent(boolean sectionExists) implements Decoded {
        }

        /**
         * Carries an unevaluated computed entry.
         *
         * @param entry computed resolved entry
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Computed(@NotNull ResolvedEntry entry) implements Decoded {
        }

        /**
         * Carries a safe facade failure produced by a codec.
         *
         * @param failure captured facade exception
         * @param secret whether the node is secret-tainted
         * @param readSection whether the codec entered a section view
         * @author Erik Pförtner
         * @since 0.1.0
         */
        record Failed(@NotNull XiniException failure, boolean secret, boolean readSection) implements Decoded {
        }
    }
}
