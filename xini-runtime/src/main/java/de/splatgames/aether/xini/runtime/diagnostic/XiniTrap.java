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

package de.splatgames.aether.xini.runtime.diagnostic;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.GuestFrame;
import de.splatgames.aether.nodes.runtime.GuestStackTrace;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.Unmodifiable;

import java.io.Serial;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Carries a script-language trap from its raising instruction to the top-level evaluation boundary.
 *
 * <p>Compiled code, built-ins and the script environment raise a trap with {@link #of(ExecutionContext,
 * XiniRuntimeCodes, Arg...)}. That factory captures the guest stack before nested call scopes unwind. A script cannot
 * catch the exception. The executor catches it inside the top-level framework evaluation and turns it into a trapped
 * script outcome; it never escapes {@code ScriptExecutor.execute}.
 *
 * <p>The Java exception is stackless and suppression is disabled. {@link #getMessage()} and {@link #toString()} contain
 * only the diagnostic id and stable summary, never bound arguments. A host-function cause is retained for programmatic
 * inspection but is never rendered by these methods. A trap that leaves a secret body drops it and keeps only the
 * class name, see {@link #withoutCause()}. Structured trap details remain available through
 * {@link #trapMessage()} at the trusted execution boundary.
 *
 * <h2>Key chain</h2>
 * A trap raised while a read of a computed key evaluates that key's body passes the read on its way out. The read
 * prepends the key with {@link #within(XiniPath)}, so {@link #keyChain()} names the keys the trap passed, outermost
 * first, without the key of the top-level evaluation; the executor puts that one in front when it reports the trap.
 * The chain keeps at most {@value #MAX_KEY_CHAIN} keys, the outermost ones.
 *
 * <h2>Serialization</h2>
 * Structured message arguments, guest frames, the attached location and the key chain are transient. A deserialized
 * trap retains its code and cause, returns the code summary as its trap message, reports an empty guest stack and key
 * chain and has no location.
 *
 * <h2>Thread safety</h2>
 * Trap state is immutable after construction. Thread safety of the optional cause follows the cause itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniRuntimeCodes
 */
@ApiStatus.Experimental
public final class XiniTrap extends RuntimeException {

    /**
     * Serialization version of the stable throwable representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Greatest number of keys in a key chain, the bound of a failure's key chain.
     */
    public static final int MAX_KEY_CHAIN = 1_024;

    /**
     * Trap declaration safe to render without arguments.
     */
    @NotNull
    private final XiniRuntimeCodes code;

    /**
     * Structured argument-bearing message available only before serialization.
     */
    @Nullable
    private final transient Message trapMessage;

    /**
     * Guest frames captured at the raising instruction and omitted from serialization.
     */
    @Nullable
    private final transient GuestStackTrace guestStack;

    /**
     * Location of the failing operation where one was attached, omitted from serialization.
     */
    @Nullable
    private final transient Span location;

    /**
     * Keys the trap passed on its way out of nested reads, outermost first, omitted from serialization.
     */
    @Nullable
    private final transient List<XiniPath> keyChain;

    /**
     * Class name of the failure of a host function that this trap no longer carries, or {@code null}.
     */
    @Nullable
    private final String droppedCauseType;

    /**
     * Creates a stackless trap without a host cause.
     *
     * @param code one of the language-trap declarations accepted by {@link #isTrapCode(XiniRuntimeCodes)}
     * @param message message produced from that declaration
     * @param guestStack guest stack captured where the trap was raised
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code code} describes an executor boundary failure rather than a trap
     */
    public XiniTrap(@NotNull final XiniRuntimeCodes code, @NotNull final Message message,
                    @NotNull final GuestStackTrace guestStack) {
        this(code, message, guestStack, null);
    }

    /**
     * Creates a stackless trap with an optional retained host cause.
     *
     * @param code one of the language-trap declarations accepted by {@link #isTrapCode(XiniRuntimeCodes)}
     * @param message message produced from that declaration
     * @param guestStack guest stack captured where the trap was raised
     * @param cause host cause retained for trusted inspection, or {@code null}
     * @throws NullPointerException if {@code code}, {@code message} or {@code guestStack} is {@code null}
     * @throws IllegalArgumentException if {@code code} describes an executor boundary failure rather than a trap
     */
    public XiniTrap(@NotNull final XiniRuntimeCodes code, @NotNull final Message message,
                    @NotNull final GuestStackTrace guestStack, @Nullable final Throwable cause) {
        this(code, message, guestStack, cause, null, null, List.of());
    }

    /**
     * Creates a stackless trap that may carry the location of the failing operation.
     *
     * @param code language-trap declaration
     * @param message message produced from that declaration
     * @param guestStack guest stack captured where the trap was raised
     * @param cause host cause retained for trusted inspection, or {@code null}
     * @param location location of the failing operation, or {@code null} to use the one of the innermost frame
     * @param droppedCauseType class name of a cause that is not carried, or {@code null}
     * @param keyChain immutable keys the trap passed, outermost first, at most {@value #MAX_KEY_CHAIN}
     * @throws NullPointerException if {@code code}, {@code message} or {@code guestStack} is {@code null}
     * @throws IllegalArgumentException if {@code code} describes an executor boundary failure rather than a trap
     */
    private XiniTrap(@NotNull final XiniRuntimeCodes code, @NotNull final Message message,
                     @NotNull final GuestStackTrace guestStack, @Nullable final Throwable cause,
                     @Nullable final Span location, @Nullable final String droppedCauseType,
                     @NotNull final List<XiniPath> keyChain) {
        super(null, cause, false, false);
        this.code = Objects.requireNonNull(code, "code");
        this.trapMessage = Objects.requireNonNull(message, "message");
        this.guestStack = Objects.requireNonNull(guestStack, "guestStack");
        this.location = location;
        this.droppedCauseType = droppedCauseType;
        this.keyChain = keyChain;
        if (!isTrapCode(code)) {
            throw new IllegalArgumentException("not a language trap code: " + code.id());
        }
    }

    /**
     * Binds one trap message and captures the guest stack at the current instruction.
     *
     * <p>Every template placeholder must have one named argument and no unused argument is accepted. Stack capture also
     * works after the execution context has been poisoned for an evaluation abort.
     *
     * @param context active execution context
     * @param code language-trap declaration
     * @param arguments exactly the arguments required by the declaration template
     * @return a new stackless trap ready to throw
     * @throws NullPointerException if an argument or argument-array element is {@code null}
     * @throws IllegalArgumentException if arguments do not match the template or {@code code} is not a trap declaration
     * @throws IllegalStateException if {@code code} declares no message template
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static XiniTrap of(@NotNull final ExecutionContext context, @NotNull final XiniRuntimeCodes code,
                              @NotNull final Arg... arguments) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(arguments, "arguments");
        final Message message = code.message(arguments);
        return new XiniTrap(code, message, context.captureStackTrace());
    }

    /**
     * Reports whether a declaration represents a trap raised inside guest code.
     *
     * <p>Cancellation, step, call-depth, output, native-stack, unresponsive, returned-error and internal conditions
     * arise at execution boundaries and are not language traps. Compiled code raises allocation and value-length traps.
     *
     * @param code declaration to classify
     * @return {@code true} exactly for declarations that compiled code, built-ins or the environment may throw
     * @throws NullPointerException if {@code code} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isTrapCode(@NotNull final XiniRuntimeCodes code) {
        Objects.requireNonNull(code, "code");
        return switch (code) {
            case INTEGER_OVERFLOW, DIVISION_BY_ZERO, SHIFT_OUT_OF_RANGE, INDEX_OUT_OF_RANGE, KEY_NOT_IN_MAP,
                    CONVERSION_FAILED, ABSENT_VALUE, UNHANDLED_ERROR, EXPLICIT_FAILURE, EVALUATION_CYCLE,
                    ALLOCATION_LIMIT, HOST_FUNCTION_FAILED, SCRIPT_DENIED, SECRET_READ, WRITE_REFUSED,
                    CHECK_FAILED -> true;
            case STEP_LIMIT, CALL_DEPTH_LIMIT, OUTPUT_LIMIT, DEADLINE, CANCELLED, NATIVE_STACK_EXHAUSTED,
                    UNRESPONSIVE, CONSTANT_FAILED, RETURNED_ERROR, INTERNAL_FAILURE, HELD_UP -> false;
        };
    }

    /**
     * Returns the stable trap declaration.
     *
     * @return the code supplied at construction
     */
    @NotNull
    public XiniRuntimeCodes code() {
        return this.code;
    }

    /**
     * Returns the structured trap message.
     *
     * <p>A deserialized trap returns a literal message containing only the stable code summary.
     *
     * @return the original bound message or a summary-only replacement after serialization
     */
    @NotNull
    public Message trapMessage() {
        return this.trapMessage == null ? Message.text(this.code.summary()) : this.trapMessage;
    }

    /**
     * Returns guest frames captured at the raising instruction.
     *
     * <p>A deserialized trap returns the shared empty stack.
     *
     * @return the original bounded guest stack or an empty stack after serialization
     */
    @NotNull
    public GuestStackTrace guestStack() {
        return this.guestStack == null ? GuestStackTrace.empty() : this.guestStack;
    }

    /**
     * Attaches the location of the failing operation unless this trap already has one.
     *
     * <p>The guest stack alone names the innermost frame's current location, which is that of the last call or
     * statement and not of the operation that failed. Compiled code therefore catches the trap of one operation and
     * rethrows it with the location of that operation. The first attached location stays, so an enclosing operation
     * cannot replace it.
     *
     * @param location location of the failing operation
     * @return this trap if a location is already attached, otherwise a trap with the same code, message, guest stack
     *         and cause that reports {@code location}
     * @throws NullPointerException if {@code location} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public XiniTrap at(@NotNull final Span location) {
        Objects.requireNonNull(location, "location");
        return this.location != null ? this
                : new XiniTrap(this.code, this.trapMessage(), this.guestStack(), this.getCause(), location,
                        this.droppedCauseType, this.keyChain());
    }

    /**
     * Returns the keys this trap passed on its way out of nested reads.
     *
     * <p>The first key is the outermost read, the last one the key whose body raised the trap. The key of the top-level
     * evaluation is not part of the chain. A trap raised directly in the body of the top-level evaluation has an empty
     * chain.
     *
     * @return the immutable chain, outermost first, at most {@value #MAX_KEY_CHAIN} keys
     */
    @NotNull
    @Unmodifiable
    public List<XiniPath> keyChain() {
        return this.keyChain == null ? List.of() : this.keyChain;
    }

    /**
     * Returns a copy of this trap that has passed the read of one more key.
     *
     * <p>The key is put in front of the chain. A chain of {@value #MAX_KEY_CHAIN} keys drops its innermost key to make
     * room, so the chain always shows where the evaluation started. Code, message, guest stack, cause and location are
     * kept.
     *
     * @param key key whose read the trap leaves
     * @return a new trap with {@code key} first in its chain
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniTrap within(@NotNull final XiniPath key) {
        Objects.requireNonNull(key, "key");
        final List<XiniPath> chain = this.keyChain();
        final int kept = Math.min(chain.size(), MAX_KEY_CHAIN - 1);
        final List<XiniPath> longer = new ArrayList<>(kept + 1);
        longer.add(key);
        longer.addAll(chain.subList(0, kept));
        return new XiniTrap(this.code, this.trapMessage(), this.guestStack(), this.getCause(), this.location,
                this.droppedCauseType, List.copyOf(longer));
    }

    /**
     * Returns the location of the failing operation.
     *
     * <p>That is the location attached by {@link #at(Span)}, otherwise the current location of the innermost guest
     * frame. A deserialized trap has neither.
     *
     * @return the attached location, the innermost frame location, or {@code null} when both are absent
     */
    @Nullable
    public Span location() {
        if (this.location != null) {
            return this.location;
        }
        final GuestStackTrace stack = this.guestStack();
        if (stack.frames().isEmpty()) {
            return null;
        }
        final GuestFrame frame = stack.frames().getFirst();
        return frame.location();
    }

    /**
     * Returns a copy that carries no cause and remembers only its class name.
     *
     * <p>A trap that leaves a secret body must not hold the exception of a host function: the exception is host text,
     * and a stack trace printed from the trap would show it. The class name is all the executor reports of it.
     *
     * @return a trap with the same code, message, guest stack and location, whose {@link #getCause()} is
     *         {@code null} and whose {@link #hostCauseType()} is the class name of the dropped cause
     */
    @NotNull
    @Contract(pure = true)
    public XiniTrap withoutCause() {
        return new XiniTrap(this.code, this.trapMessage(), this.guestStack(), null, this.location,
                this.hostCauseType(), this.keyChain());
    }

    /**
     * Returns the class name of the failure of a host function.
     *
     * @return the binary name of the cause, or of the cause {@link #withoutCause()} dropped, or {@code null} when
     *         the trap never had one
     */
    @Nullable
    public String hostCauseType() {
        final Throwable cause = this.getCause();
        return cause == null ? this.droppedCauseType : cause.getClass().getName();
    }

    /**
     * Returns a stable argument-free message safe for logging.
     *
     * @return the code id, a colon and its summary
     */
    @NotNull
    @Override
    public String getMessage() {
        return this.code.id() + ": " + this.code.summary();
    }

    /**
     * Returns a bounded argument-free trap summary safe for logging.
     *
     * @return the stable trap representation
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniTrap[" + this.getMessage() + ']';
    }
}
