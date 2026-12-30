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

package de.splatgames.aether.xini.internal.call;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.call.XiniCallResult;
import de.splatgames.aether.xini.call.XiniFunction;
import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.internal.access.CallResults;
import de.splatgames.aether.xini.internal.read.JavaValueConversion;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.bind.QuantityWrites;
import de.splatgames.aether.xini.internal.failure.AccessFailures;
import de.splatgames.aether.xini.internal.live.LiveConfig;
import de.splatgames.aether.xini.internal.live.LiveTransaction;
import de.splatgames.aether.xini.internal.quantity.QuantityRecord;
import de.splatgames.aether.xini.internal.read.EntryRead;
import de.splatgames.aether.xini.internal.read.JavaTarget;
import de.splatgames.aether.xini.internal.read.ReadOutcome;
import de.splatgames.aether.xini.internal.read.TypedReads;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.internal.view.ReadView;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.Conformance;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.SecretValues;
import de.splatgames.aether.xini.model.value.XiniConversion;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import de.splatgames.aether.xini.script.ScriptForms;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Resolves {@code fn} and {@code mut fn} keys for {@link XiniSection#function(String)} and calls them.
 *
 * <p>A handle keeps the view it came from and reads that view's state at each call, so a handle of a live
 * configuration calls the current state and a handle of a snapshot the snapshot's state. Arguments are checked against
 * the signature before anything runs; the messages of the refusals name indexes, counts and types, never a value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FunctionCalls {

    /**
     * Node budget of one converted argument.
     */
    private static final int MAX_ARGUMENT_NODES = 100_000;

    /**
     * Prevents instances.
     *
     * @throws AssertionError always
     */
    private FunctionCalls() {
        throw new AssertionError("no instances");
    }

    /**
     * Opens the handle of a function below a view.
     *
     * @param view the view the path is relative to
     * @param path dotted path relative to the view
     * @return the handle
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed
     * @throws XiniMissingKeyException if nothing is defined at the path
     * @throws XiniTypeException {@code XINI5005} if the path defines no function
     * @throws XiniScriptDeniedException {@code XINI5004} if the defining file does not run its scripts
     * @throws XiniTypeException {@code XINI5006} if a parameter or the result has a type that cannot cross to Java,
     *         such as a function type or a tuple
     */
    @NotNull
    public static XiniFunction open(@NotNull final ReadView view, @NotNull final String path) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(path, "path");
        final XiniPath relative = XiniPath.parse(path);
        return openAbsolute(view, relative.isRoot() ? view.base() : view.base().resolve(relative));
    }

    /**
     * Opens the handle of a function at an absolute path, resolved in the state of a view.
     *
     * @param view the view whose state is read and whose handles the new one joins
     * @param absolute absolute path of the function
     * @return the handle
     * @throws XiniMissingKeyException if nothing is defined at the path
     * @throws XiniTypeException {@code XINI5005} if the path defines no function, {@code XINI5006} if its signature
     *         cannot cross to Java
     * @throws XiniScriptDeniedException {@code XINI5004} if the defining file does not run its scripts
     * @since 0.2.0
     */
    @NotNull
    private static XiniFunction openAbsolute(@NotNull final ReadView view, @NotNull final XiniPath absolute) {
        final PublishedState state = view.state();
        final ScriptForms.Kind kind = resolve(state, view.base(), absolute, "function");
        try {
            final FunctionSignature signature = state.scripts().signature(absolute);
            if (signature == null) {
                throw Exceptions.type(AccessFailures.notAFunction(state, absolute), absolute, "function", "key");
            }
            return new Handle(view, absolute, signature, kind == ScriptForms.Kind.MUT_FUNCTION,
                    state.scripts().isSecretFunction(absolute));
        } catch (final IllegalArgumentException noKeyType) {
            throw Exceptions.type(AccessFailures.callArguments(state, "`" + absolute
                    + "` cannot be opened from Java: " + noKeyType.getMessage()), absolute,
                    "function", "function with a type that cannot cross to Java");
        }
    }

    /**
     * Refuses a value read of a function key with {@code XINI5005}.
     *
     * @param state the state of the read
     * @param absolute absolute path the read found absent
     * @throws NullPointerException if an argument is {@code null}
     * @throws XiniTypeException {@code XINI5005} if a function is defined at the path
     */
    public static void refuseValueRead(@NotNull final PublishedState state, @NotNull final XiniPath absolute) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(absolute, "absolute");
        if (!absolute.isRoot() && ScriptQuestions.item(state, absolute) != null) {
            throw Exceptions.type(AccessFailures.notAFunction(state, absolute), absolute, "value", "function");
        }
    }

    /**
     * Resolves the function at a path or throws as {@link XiniSection#function(String)} does.
     *
     * @param state the state to resolve in
     * @param base absolute path of the view
     * @param absolute absolute path of the function
     * @param operation accessor name
     * @return the kind of the function
     * @throws XiniMissingKeyException if nothing is defined at the path
     * @throws XiniTypeException {@code XINI5005} if the path defines no function
     * @throws XiniScriptDeniedException {@code XINI5004} if the defining file does not run its scripts
     */
    @NotNull
    private static ScriptForms.Kind resolve(@NotNull final PublishedState state, @NotNull final XiniPath base,
                                            @NotNull final XiniPath absolute, @NotNull final String operation) {
        final EntryRead read = absolute.isRoot()
                ? EntryRead.absent(absolute, null, state.hasSection(absolute), false) : state.read(absolute);
        if (read.kind() != EntryRead.Kind.ABSENT) {
            throw Exceptions.type(AccessFailures.notAFunction(state, absolute), absolute, "function", "key");
        }
        final ScriptForms.Form form = absolute.isRoot() ? null : ScriptQuestions.item(state, absolute);
        if (form == null) {
            final String suggestion = absolute.isRoot() ? null : AccessFailures.suggestion(state.snapshot(), absolute);
            throw Exceptions.missingKey(AccessFailures.missingKey(
                    state, base, absolute, operation, read.isSection(), suggestion), absolute, suggestion);
        }
        final EffectiveScriptMode mode = AccessFailures.scriptMode(state, form.definition().file().resource());
        if (mode.effective() != ScriptMode.ALLOW || !state.scripts().runsScripts()) {
            throw Exceptions.scriptDenied(AccessFailures.scriptItemDenied(state, base, absolute,
                    form.definition().file().resource(), operation), absolute, mode);
        }
        return form.kind();
    }

    /**
     * Gives a Java number the numeric type of the parameter it is passed to.
     *
     * <p>A Java {@code int} becomes an XINI {@code int}; passed to a {@code long} parameter it is widened, and a
     * {@code long} that fits is narrowed to an {@code int} parameter. An integer or a float passed to a floating-point
     * parameter is taken when the parameter's type holds it exactly, as a value set on a key is. A value that does
     * not fit stays as it is and fails the conformance check that follows. Text passed to a declared type is
     * given as bare text, so that a constant name is read as the constant.
     *
     * @param value converted argument
     * @param declared parameter type
     * @return the value with the parameter's numeric type, or {@code value} itself
     */
    @NotNull
    static XiniValue widened(@NotNull final XiniValue value, @NotNull final XiniType declared) {
        final XiniType target = declared.nonOptional();
        if (value instanceof final XiniValue.Int integer && !integer.type().equals(target)) {
            if (target.kind() == XiniValueKind.FLOAT) {
                return exactReal(value, target);
            }
            try {
                return new XiniValue.Int(integer.value(), target, false, null);
            } catch (final IllegalArgumentException outOfRange) {
                return value;
            }
        }
        if (target.kind() == XiniValueKind.TYPED && value instanceof final XiniValue.Text text
                && text.type().equals(XiniType.STRING) && text.sourceText() == null) {
            // a constant name, as it stands in a file: the declaring file's type resolver reads it as the constant
            return new XiniValue.Text(text.value(), XiniType.STRING, text.value());
        }
        if (value instanceof XiniValue.Real real && !real.type().equals(target)
                && target.kind() == XiniValueKind.FLOAT) {
            return exactReal(value, target);
        }
        return value;
    }

    /**
     * Converts a number to a floating-point type if the type holds it exactly.
     *
     * @param value the number
     * @param target the floating-point type
     * @return the real value, or {@code value} itself if the conversion is not exact
     */
    @NotNull
    private static XiniValue exactReal(@NotNull final XiniValue value, @NotNull final XiniType target) {
        if (SecretValues.convert(value, target) instanceof XiniConversion.Converted(final Object carrier)
                && carrier instanceof final Number number) {
            return new XiniValue.Real(number.doubleValue(), target, false, null);
        }
        return value;
    }

    /**
     * Names the kind of a Java argument for a message, never empty and never a value.
     *
     * @param argument the argument
     * @return the simple class name, else the class name, else a kind word
     */
    @NotNull
    private static String kindOf(@NotNull final Object argument) {
        final Class<?> type = argument.getClass();
        final String simple = type.getSimpleName();
        if (!simple.isEmpty()) {
            return simple;
        }
        final String full = type.getName();
        return full.isEmpty() ? "object" : full;
    }

    /**
     * Tells whether two signatures agree in everything a caller depends on.
     *
     * <p>Parameter names are not compared: a caller passes arguments by position, so a renamed parameter keeps a
     * handle working. Secrecy is not part of a {@link FunctionSignature} of a state: a function is secret by its
     * declaration or by what it reads, which the state tells.
     *
     * @param made the signature a handle was made for
     * @param now the signature the function has now
     * @return {@code true} if both have the same parameter and result types and the same writing flag
     * @since 0.2.0
     */
    private static boolean sameShape(@NotNull final FunctionSignature made, @NotNull final FunctionSignature now) {
        return made.isMutating() == now.isMutating() && made.parameterTypes().equals(now.parameterTypes())
                && made.result().equals(now.result());
    }

    /**
     * Words a signature for a message, without its name, its parameter names or any value.
     *
     * @param signature the signature
     * @param secret whether the function is secret
     * @return the function type, prefixed by {@code secret} and {@code mut} where they apply
     * @since 0.2.0
     */
    @NotNull
    private static String shown(@NotNull final FunctionSignature signature, final boolean secret) {
        return (secret ? "secret " : "") + (signature.isMutating() ? "mut " : "")
                + signature.functionType().name();
    }

    /**
     * Handle of one function.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Handle implements XiniFunction {

        /**
         * View the handle came from.
         */
        @NotNull
        private final ReadView view;

        /**
         * Absolute path of the function.
         */
        @NotNull
        private final XiniPath path;

        /**
         * Signature at creation.
         */
        @NotNull
        private final FunctionSignature signature;

        /**
         * Parameter types at creation.
         */
        @NotNull
        private final @Unmodifiable List<XiniType> parameters;

        /**
         * Result type at creation.
         */
        @NotNull
        private final FunctionResultType result;

        /**
         * Whether the function is a {@code mut fn}.
         */
        private final boolean writing;

        /**
         * Whether the function was secret at creation.
         *
         * @since 0.2.0
         */
        private final boolean secret;

        /**
         * Creates a handle.
         *
         * @param view the view the handle came from
         * @param path absolute path of the function
         * @param signature signature at creation
         * @param writing whether the function is a {@code mut fn}
         * @param secret whether the function is secret
         * @throws IllegalArgumentException if the signature crosses no host boundary
         */
        Handle(@NotNull final ReadView view, @NotNull final XiniPath path, @NotNull final FunctionSignature signature,
               final boolean writing, final boolean secret) {
            this.secret = secret;
            this.view = view;
            this.path = path;
            this.signature = signature;
            final List<XiniType> types = new ArrayList<>(signature.parameterTypes().size());
            for (final CheckType type : signature.parameterTypes()) {
                final XiniType keyType = type.toKeyType();
                if (keyType == null) {
                    throw new IllegalArgumentException("no configuration key has the type " + type.name());
                }
                types.add(keyType);
            }
            this.parameters = List.copyOf(types);
            final FunctionResultType resultType = FunctionResultType.from(signature.result());
            if (resultType == null) {
                throw new IllegalArgumentException("no configuration key has the type " + signature.result().name());
            }
            this.result = resultType;
            this.writing = writing;
        }

        /**
         * Returns the path of the function.
         *
         * @return the absolute path
         */
        @NotNull
        @Override
        public XiniPath path() {
            return this.path;
        }

        /**
         * Returns the parameter types.
         *
         * @return the immutable parameter types
         */
        @NotNull
        @Override
        public @Unmodifiable List<XiniType> parameterTypes() {
            return this.parameters;
        }

        /**
         * Returns the result type.
         *
         * @return the result type
         */
        @NotNull
        @Override
        public FunctionResultType resultType() {
            return this.result;
        }

        /**
         * Tells whether the function writes.
         *
         * @return {@code true} for a {@code mut fn}
         */
        @Override
        public boolean isWriting() {
            return this.writing;
        }

        /**
         * Calls the function and converts its value.
         *
         * @param <T> type of the value
         * @param resultType class of the value
         * @param arguments arguments in parameter order
         * @return the value, the real one for a secret function
         * @throws NullPointerException if {@code resultType} or the array is {@code null}
         * @throws XiniException for every refusal and failure the interface names
         * @throws IllegalStateException if a writing function is called inside a change of its configuration, or a run
         *                               that promised a value delivered none
         */
        @NotNull
        @Override
        public <T> T call(@NotNull final Class<T> resultType, @NotNull final Object... arguments) {
            Objects.requireNonNull(resultType, "resultType");
            Objects.requireNonNull(arguments, "arguments");
            try {
                return this.typed(resultType, arguments);
            } catch (final XiniException failure) {
                throw this.remembered(failure);
            }
        }

        /**
         * Calls the function and converts its value, for {@link #call(Class, Object...)}.
         *
         * @param <T> type of the value
         * @param resultType class of the value
         * @param arguments arguments in parameter order
         * @return the value, the real one for a secret function
         * @throws XiniException for every refusal and failure the interface names
         * @throws IllegalStateException if a run that promised a value delivered none
         * @since 0.2.0
         */
        @NotNull
        private <T> T typed(@NotNull final Class<T> resultType, @NotNull final Object[] arguments) {
            final PublishedState state = this.view.state();
            final QuantityRecord<?> record = state.quantityRecords().find(resultType);
            final JavaTarget<T> target = record == null ? ReadView.target(resultType) : null;
            final String expected = record == null ? Objects.requireNonNull(target, "target").expected()
                    : record.typeName();
            resolve(state, this.view.base(), this.path, "call");
            this.requireCurrent(state);
            final XiniType valueType = this.result.valueType();
            if (valueType == null || valueType.isOptional()) {
                throw this.resultFault(state, new ReadOutcome.Fault<>(XiniAccessCodes.TYPE_MISMATCH,
                        expected, this.result.name(), "", false, null));
            }
            final Ran ran = this.run(state, arguments);
            final XiniValue value = Objects.requireNonNull(ran.value(), "value");
            final XiniValue revealed = SecretValues.unmask(value);
            if (record != null) {
                return this.registered(state, record, resultType, revealed);
            }
            final ReadOutcome<T> read = TypedReads.read(EntryRead.value(this.path, null, revealed, false, false),
                    Objects.requireNonNull(target, "target"), TypedReads.Shape.SCALAR, false);
            if (read instanceof final ReadOutcome.Value<T> converted) {
                return converted.value();
            }
            if (read instanceof final ReadOutcome.Fault<T> fault) {
                throw this.resultFault(state, fault);
            }
            throw new IllegalStateException("a call delivered no convertible value");
        }

        /**
         * Calls the function.
         *
         * @param arguments arguments in parameter order
         * @return the value, masked for a secret function, or {@code null}
         * @throws NullPointerException if the array is {@code null}
         * @throws XiniException for every refusal and failure the interface names
         * @throws IllegalStateException if a writing function is called inside a change of its configuration
         */
        @Nullable
        @Override
        public XiniValue call(@NotNull final Object... arguments) {
            Objects.requireNonNull(arguments, "arguments");
            try {
                return this.run(this.view.state(), arguments).shown();
            } catch (final XiniException failure) {
                throw this.remembered(failure);
            }
        }

        /**
         * Records a failure as one of the transaction this handle belongs to, so that {@code tryEdit} reports it.
         *
         * @param failure the failure of a call
         * @return the same failure
         * @since 0.2.0
         */
        @NotNull
        private XiniException remembered(@NotNull final XiniException failure) {
            if (this.view.root() instanceof final LiveTransaction transaction) {
                transaction.remember(failure);
            }
            return failure;
        }

        /**
         * Calls the function without throwing for a refusal or a failure.
         *
         * @param arguments arguments in parameter order
         * @return the outcome
         * @throws NullPointerException if the array is {@code null}
         * @throws IllegalStateException if a writing function is called inside a change of its configuration
         */
        @NotNull
        @Override
        public XiniCallResult tryCall(@NotNull final Object... arguments) {
            Objects.requireNonNull(arguments, "arguments");
            final PublishedState state = this.view.state();
            try {
                final Ran ran = this.run(state, arguments);
                return CallResults.completed(ran.shown(), ran.stats(), ran.written());
            } catch (final XiniScriptFailedException failed) {
                return CallResults.failed(failed, ScriptStats.none());
            } catch (final XiniException refused) {
                return CallResults.failed(refused, ScriptStats.none());
            }
        }

        /**
         * Reads the result as a record registered for a quantity type.
         *
         * @param <T> record class
         * @param state the state called
         * @param record the registration
         * @param type the requested class
         * @param value the revealed result
         * @return the record
         * @throws XiniTypeException if the result is no quantity of the registered type or its count does not fit
         */
        @NotNull
        private <T> T registered(@NotNull final PublishedState state, @NotNull final QuantityRecord<?> record,
                                 @NotNull final Class<T> type, @NotNull final XiniValue value) {
            if (value instanceof final XiniValue.Quantity quantity && record.holds(quantity.value().type())) {
                try {
                    return type.cast(record.create(quantity.value().toBigInteger()));
                } catch (final ArithmeticException tooLarge) {
                    throw this.resultFault(state, new ReadOutcome.Fault<>(XiniAccessCodes.NOT_REPRESENTABLE,
                            record.typeName(), value.type().name(), "", false, null));
                }
            }
            throw this.resultFault(state, new ReadOutcome.Fault<>(XiniAccessCodes.TYPE_MISMATCH, record.typeName(),
                    value.type().name(), "", false, null));
        }

        /**
         * Builds the exception of a result that cannot satisfy the typed read.
         *
         * @param state the state called
         * @param fault the conversion fault
         * @return the exception, which names the file that defines the function
         */
        @NotNull
        private XiniTypeException resultFault(@NotNull final PublishedState state,
                                              @NotNull final ReadOutcome.Fault<?> fault) {
            final ScriptForms.Form form = Objects.requireNonNull(ScriptQuestions.item(state, this.path), "form");
            return Exceptions.type(AccessFailures.resultFault(state, this.path,
                    form.definition().file().resource(), "call", fault), this.path, fault.expected(), fault.found());
        }

        /**
         * Checks the state and the arguments, then runs the call.
         *
         * @param state the state to call
         * @param arguments arguments in parameter order
         * @return what the call delivered
         * @throws XiniException for every refusal and failure the interface names
         * @throws IllegalStateException if a writing function is called inside a change of its configuration
         * @throws XiniException {@code XINI5011} for a fault of the executor other than a rejected argument
         */
        @NotNull
        private Ran run(@NotNull final PublishedState state, @NotNull final Object[] arguments) {
            resolve(state, this.view.base(), this.path, "call");
            this.requireCurrent(state);
            final List<XiniValue> values = this.arguments(state, arguments);
            final boolean secret = state.scripts().isSecretFunction(this.path);
            final ScriptOutcome outcome;
            final List<XiniPath> written;
            if (this.writing) {
                final ScriptCalls.Written call;
                if (this.view.root() instanceof final LiveTransaction transaction) {
                    call = transaction.config().callJoined(transaction,
                            current -> transaction.whileCalling(() -> this.invoke(current, values)));
                } else if (this.view.root() instanceof final LiveConfig live) {
                    call = live.callWriting(this.path, state.scripts().deadline(),
                            current -> this.invoke(current, values));
                } else {
                    throw Exceptions.writeNotAllowed(AccessFailures.writeNotAllowed(state, this.path,
                            "a snapshot cannot be changed"), this.path,
                            XiniScriptDeniedException.Reason.IMMUTABLE_SNAPSHOT);
                }
                final ScriptFailure refusal = call.refusal();
                if (refusal != null) {
                    throw this.failed(state, secret ? refusal.redacted() : refusal);
                }
                outcome = Objects.requireNonNull(call.outcome(), "outcome");
                written = call.written();
            } else {
                outcome = this.view.root() instanceof final LiveTransaction transaction
                        ? transaction.whileCalling(() -> this.invoke(state, values))
                        : this.invoke(state, values);
                written = List.of();
            }
            return switch (outcome) {
                case final ScriptOutcome.Value value -> new Ran(value.value(), secret || value.isSecret(),
                        value.stats(), written);
                case final ScriptOutcome.Nothing nothing -> new Ran(null, false, nothing.stats(), written);
                case final ScriptOutcome.Trapped trapped -> throw this.trapped(state, trapped.failure(), secret);
                case final ScriptOutcome.ReturnedError error -> throw this.failed(state,
                        AccessFailures.returnedError(this.path, error.error(), secret || error.isSecret()));
            };
        }

        /**
         * Runs the function against one state.
         *
         * <p>A writing function runs against the state current when it holds the writer lock; a function that a
         * change in between redeclared is refused, as a call of the changed function would be.
         *
         * @param state the state to run against
         * @param values converted arguments
         * @return the outcome of the run
         * @throws XiniTypeException {@code XINI5006} if the executor rejects the arguments, {@code XINI5005} if the
         *                           key is no function any more, {@code XINI5013} if the function changed its signature
         * @throws XiniException {@code XINI5011} for another fault of the executor
         * @throws IllegalStateException if the calling thread evaluates this configuration already
         */
        @NotNull
        private ScriptOutcome invoke(@NotNull final PublishedState state, @NotNull final List<XiniValue> values) {
            this.requireCurrent(state);
            if (state.scripts().isEvaluatingHere()) {
                throw new IllegalStateException("a function cannot be called while the calling thread evaluates this"
                        + " configuration, such as from a function of the host; call it after the evaluation");
            }
            try {
                return state.scripts().call(this.path, values);
            } catch (final IllegalArgumentException rejected) {
                throw this.refused(state, "the arguments of `" + this.path + "` do not fit its parameters");
            } catch (final RuntimeException fault) {
                throw Exceptions.internal(AccessFailures.executorFault(state, this.path));
            }
        }

        /**
         * Builds the exception of a trapped run.
         *
         * <p>A run the host did not let write its keys is a refusal, {@code XINI5009}; every other trap is a failure
         * of the script.
         *
         * @param state the state called
         * @param failure the failure of the run
         * @param secret whether the function is secret
         * @return the exception
         */
        @NotNull
        private XiniException trapped(@NotNull final PublishedState state, @NotNull final ScriptFailure failure,
                                      final boolean secret) {
            if (failure.kind() == ScriptFailure.Kind.WRITE_NOT_GRANTED) {
                return Exceptions.writeNotAllowed(AccessFailures.writeNotAllowed(state, this.path,
                        "the host did not grant writing `" + this.path + '`'), this.path,
                        XiniScriptDeniedException.Reason.WRITE_NOT_GRANTED);
            }
            return this.failed(state, secret ? failure.redacted() : failure);
        }

        /**
         * Builds the exception of a failed run.
         *
         * @param state the state called
         * @param failure the failure, redacted for a secret function
         * @return the exception
         */
        @NotNull
        private XiniScriptFailedException failed(@NotNull final PublishedState state,
                                                 @NotNull final ScriptFailure failure) {
            return Exceptions.scriptFailed(AccessFailures.scriptFailed(state, this.view.base(), this.path,
                    "call", failure), this.path, failure);
        }

        /**
         * Converts and checks the arguments.
         *
         * @param state the state called
         * @param arguments arguments in parameter order
         * @return the converted arguments, {@code null} for {@code None} of an optional parameter
         * @throws XiniTypeException {@code XINI5006} for a wrong count or an argument that does not fit
         */
        @NotNull
        private List<XiniValue> arguments(@NotNull final PublishedState state, @NotNull final Object[] arguments) {
            final int expected = this.parameters.size();
            if (arguments.length != expected) {
                throw this.refused(state, '`' + this.path.toString() + "` expects " + expected
                        + (expected == 1 ? " argument" : " arguments"));
            }
            final ScriptForms.Form form = Objects.requireNonNull(ScriptQuestions.item(state, this.path), "form");
            final TypeTable table = state.evaluator().get(XiniScriptQueries.TYPE_TABLE, state.snapshot().load());
            final TypeResolver resolver = table.resolver(form.definition().file().resource());
            final List<XiniValue> values = new ArrayList<>(expected);
            for (int index = 0; index < expected; index++) {
                final XiniType declared = this.parameters.get(index);
                Object argument = arguments[index];
                if (argument == null) {
                    if (declared.isOptional()) {
                        // None of an optional parameter
                        values.add(null);
                        continue;
                    }
                    throw this.refused(state, this.mismatch(index, declared, "null"));
                }
                if (argument instanceof final XiniValue.Secret secret) {
                    // the executor needs the real value; no message ever shows it
                    argument = SecretValues.reveal(secret);
                }
                final TypeTable.StructType struct = argument instanceof Record && !(argument instanceof XiniValue)
                        && state.quantityRecords().find(argument.getClass()) == null
                        ? StructArguments.structOf(table, this.signature.parameterTypes().get(index)) : null;
                final XiniValue converted;
                try {
                    converted = struct != null
                            ? StructArguments.convert(state, table, resolver, (Record) argument, struct,
                            MAX_ARGUMENT_NODES)
                            : QuantityWrites.argument(state, argument, declared, MAX_ARGUMENT_NODES);
                } catch (final JavaValueConversion.UnpairedText unpaired) {
                    throw this.refused(state, "argument " + (index + 1) + " of `" + this.path
                            + "` holds half of a surrogate pair");
                } catch (final IllegalArgumentException | IllegalStateException | NullPointerException unsupported) {
                    throw this.refused(state, this.mismatch(index, declared, kindOf(argument)));
                }
                final Conformance conformance = LiteralClassifier.conform(widened(converted, declared), declared,
                        StructArguments.resolverOf(table, this.signature.parameterTypes().get(index), resolver),
                        Cancellation.NONE);
                if (!conformance.conforms()) {
                    throw this.refused(state, this.mismatch(index, declared, converted.type().name()));
                }
                values.add(conformance.value());
            }
            return values;
        }

        /**
         * Words the refusal of one argument.
         *
         * @param index zero-based index of the argument
         * @param declared type of the parameter
         * @param found kind of what was passed, never a value
         * @return the message
         */
        @NotNull
        private String mismatch(final int index, @NotNull final XiniType declared, @NotNull final String found) {
            return "argument " + (index + 1) + " of `" + this.path + "` must be " + declared.name() + ", found "
                    + found;
        }

        /**
         * Builds the {@code XINI5006} refusal.
         *
         * @param state the state called
         * @param detail the complete sentence, with counts, indexes and types, never a value
         * @return the exception
         */
        @NotNull
        private XiniTypeException refused(@NotNull final PublishedState state, @NotNull final String detail) {
            return Exceptions.type(AccessFailures.callArguments(state, detail), this.path, "arguments",
                    "other arguments");
        }

        /**
         * Tells whether the function at the path still has the signature of this handle.
         *
         * @return {@code false} when the key is gone, no function, denied or of another signature
         * @since 0.2.0
         */
        @Override
        public boolean isCurrent() {
            final PublishedState state = this.view.state();
            try {
                resolve(state, this.view.base(), this.path, "call");
            } catch (final XiniException notCallable) {
                return false;
            }
            final FunctionSignature now = state.scripts().signature(this.path);
            return now != null && sameShape(this.signature, now)
                    && this.secret == state.scripts().isSecretFunction(this.path);
        }

        /**
         * Returns a handle for the function now at the path, in the same view.
         *
         * @return the new handle
         * @throws XiniException as {@link XiniSection#function(String)} throws
         * @since 0.2.0
         */
        @NotNull
        @Override
        public XiniFunction renew() {
            return openAbsolute(this.view, this.path);
        }

        /**
         * Refuses a call when the function at the path is no function any more or has another signature.
         *
         * @param state the state of the call
         * @throws XiniTypeException {@code XINI5005} if the path defines no function, {@code XINI5013} if the function
         *                           has another signature than this handle
         * @since 0.2.0
         */
        private void requireCurrent(@NotNull final PublishedState state) {
            final FunctionSignature now = state.scripts().signature(this.path);
            if (now == null) {
                throw Exceptions.type(AccessFailures.notAFunction(state, this.path), this.path, "function", "key");
            }
            final boolean secretNow = state.scripts().isSecretFunction(this.path);
            if (!sameShape(this.signature, now) || this.secret != secretNow) {
                final String before = shown(this.signature, this.secret);
                final String after = shown(now, secretNow);
                throw Exceptions.type(AccessFailures.signatureChanged(state, this.path, before, after), this.path,
                        before, after);
            }
        }

        /**
         * Describes the handle without any value.
         *
         * @return the path and the kind
         */
        @NotNull
        @Override
        public String toString() {
            return "XiniFunction[" + this.path + (this.writing ? ", writing]" : "]");
        }
    }

    /**
     * What a call that ran delivered.
     *
     * @param value the revealed value, or {@code null} for none
     * @param secret whether the function is secret
     * @param stats work the run used
     * @param written paths a writing call changed, empty for every other call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Ran(@Nullable XiniValue value, boolean secret, @NotNull ScriptStats stats,
                       @NotNull @Unmodifiable List<XiniPath> written) {

        /**
         * Returns the value as the non-typed forms show it.
         *
         * @return the value, masked for a secret function, or {@code null}
         */
        @Nullable
        XiniValue shown() {
            final XiniValue delivered = this.value;
            if (delivered == null) {
                return null;
            }
            return this.secret && !(delivered instanceof XiniValue.Secret) ? XiniValue.secret(delivered) : delivered;
        }
    }
}
