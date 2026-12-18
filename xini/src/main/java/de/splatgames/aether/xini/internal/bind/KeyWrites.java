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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.xini.diagnostic.XiniSchemaCodes;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.failure.SchemaFailures;
import de.splatgames.aether.xini.internal.live.LiveConfig;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.store.diagnostic.XiniWriteCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Prepares and verifies {@code set(XiniKey, value)}: the key's rules, its codec and the read back of the written value.
 *
 * <p>The rules run first, on the Java value, before anything else; a failed or throwing rule is {@code XINI5062}
 * without the value. The value is then encoded with the key's codec; a codec that throws is {@code XINI5061}. A codec
 * that writes keys sets each written key as its own key below the key's path, in one transaction, and leaves the keys
 * it does not write as they are. Each value is converted for its key like any other carrier, so a quantity record
 * carrier takes the type of the key. Last, after the write is planned and before it is published, the candidate
 * state is read back through the codec; a value the key would not read is {@code XINI5061}, the code a load with the
 * schema would report.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class KeyWrites {

    /**
     * Prevents construction of the static helper.
     *
     * @throws AssertionError always
     */
    private KeyWrites() {
        throw new AssertionError("no instances");
    }

    /**
     * Checks a value against the rules of a key and encodes it with the key's codec.
     *
     * <p>A runtime exception of the codec is {@code XINI5061} whose message and notes never hold the value. For an
     * open key the codec's message is shown as the reason and the exception is kept as the cause; for a {@code secret}
     * key neither is kept.
     *
     * @param <T> Java type of the key
     * @param config configuration whose secrecy rules apply
     * @param state state the write will see
     * @param absolute absolute key path
     * @param key typed key declaration
     * @param value Java value of the key
     * @return encoded value or keys
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws XiniTypeException with {@code XINI5062} if a rule refuses the value, or {@code XINI5061} if the codec
     *                           refuses it
     */
    @NotNull
    public static <T> Encoded encode(@NotNull final LiveConfig config, @NotNull final PublishedState state,
                              @NotNull final XiniPath absolute, @NotNull final XiniKey<T> key,
                              @NotNull final T value) {
        Objects.requireNonNull(value, "value");
        String violation;
        String note = null;
        try {
            violation = key.violation(value);
        } catch (final RuntimeException exception) {
            violation = "pass its checks";
            note = "the check threw " + SchemaFailures.exceptionName(exception);
        }
        if (violation != null) {
            Diagnostic diagnostic = SchemaFailures.violated(null, absolute, violation, null, false);
            if (note != null) {
                diagnostic = diagnostic.toBuilder().note(note).build();
            }
            final Failure failure = Failure.of(DiagnosticList.of(List.of(diagnostic)), state.plan());
            throw Exceptions.type(failure, absolute, "must " + violation, "a value that does not satisfy it");
        }
        try {
            return NodeWriter.encode(key.codec(), value);
        } catch (final RuntimeException exception) {
            final boolean secret = config.isSecret(state, absolute);
            final String expected = "a value its codec writes";
            Diagnostic.Builder builder = Diagnostic.builder(XiniSchemaCodes.WRONG_TYPE,
                            XiniSchemaCodes.WRONG_TYPE.message(Arg.code("key", Bounded.head(absolute.toString())),
                                    Arg.text("expected", expected)))
                    .note("its codec refused the value");
            final String reason = exception.getMessage();
            if (secret) {
                builder = builder.note("the reason is not shown because the value is secret");
            } else if (reason != null) {
                builder = builder.note("reason: " + Bounded.head(Bounded.oneLine(reason)));
            }
            final Failure failure = Failure.of(DiagnosticList.of(List.of(builder.build())), state.plan());
            final XiniTypeException refused = Exceptions.type(failure, absolute, expected,
                    "a value its codec refused");
            if (!secret) {
                refused.initCause(exception);
            }
            throw refused;
        }
    }

    /**
     * Converts a single encoded value for its key like any other carrier.
     *
     * @param config configuration whose limits and conversion apply
     * @param state state the write will see
     * @param absolute absolute key path
     * @param encoded encoded single value
     * @param into explicit insertion file, or {@code null}
     * @return model value to write
     */
    @NotNull
    public static XiniValue convertValue(@NotNull final LiveConfig config, @NotNull final PublishedState state,
                                  @NotNull final XiniPath absolute, @NotNull final Encoded.Value encoded,
                                  @Nullable final XiniFileImage into) {
        return config.convert(state, absolute, encoded.value(), into);
    }

    /**
     * Lists the keys a codec wrote as one carrier per written key, nested keys flattened below their parents.
     *
     * <p>A key whose path already holds a plain value that is no section is refused, because keys below it would
     * shadow it.
     *
     * @param state state the write will see
     * @param absolute absolute path of the written key
     * @param encoded encoded keys
     * @return leaves in the order the codec wrote them
     * @throws XiniTypeException with {@code XINI4001} if the path holds a plain value
     */
    @NotNull
    public static List<Leaf> leaves(@NotNull final PublishedState state, @NotNull final XiniPath absolute,
                             @NotNull final Encoded.Keys encoded) {
        if (state.hasKey(absolute)) {
            final Diagnostic diagnostic = Diagnostic.builder(XiniWriteCodes.TYPE_MISMATCH,
                            XiniWriteCodes.TYPE_MISMATCH.message(
                                    Arg.code("path", Bounded.head(absolute.toString())),
                                    Arg.code("expected", "section"),
                                    Arg.code("found", "value")))
                    .help("the key holds a value, so keys cannot be written below it")
                    .build();
            final Failure failure = Failure.of(DiagnosticList.of(List.of(diagnostic)), state.plan());
            throw Exceptions.type(failure, absolute, "section", "value");
        }
        final List<Leaf> result = new ArrayList<>();
        collect(absolute, encoded, result);
        return List.copyOf(result);
    }

    /**
     * Appends the leaves of one encoded node.
     *
     * @param path path of the node
     * @param encoded encoded keys of the node
     * @param into collected leaves
     */
    private static void collect(@NotNull final XiniPath path, @NotNull final Encoded.Keys encoded,
                                @NotNull final List<Leaf> into) {
        for (final Map.Entry<String, Encoded> entry : encoded.keys().entrySet()) {
            final XiniPath child = path.child(entry.getKey());
            if (entry.getValue() instanceof final Encoded.Keys nested) {
                collect(child, nested, into);
            } else {
                into.add(new Leaf(child, ((Encoded.Value) entry.getValue()).value()));
            }
        }
    }

    /**
     * One key a codec wrote, with its Java carrier.
     *
     * @param path absolute path of the key
     * @param carrier Java carrier of the key's value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Leaf(@NotNull XiniPath path, @NotNull Object carrier) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Leaf {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(carrier, "carrier");
        }

        /**
         * Returns the path without the carrier, which may be secret.
         *
         * @return value-free summary
         */
        @NotNull
        @Override
        public String toString() {
            return "Leaf[" + this.path + ']';
        }
    }

    /**
     * Returns the check that reads a planned candidate back through the key's codec.
     *
     * @param absolute absolute key path
     * @param key typed key declaration
     * @return verifier that throws {@code XINI5061} for a value the key would not read
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Consumer<PublishedState> verifier(@NotNull final XiniPath absolute, @NotNull final XiniKey<?> key) {
        Objects.requireNonNull(absolute, "absolute");
        Objects.requireNonNull(key, "key");
        return candidate -> {
            if (CodecReads.decode(candidate, absolute, key.codec()) instanceof final CodecReads.Decoded.Failed failed) {
                final String expected;
                final String found;
                if (failed.failure() instanceof final XiniTypeException typed) {
                    expected = typed.expected();
                    found = typed.found();
                } else {
                    expected = "a value its codec accepts";
                    found = "value";
                }
                final Diagnostic diagnostic = Diagnostic.builder(XiniSchemaCodes.WRONG_TYPE,
                                XiniSchemaCodes.WRONG_TYPE.message(Arg.code("key", Bounded.head(absolute.toString())),
                                        Arg.text("expected", Bounded.head(expected))))
                        .note("the value was not written, because the key would not read it back")
                        .build();
                final Failure failure = Failure.of(DiagnosticList.of(List.of(diagnostic)), candidate.plan());
                throw Exceptions.type(failure, absolute, expected, found);
            }
        };
    }
}
