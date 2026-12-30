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

package de.splatgames.aether.xini.runtime.compile;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.backend.ScriptBackend;
import de.splatgames.aether.xini.runtime.backend.ScriptEnvironment;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.CallOutcome;
import de.splatgames.aether.xini.runtime.value.Charges;
import de.splatgames.aether.xini.runtime.value.StructuralTexts;
import de.splatgames.aether.xini.runtime.value.Values;
import de.splatgames.aether.xini.runtime.value.VariantTypes;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.CheckedScript;
import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Compiles checked script bodies and functions to Java closures.
 *
 * <p>A backend belongs to one load: it keeps what it has compiled, and its {@link CompileSource} answers for the items
 * of that load. Everything a compiled body needs is resolved while it is compiled, so running it asks the source for
 * nothing. That includes the functions a body calls, directly or through others: they are compiled with the first body
 * that reaches them and shared by all later ones. A compilation that fails adds nothing, and the backend stays usable.
 *
 * <h2>Compiling and running a body</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=compileScriptBody :
 * final ClosureBackend backend = ClosureBackend.create(source);
 * final CompiledScript script = backend.compileBody(body, "server.port", false, false);
 * return script;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Results</h2>
 * A script of the type {@code ()} and an absent optional value both evaluate to {@code null}. An operation that fails
 * throws {@link XiniTrap} with its own location. Exceeded limits and cancellation leave evaluation as the framework's
 * {@link de.splatgames.aether.nodes.runtime.EvaluationAbort}.
 *
 * <h2>Charges</h2>
 * Charges are part of the language and do not depend on how the code is compiled. A call of a function, a method or a
 * closure evaluates its arguments from left to right, the receiver of a method first, enters one call level, charges
 * one step and then runs the body; the level is given back when the call ends. Each evaluation of a closure expression
 * charges one allocation unit and one more per captured local before the closure exists. Each turn of a loop that runs
 * charges one step before its body. A new list, tuple, struct, enum variant, {@code Some}, {@code Ok} or {@code Err}
 * charges one unit and one more per element, a new map one and two more per written entry, each after its parts are
 * evaluated. The pair a {@code for} over a map binds is such a tuple; {@code None} and {@code ()} cost nothing.
 * Comparing and joining strings charges what {@link Values} says, in a pattern as with the operator. A string
 * with embedded expressions charges the length of its text after the last part is evaluated and before the text is
 * built. Finding a key charges the steps of {@link Charges#keySteps(Object)} before the search: reading {@code m[k]}
 * finds one key, a new map one per written entry, and an assignment every key of its path, an assignment with an
 * operator every key twice. An assignment to a part of a variable charges the units of
 * {@link Charges#changeUnits(Object)} for every container on its path, after its value is evaluated and the containers
 * are found. Everything else is free, the name of a function used as a value included.
 *
 * <h2>Native stack</h2>
 * Compiled code runs on the Java stack. Besides the call depth of the execution limits, an evaluation may have at most
 * {@link #MAX_ACTIVE_LEVELS} nested expressions and statements active, summed over all active calls and over the bodies
 * of computed keys that reads evaluate inside each other; such a body counts a few levels more than its height, for the
 * frames of the read. The environment's {@link ScriptEnvironment#levels()} holds the sum. With the default call depth
 * no script reaches that bound. Beyond it evaluation ends with
 * {@link de.splatgames.aether.xini.runtime.diagnostic.NestingLimitExceeded}. A thread that evaluates scripts needs a
 * stack of 64 MiB to be safe up to the bound.
 *
 * <h2>Thread safety</h2>
 * A backend is thread-safe; compilations of one backend run one after the other, and the source answers while the
 * others wait. The source therefore must not need a compilation of the same backend; {@link CompileSource} has the
 * rule. Compiled code is immutable, takes no lock and may run on many threads at once, each with its own execution
 * context.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see UnsupportedFormException
 */
@ApiStatus.Experimental
public final class ClosureBackend implements ScriptBackend {

    /**
     * Largest number of nested expressions and statements that one evaluation may have active, summed over all active
     * calls.
     */
    public static final int MAX_ACTIVE_LEVELS = 100_000;

    /**
     * Levels a body counts besides its height whenever it is evaluated: they stand for the Java frames between the
     * read of a computed key and the code of that key's body.
     *
     * <p>Measured in the interpreter, one nested read with its environment and the smallest body takes about 1,260
     * bytes of stack, less than three of the 513-byte levels the stack of 64 MiB is planned for; the fourth level is
     * room for the frames of an environment that keeps computed values.
     */
    static final int EVALUATION_LEVELS = 4;

    /**
     * Guards the source and everything compiled so far.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Supplier of functions, constants and layouts.
     */
    @NotNull
    private final CompileSource source;

    /**
     * Linked functions and methods, complete with everything they call.
     */
    @NotNull
    private final Map<Record, Target> functions = new HashMap<>();

    /**
     * Writers of structural texts, which read each declared type of the load once.
     *
     * @since 0.2.0
     */
    @NotNull
    private final StructuralTexts texts = new StructuralTexts();

    /**
     * Whether the thread that holds the lock is compiling.
     */
    private boolean compiling;

    /**
     * Creates a backend.
     *
     * @param source supplier of functions, constants and layouts
     */
    private ClosureBackend(@NotNull final CompileSource source) {
        this.source = source;
    }

    /**
     * Creates the backend of one load.
     *
     * @param source supplier of functions, constants and layouts
     * @return a backend that has compiled nothing yet
     * @throws NullPointerException if {@code source} is {@code null}
     */
    @NotNull
    public static ClosureBackend create(@NotNull final CompileSource source) {
        // A script needs these first in the middle of a run, where the stack may end in their initialisers.
        Objects.requireNonNull(LoopJump.BREAK, "break");
        Objects.requireNonNull(ReturnJump.INSTANCE, "return");
        return new ClosureBackend(Objects.requireNonNull(source, "source"));
    }

    /**
     * Returns the stable name of this backend.
     *
     * @return {@code closure}
     */
    @NotNull
    @Override
    public String name() {
        return "closure";
    }

    /**
     * Compiles the body of a computed value.
     *
     * <p>The result has the type of the body. Evaluation charges nothing for the body itself, only for what it does.
     * The two flags are verdicts of the caller, and the script returns them unchanged. An error that the {@code ?} of
     * the body does not handle is reported with the subject and the error itself.
     *
     * <p>If the result is secret, every {@link XiniTrap} leaves the evaluation redacted, whichever operation or called
     * function raised it: it keeps its code, its location and its calls, and its message is the summary of the code.
     * Any other message may contain a value the result is computed from. The cause of a failed host function stays
     * attached for the trusted caller, which must not show it; the executor drops it.
     *
     * @param body checked body without errors
     * @param subject text that names the computed value in messages, usually its path
     * @param secret whether the result must be treated as secret
     * @param volatileResult whether the result may differ between two evaluations of one load
     * @return the compiled script
     * @throws NullPointerException if {@code body} or {@code subject} is {@code null}
     * @throws UnsupportedFormException if the body or a function it reaches uses a form this backend cannot compile
     * @throws IllegalStateException if the source of this backend calls it while it answers this backend
     * @throws IllegalArgumentException if a tree contains an error, is deeper than the type checker allows, binds
     *         more locals than a frame can hold, or has a result that is neither {@code ()} nor a value a
     *         configuration key can have
     */
    @NotNull
    public CompiledScript compileBody(@NotNull final CheckedBody body, @NotNull final String subject,
                                      final boolean secret, final boolean volatileResult) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(subject, "subject");
        synchronized (this.lock) {
            final Linker linker = this.begin();
            try {
                final Unit unit = Expressions.compile(body.body(), subject, linker);
                final XiniType type = unit.result().toKeyType();
                if (type == null && unit.result().form() != CheckType.Form.UNIT && unit.carrier() != null) {
                    throw new IllegalArgumentException("no configuration key has the type " + unit.result().name());
                }
                linker.link();
                linker.publish();
                // constructed last: its final fields make the linked code visible to every thread that gets the script
                return new Body(unit, type, this.source.variants(unit.result()), body.body().span(), secret,
                        volatileResult, null);
            } finally {
                this.compiling = false;
            }
        }
    }

    /**
     * Compiles the body of a check, whose result is a verdict.
     *
     * <p>A body of type {@code bool} passes when it is {@code true}; a body of type {@code Result<(), E>} passes when
     * it is {@code Ok(())}. A passing check evaluates to the boolean {@code true}. {@code false} raises the trap
     * {@code XINI3022} with the message {@code the check is false}, and {@code Err(error)} raises it with the text of
     * the error, cut at 1,024 characters, or the name of its type if it has no text. Both traps lie at the body.
     * Every other trap leaves the check as it would leave a computed value, and a secret check redacts each one.
     *
     * @param body checked body without errors, of type {@code bool} or {@code Result<(), E>}
     * @param subject text that names the check in messages, usually its path
     * @param secret whether the check reads a secret and must not show what it computed
     * @return the compiled check
     * @throws NullPointerException if {@code body} or {@code subject} is {@code null}
     * @throws UnsupportedFormException if the body or a function it reaches uses a form this backend cannot compile
     * @throws IllegalStateException if the source of this backend calls it while it answers this backend
     * @throws IllegalArgumentException if a tree contains an error, is deeper than the type checker allows, binds
     *         more locals than a frame can hold, or has a result that is neither {@code bool} nor a {@code Result}
     *         whose value is {@code ()}
     */
    @NotNull
    public CompiledScript compileCheck(@NotNull final CheckedBody body, @NotNull final String subject,
                                       final boolean secret) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(subject, "subject");
        synchronized (this.lock) {
            final Linker linker = this.begin();
            try {
                final Unit unit = Expressions.compile(body.body(), subject, linker);
                final CheckType result = unit.result();
                final boolean verdict = result.form() == CheckType.Form.RESULT
                        ? result.arguments().get(0).form() == CheckType.Form.UNIT
                        : XiniType.BOOLEAN.equals(result.toKeyType());
                if (!verdict || unit.carrier() == null) {
                    throw new IllegalArgumentException("a check cannot have the type " + result.name());
                }
                linker.link();
                linker.publish();
                // constructed last: its final fields make the linked code visible to every thread that gets the script
                return new Body(unit, XiniType.BOOLEAN, VariantTypes.NONE, body.body().span(), secret, false,
                        subject);
            } finally {
                this.compiling = false;
            }
        }
    }

    /**
     * Compiles a function for calls from the host.
     *
     * <p>Arguments and result are configuration values. A call converts the arguments, then charges as a call inside a
     * script does. {@code ()} and an absent optional value come back as {@link CallOutcome#nothing()}. A function whose
     * result is a {@code Result<T, E>} gives its {@code Ok} value as {@code T} does and its {@code Err} value as
     * {@link CallOutcome#error}. The guest stack of a trap names the function, without a location, because no script
     * text calls it.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=compileScriptFunction :
     * final ClosureBackend backend = ClosureBackend.create(source);
     * final CompiledFunction compiled = backend.compileFunction(function);
     * return compiled;
     * }
     * <!-- @formatter:on -->
     *
     * @param function accepted {@code fn} item
     * @return the compiled function
     * @throws NullPointerException if {@code function} is {@code null}
     * @throws UnsupportedFormException if the function or one it reaches uses a form this backend cannot compile
     * @throws IllegalStateException if the source of this backend calls it while it answers this backend
     * @throws IllegalArgumentException if the item is no {@code fn}, if a parameter has a type no configuration key can
     *         have, if the result is neither {@code ()} nor of such a type nor a {@code Result} of them whose error
     *         is a value, or for a tree that {@link #compileBody} refuses as well
     */
    @NotNull
    public CompiledFunction compileFunction(@NotNull final XiniSymbol.Item function) {
        Objects.requireNonNull(function, "function");
        if (function.kind() != ItemKind.FN) {
            throw new IllegalArgumentException("only an fn item can be compiled: " + function.kind());
        }
        synchronized (this.lock) {
            final Linker linker = this.begin();
            try {
                final Target target = linker.target(function);
                final Border border = new Border(target.signature(), this.source);
                linker.link();
                linker.publish();
                // constructed last, for the same reason as a body
                return new Function(target, border);
            } finally {
                this.compiling = false;
            }
        }
    }

    /**
     * Compiles a function that a key of a section defines, a {@code fn} or a {@code mut fn}, for calls from the host.
     *
     * <p>The function is compiled as a call such as {@code self.helper(2)} compiles it, once per definition, so a call
     * from the host and a call from a script share one compiled body. Arguments, result, charges and the guest stack of
     * a trap behave as for {@link #compileFunction(XiniSymbol.Item)}. A {@code mut fn} runs on the environment of the
     * call, which collects its writes; its signature reports {@link FunctionSignature#isMutating()}, so a host that
     * grants no write refuses the call before it runs.
     *
     * @param function checked script of the function, with a function type and without errors
     * @param mutating whether the definition is a {@code mut fn}
     * @return the compiled function
     * @throws NullPointerException if {@code function} is {@code null}
     * @throws UnsupportedFormException if the function or one it reaches uses a form this backend cannot compile
     * @throws IllegalStateException if the source of this backend calls it while it answers this backend
     * @throws IllegalArgumentException if the script is no function, if a parameter has a type no configuration key
     *         can have, if the result is neither {@code ()} nor of such a type nor a {@code Result} of them whose error
     *         is a value, or for a tree that {@link #compileBody} refuses as well
     */
    @NotNull
    public CompiledFunction compileFunction(@NotNull final CheckedScript function, final boolean mutating) {
        Objects.requireNonNull(function, "function");
        synchronized (this.lock) {
            final Linker linker = this.begin();
            try {
                final Target target = linker.target(function);
                final FunctionSignature signature = target.signature();
                final Border border = new Border(signature, this.source);
                linker.link();
                linker.publish();
                // constructed last, for the same reason as a body
                final Function compiled = new Function(target, border);
                return mutating ? new Mutating(compiled, signature.withMutating(true)) : compiled;
            } finally {
                this.compiling = false;
            }
        }
    }

    /**
     * Compiles the initializer of a constant.
     *
     * <p>Unlike a body, the initializer may have any type, a tuple included: its value stays in the form compiled code
     * holds it and is handed to later compilations through {@link CompileSource#constantCarrier}. An initializer
     * names no key, so its environment only supplies the limits of the run.
     *
     * @param initializer checked initializer without errors
     * @return the compiled initializer
     * @throws NullPointerException if {@code initializer} is {@code null}
     * @throws UnsupportedFormException if the initializer or a function it reaches uses a form this backend cannot
     *         compile
     * @throws IllegalStateException if the source of this backend calls it while it answers this backend
     * @throws IllegalArgumentException for a tree that {@link #compileBody} refuses as well
     */
    @NotNull
    public CompiledConstant compileConstant(@NotNull final CheckedBody initializer) {
        Objects.requireNonNull(initializer, "initializer");
        synchronized (this.lock) {
            final Linker linker = this.begin();
            try {
                final Unit unit = Expressions.compile(initializer.body(), "const", linker);
                linker.link();
                linker.publish();
                // constructed last, for the same reason as a body
                return new CompiledConstant(unit);
            } finally {
                this.compiling = false;
            }
        }
    }

    /**
     * Begins a compilation while the lock is held; the caller takes {@link #compiling} back when it ends.
     *
     * <p>The lock lets the thread that holds it in again, and that thread runs foreign code only inside the source. So
     * a compilation that meets another one was asked for by the source.
     *
     * @return linker of the new compilation
     * @throws IllegalStateException if the source asks for a compilation while it answers this backend
     */
    @NotNull
    private Linker begin() {
        if (this.compiling) {
            throw new IllegalStateException("a compile source must not call the backend that asks it");
        }
        this.compiling = true;
        return new Linker(this.source, this.functions, this.texts);
    }

    /**
     * Converts a type of a function's signature for the border to the host.
     *
     * @param type parameter or result type
     * @return the type of the configuration value
     * @throws IllegalArgumentException if no configuration key can have the type
     */
    @NotNull
    private static XiniType keyType(@NotNull final CheckType type) {
        final XiniType keyType = type.toKeyType();
        if (keyType == null) {
            throw new IllegalArgumentException("no configuration key has the type " + type.name());
        }
        return keyType;
    }

    /**
     * Describes the backend without naming anything it has compiled.
     *
     * @return the type name and {@link #name()}
     */
    @NotNull
    @Override
    public String toString() {
        return "ClosureBackend[" + this.name() + ']';
    }

    /**
     * A compiled body at the border between run-time values and configuration values.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Body implements CompiledScript {

        /**
         * Compiled code.
         */
        @NotNull
        private final Unit unit;

        /**
         * Type of the configuration value, or {@code null} for a result that is none.
         */
        @Nullable
        private final XiniType type;

        /**
         * Layouts for the conversion of the result.
         */
        @NotNull
        private final VariantTypes variants;

        /**
         * Location of the whole body, where a result that cannot leave the script is reported.
         */
        @NotNull
        private final Span span;

        /**
         * Whether the result must be treated as secret.
         */
        private final boolean secret;

        /**
         * Whether the result may differ between evaluations.
         */
        private final boolean volatileResult;

        /**
         * Text that names the check whose verdict this body computes, or {@code null} for a computed value.
         */
        @Nullable
        private final String check;

        /**
         * Creates a compiled body.
         *
         * @param unit compiled code
         * @param type type of the configuration value, or {@code null} for a result that is none
         * @param variants layouts for the conversion of the result
         * @param span location of the body
         * @param secret whether the result must be treated as secret
         * @param volatileResult whether the result may differ between evaluations
         * @param check text that names the check whose verdict the body computes, or {@code null} for a computed value
         */
        private Body(@NotNull final Unit unit, @Nullable final XiniType type, @NotNull final VariantTypes variants,
                     @NotNull final Span span, final boolean secret, final boolean volatileResult,
                     @Nullable final String check) {
            this.unit = unit;
            this.type = type;
            this.variants = variants;
            this.span = span;
            this.secret = secret;
            this.volatileResult = volatileResult;
            this.check = check;
        }

        /**
         * Runs the body in a fresh frame and converts its result.
         *
         * @param context active execution context
         * @param environment operations the host offers
         * @return the configuration value, or {@code null} for {@code ()} and for an absent optional value
         * @throws NullPointerException if an argument is {@code null}
         * @throws XiniTrap if an operation of the script fails, redacted if the result is secret
         * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if a limit is exceeded or evaluation is cancelled
         */
        @Nullable
        @Override
        public XiniValue evaluate(@NotNull final ExecutionContext context,
                                  @NotNull final ScriptEnvironment environment) {
            Objects.requireNonNull(context, "context");
            Objects.requireNonNull(environment, "environment");
            try {
                return this.run(context, environment);
            } catch (final XiniTrap trap) {
                throw this.secret ? redacted(trap) : trap;
            }
        }

        /**
         * Runs the body in a fresh frame and converts its result. A trap shows what the failing operation shows.
         *
         * <p>The body counts its height and {@link #EVALUATION_LEVELS} on the counter of the environment, on top of
         * the bodies whose reads have led to it, and gives them back however it ends.
         *
         * @param context active execution context
         * @param environment operations the host offers
         * @return the configuration value, or {@code null} for {@code ()} and for an absent optional value
         * @throws XiniTrap if an operation of the script fails
         * @throws de.splatgames.aether.xini.runtime.diagnostic.NestingLimitExceeded if the active levels of the
         *         evaluation would exceed {@link #MAX_ACTIVE_LEVELS}
         * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if a limit is exceeded or evaluation is cancelled
         */
        @Nullable
        private XiniValue run(@NotNull final ExecutionContext context,
                              @NotNull final ScriptEnvironment environment) {
            final Run run = new Run(environment);
            final int levels = this.unit.height() + EVALUATION_LEVELS;
            run.enter(levels, context);
            final Frame frame;
            try {
                frame = this.unit.open(run);
                this.unit.execute(frame, context);
            } finally {
                run.leave(levels);
            }
            if (this.check != null) {
                return this.verdict(context, this.check, frame);
            }
            if (this.type == null) {
                return null;
            }
            final Object result = Objects.requireNonNull(this.unit.carrier(), "carrier").returned(frame);
            try {
                return Values.toModel(context, result, this.type, this.variants);
            } catch (final XiniTrap trap) {
                throw trap.at(this.span);
            }
        }

        /**
         * Judges the result of a check.
         *
         * @param context active execution context
         * @param subject text that names the check
         * @param frame frame the body has run in
         * @return the boolean {@code true} if the check passed
         * @throws XiniTrap {@code XINI3022} at the body if the check is {@code false} or an {@code Err}
         */
        @NotNull
        private XiniValue verdict(@NotNull final ExecutionContext context, @NotNull final String subject,
                                  @NotNull final Frame frame) {
            final Object result = Objects.requireNonNull(this.unit.carrier(), "carrier").returned(frame);
            final String message;
            if (result instanceof final XiniVariant variant) {
                if (!variant.isErr()) {
                    return XiniValue.of(true);
                }
                message = Composites.text(this.unit.result().arguments().get(1), variant.field(0));
            } else if (Boolean.TRUE.equals(result)) {
                return XiniValue.of(true);
            } else {
                message = "the check is false";
            }
            throw XiniTrap.of(context, XiniRuntimeCodes.CHECK_FAILED, Arg.code("path", subject),
                    Arg.text("message", message)).at(this.span);
        }

        /**
         * Returns a trap without anything the script has computed.
         *
         * <p>The cause goes: it is the exception of a failed host function, and a stack trace printed from the trap
         * would show what the host wrote. Only the class name stays, see {@link XiniTrap#hostCauseType()}.
         *
         * @param trap trap that leaves a secret body
         * @return a trap with the same code, calls and location, no cause, and the summary of the code
         */
        @NotNull
        private static XiniTrap redacted(@NotNull final XiniTrap trap) {
            final XiniTrap bare = new XiniTrap(trap.code(), Message.text(trap.code().summary()), trap.guestStack(),
                    trap.getCause()).withoutCause();
            final Span location = trap.location();
            return location == null ? bare : bare.at(location);
        }

        /**
         * Returns the caller's verdict on secrecy.
         *
         * @return whether the result must be treated as secret
         */
        @Override
        public boolean isSecret() {
            return this.secret;
        }

        /**
         * Returns the caller's verdict on repeatability.
         *
         * @return whether the result may differ between evaluations
         */
        @Override
        public boolean isVolatile() {
            return this.volatileResult;
        }

        /**
         * Describes the script without its text, literals or names.
         *
         * @return the type name and the two flags
         */
        @NotNull
        @Override
        public String toString() {
            return "CompiledScript[closure, secret=" + this.secret + ", volatile=" + this.volatileResult + ']';
        }
    }

    /**
     * Types of a function's signature at the border to the host.
     *
     * <p>Computed before the function is linked, so a signature the host cannot call is refused before anything is
     * published.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Border {

        /**
         * Types of the arguments.
         */
        @NotNull
        private final XiniType[] parameters;

        /**
         * Type of the value, or of the {@code Ok} value of a {@code Result}; {@code null} when it is {@code ()}.
         */
        @Nullable
        private final XiniType result;

        /**
         * Type of the {@code Err} value, or {@code null} for a function whose result is no {@code Result}.
         */
        @Nullable
        private final XiniType error;

        /**
         * Layouts for the conversion of each argument.
         *
         * @since 0.2.0
         */
        @NotNull
        private final VariantTypes[] parameterVariants;

        /**
         * Layouts for the conversion of the value and the error.
         *
         * @since 0.2.0
         */
        @NotNull
        private final HostOutcomes.Layouts resultVariants;

        /**
         * Converts a signature.
         *
         * @param signature signature of the function
         * @param source source of the layouts of declared types
         * @throws IllegalArgumentException if a parameter or the result has a type no configuration key can have, or
         *         the error of a {@code Result} can be absent
         */
        private Border(@NotNull final FunctionSignature signature, @NotNull final CompileSource source) {
            this.parameters = new XiniType[signature.parameterTypes().size()];
            this.parameterVariants = new VariantTypes[this.parameters.length];
            for (int index = 0; index < this.parameters.length; index++) {
                final CheckType parameter = signature.parameterTypes().get(index);
                this.parameters[index] = keyType(parameter);
                this.parameterVariants[index] = source.variants(parameter);
            }
            final CheckType declared = signature.result();
            this.resultVariants = HostOutcomes.Layouts.of(source, declared);
            final boolean fallible = declared.form() == CheckType.Form.RESULT;
            final CheckType value = fallible ? declared.arguments().get(0) : declared;
            this.result = value.form() == CheckType.Form.UNIT || value.form() == CheckType.Form.NEVER ? null
                    : keyType(value);
            if (fallible) {
                final CheckType error = declared.arguments().get(1);
                if (error.form() == CheckType.Form.OPTIONAL) {
                    throw new IllegalArgumentException("the error of a function the host calls cannot be absent");
                }
                this.error = keyType(error);
            } else {
                this.error = null;
            }
        }
    }

    /**
     * A compiled function at the border between run-time values and configuration values.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Function implements CompiledFunction {

        /**
         * Linked function.
         */
        @NotNull
        private final Target target;

        /**
         * Types of arguments, value and error.
         */
        @NotNull
        private final Border border;

        /**
         * Call site of every call from the host.
         */
        @NotNull
        private final GuestCallSite site;

        /**
         * Creates a compiled function.
         *
         * @param target linked function
         * @param border types of arguments, value and error
         */
        private Function(@NotNull final Target target, @NotNull final Border border) {
            this.target = target;
            this.border = border;
            this.site = new GuestCallSite(target.signature().name(), null);
        }

        /**
         * Checks that arguments fit the parameters, including the variant, fields and field types of structs and
         * enums.
         *
         * @param arguments revealed values in parameter order
         * @throws NullPointerException if the list is {@code null}, or an element for a parameter that is not optional
         * @throws IllegalArgumentException if the number of arguments is wrong or an argument does not fit
         */
        @Override
        public void check(@NotNull final List<XiniValue> arguments) {
            Objects.requireNonNull(arguments, "arguments");
            if (arguments.size() != this.border.parameters.length) {
                throw new IllegalArgumentException("the function takes " + this.border.parameters.length
                        + " arguments, not " + arguments.size());
            }
            for (int index = 0; index < this.border.parameters.length; index++) {
                Values.fromModel(this.argument(arguments, index), this.border.parameters[index],
                        this.border.parameterVariants[index]);
            }
        }

        /**
         * Calls the function in a fresh frame and converts its result.
         *
         * @param context active execution context
         * @param environment operations the host offers
         * @param arguments revealed values in parameter order
         * @return the result, {@link CallOutcome#nothing()} for {@code ()} and for an absent optional value, or the
         *         {@link CallOutcome#error error} of an {@code Err}
         * @throws NullPointerException if an argument is {@code null}, or an element for a parameter that is not
         *         optional
         * @throws IllegalArgumentException if the number of arguments is wrong or an argument has another type than its
         *         parameter
         * @throws XiniTrap if an operation of the script fails
         * @throws de.splatgames.aether.xini.runtime.diagnostic.NestingLimitExceeded if the active calls nest too deep
         * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if a limit is exceeded or evaluation is cancelled
         */
        @NotNull
        @Override
        public CallOutcome call(@NotNull final ExecutionContext context, @NotNull final ScriptEnvironment environment,
                                @NotNull final List<XiniValue> arguments) {
            Objects.requireNonNull(context, "context");
            Objects.requireNonNull(environment, "environment");
            Objects.requireNonNull(arguments, "arguments");
            if (arguments.size() != this.border.parameters.length) {
                throw new IllegalArgumentException("the function takes " + this.border.parameters.length
                        + " arguments, not " + arguments.size());
            }
            final Unit unit = this.target.unit();
            final Run run = new Run(environment);
            final Frame frame = unit.open(run);
            for (int index = 0; index < this.border.parameters.length; index++) {
                final XiniValue argument = this.argument(arguments, index);
                final Object value = Values.fromModel(argument, this.border.parameters[index],
                        this.border.parameterVariants[index]);
                Carrier.of(this.target.signature().parameterTypes().get(index))
                        .store(frame, unit.parameter(index), value);
            }
            unit.call(run, frame, this.site, context);
            final XiniType error = this.border.error;
            if (this.border.result == null && error == null) {
                return CallOutcome.nothing();
            }
            final Object returned = Objects.requireNonNull(unit.carrier(), "carrier").returned(frame);
            try {
                if (error == null) {
                    return this.outcome(context, returned);
                }
                final XiniVariant variant = (XiniVariant) Objects.requireNonNull(returned, "result");
                if (variant.isErr()) {
                    return CallOutcome.error(Objects.requireNonNull(
                            Values.toModel(context, variant.field(0), error, this.border.resultVariants.error()),
                            "error"));
                }
                return this.border.result == null ? CallOutcome.nothing() : this.outcome(context, variant.field(0));
            } catch (final XiniTrap trap) {
                throw trap.at(this.target.span());
            }
        }

        /**
         * Returns one argument, which may be absent for an optional parameter only.
         *
         * @param arguments arguments in parameter order
         * @param index position of the argument
         * @return the argument, or {@code null} for the absent value of an optional parameter
         * @throws NullPointerException if the argument is {@code null} and the parameter is not optional
         */
        @Nullable
        private XiniValue argument(@NotNull final List<XiniValue> arguments, final int index) {
            final XiniValue argument = arguments.get(index);
            return this.border.parameters[index].isOptional() ? argument
                    : Objects.requireNonNull(argument, "argument");
        }

        /**
         * Converts a value of the declared value type.
         *
         * @param context active execution context
         * @param value run-time value
         * @return the value, or {@link CallOutcome#nothing()} for an absent optional value
         * @throws XiniTrap if the value cannot become a configuration value
         */
        @NotNull
        private CallOutcome outcome(@NotNull final ExecutionContext context, @Nullable final Object value) {
            final XiniValue converted = Values.toModel(context, value,
                    Objects.requireNonNull(this.border.result, "result"), this.border.resultVariants.value());
            return converted == null ? CallOutcome.nothing() : CallOutcome.value(converted);
        }

        /**
         * Returns the declared signature.
         *
         * @return the signature
         */
        @NotNull
        @Override
        public FunctionSignature signature() {
            return this.target.signature();
        }

        /**
         * Describes the function without its name, text or literals.
         *
         * @return the type name
         */
        @NotNull
        @Override
        public String toString() {
            return "CompiledFunction[closure]";
        }
    }

    /**
     * A compiled {@code mut fn} of a section: the compiled body, with a signature that says it writes.
     *
     * <p>The body is shared with every call from a script, whose signature does not need the flag; only the host's
     * view of the function carries it.
     *
     * @param function the compiled body
     * @param signature its signature, marked as mutating
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Mutating(@NotNull Function function, @NotNull FunctionSignature signature)
            implements CompiledFunction {

        /**
         * Checks that arguments fit the parameters.
         *
         * @param arguments revealed values in parameter order
         * @throws NullPointerException if the list is {@code null}, or an element for a parameter that is not optional
         * @throws IllegalArgumentException if the number of arguments is wrong or an argument does not fit
         */
        @Override
        public void check(@NotNull final List<XiniValue> arguments) {
            this.function.check(arguments);
        }

        /**
         * Calls the function.
         *
         * @param context active execution context
         * @param environment operations the host offers, writes included
         * @param arguments revealed values in parameter order
         * @return the result, as {@link Function#call} gives it
         * @throws XiniTrap if an operation of the script fails
         */
        @NotNull
        @Override
        public CallOutcome call(@NotNull final ExecutionContext context, @NotNull final ScriptEnvironment environment,
                                @NotNull final List<XiniValue> arguments) {
            return this.function.call(context, environment, arguments);
        }

        /**
         * Describes the function without its name, text or literals.
         *
         * @return the type name
         */
        @NotNull
        @Override
        public String toString() {
            return "CompiledFunction[closure, mut]";
        }
    }
}
