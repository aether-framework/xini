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
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.runtime.code.BooleanCode;
import de.splatgames.aether.nodes.runtime.code.Completion;
import de.splatgames.aether.nodes.runtime.code.DoubleCode;
import de.splatgames.aether.nodes.runtime.code.LongCode;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.runtime.code.StatementCode;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.runtime.frame.SlotKind;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.builtin.BuiltinFunction;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.Charges;
import de.splatgames.aether.xini.runtime.value.SectionRef;
import de.splatgames.aether.xini.runtime.value.Values;
import de.splatgames.aether.xini.runtime.value.VariantTypes;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.CheckedScript;
import de.splatgames.aether.xini.script.check.TypeChecker;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirPattern;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Compiles the tree of one body.
 *
 * <p>An expression is compiled in one of three forms, and the parent chooses:
 *
 * <ul>
 *   <li><b>value</b> ({@link #asLong}, {@link #asDouble}, {@link #asBoolean}, {@link #asObject}): the code returns the
 *       value in the carrier of the expression's type;</li>
 *   <li><b>statement</b> ({@link #asStatement}): the code drops the value and says how it completed;</li>
 *   <li><b>tail</b> ({@link #asTail}): the value is the result of the body; the code stores it in the return register
 *       and completes with {@link Completion#RETURN}. An expression of the type {@code ()} completes normally
 *       instead.</li>
 * </ul>
 *
 * <p>Statement and tail code pass an abrupt completion on. Value code cannot, so where a value is needed from something
 * that completes abruptly, the code throws {@link ReturnJump} or, for a {@code break} or {@code continue},
 * {@link LoopJump}. An expression of the type {@code never} is therefore
 * always compiled in statement form, whatever form the parent asked for.
 *
 * <p>The compiler recurses on the tree and counts its levels as the type checker does, so a tree from the checker
 * always fits and a deeper one built by hand is refused. It also counts how deep the code nests, which is not the same:
 * some nodes need a second code object around the first, others none.
 *
 * <p>The body of a closure is a unit of its own and gets its own instance, which goes on counting tree levels where
 * the surrounding one stands. The functions a body names are compiled by the {@link Linker}, not here. Operators,
 * loops, patterns and composite values have helpers of their own, which call back for their operands.
 *
 * <p>One instance compiles one body and is then spent; after an exception it must not be used again.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Expressions {

    /**
     * Code that does nothing.
     */
    @NotNull
    private static final StatementCode NOTHING = (_, _) -> Completion.NORMAL;

    /**
     * Guest-visible name of a closure, which has none in the source.
     */
    @NotNull
    static final String CLOSURE_NAME = "<closure>";

    /**
     * Supplier of constants, layouts and the cells of functions.
     */
    @NotNull
    private final Linker linker;

    /**
     * Slots of the body.
     */
    @NotNull
    private final Slots slots;

    /**
     * Compiler of unary and binary nodes.
     */
    @NotNull
    private final Operators operators;

    /**
     * Compiler of loops and of the jumps that leave them.
     */
    @NotNull
    private final Loops loops;

    /**
     * Compiler of patterns.
     */
    @NotNull
    private final Patterns patterns;

    /**
     * Compiler of composite values.
     */
    @NotNull
    private final Composites composites;

    /**
     * Compiler of assignments to a part of a variable.
     */
    @NotNull
    private final Updates updates;

    /**
     * Compiler of the writes of keys.
     */
    @NotNull
    private final Writes writes;

    /**
     * Types of the values a {@code ?} may leave the body with.
     */
    @NotNull
    private final List<CheckType> failures = new ArrayList<>();

    /**
     * Type of the values returned so far, or {@code null} before the first {@code return}.
     */
    @Nullable
    private CheckType returned;

    /**
     * Whether a value expression contains a {@code return}.
     */
    private boolean usesJump;

    /**
     * Number of value expressions around the current node.
     */
    private int valueDepth;

    /**
     * Number of tree levels around the current node.
     */
    private int depth;

    /**
     * Number of code objects around the current node.
     */
    private int objects;

    /**
     * Largest value {@link #objects} has had.
     */
    private int height;

    /**
     * Creates the compiler of one body.
     *
     * @param name name of the body in internal messages
     * @param linker supplier of constants, layouts and the cells of functions
     * @param depth number of tree levels around the body
     * @param subject what a failing {@code ?} of a computed value reports, or {@code null} for any other body
     */
    private Expressions(@NotNull final String name, @NotNull final Linker linker, final int depth,
                        @Nullable final String subject) {
        this.linker = linker;
        this.slots = new Slots(name);
        this.operators = new Operators(this);
        this.loops = new Loops(this, this.slots);
        this.patterns = new Patterns(this, this.slots);
        this.composites = new Composites(this, linker.source(), subject);
        this.updates = new Updates(this, this.slots, this.operators, this.composites);
        this.writes = new Writes(this, this.slots, this.operators, linker.source());
        this.depth = depth;
    }

    /**
     * Returns the linker of the compilation.
     *
     * @return supplier of what the body names
     * @since 0.2.0
     */
    @NotNull
    Linker linker() {
        return this.linker;
    }

    /**
     * Compiles the body of a computed value.
     *
     * @param body checked body
     * @param subject what the trap of an error names that the body does not handle
     * @param linker supplier of constants, layouts and the cells of functions
     * @return the compiled body; its result type is that of the body, or of its {@code return} expressions if the body
     *         never reaches its end
     * @throws UnsupportedFormException if the body uses a form this backend does not know
     * @throws IllegalArgumentException if the tree is not one the type checker accepts
     */
    @NotNull
    static Unit compile(@NotNull final HirExpr.Block body, @NotNull final String subject,
                        @NotNull final Linker linker) {
        return new Expressions("script body", linker, 0, subject).unit(new int[0], body, null);
    }

    /**
     * Compiles an item function or a method.
     *
     * @param signature its signature, which has no error
     * @param parameters its parameters, as many as the signature has
     * @param body its checked body
     * @param linker supplier of constants, layouts and the cells of functions
     * @return the compiled body
     * @throws UnsupportedFormException if the body uses a form this backend does not know
     * @throws IllegalArgumentException if the tree is not one the type checker accepts
     */
    @NotNull
    static Unit compile(@NotNull final FunctionSignature signature, @NotNull final List<LocalId> parameters,
                        @NotNull final HirExpr body, @NotNull final Linker linker) {
        final Expressions expressions = new Expressions("script function", linker, 0, null);
        final int[] slots = expressions.parameters(parameters, signature.parameterTypes());
        return expressions.unit(slots, body, signature.result());
    }

    /**
     * Gives the parameters their slots.
     *
     * <p>A parameter of the type {@code never}, such as the error of {@code map_err} on a result that cannot fail, gets
     * no slot: no call can pass it a value.
     *
     * @param locals parameters in declaration order
     * @param types their types, as many
     * @return their slot numbers, {@code -1} for a parameter of the type {@code never}
     */
    private int @NotNull [] parameters(@NotNull final List<LocalId> locals, @NotNull final List<CheckType> types) {
        final int[] parameters = new int[locals.size()];
        for (int index = 0; index < parameters.length; index++) {
            final CheckType type = types.get(index);
            parameters[index] = this.slots.declare(locals.get(index),
                    type.form() == CheckType.Form.NEVER ? null : Carrier.of(type)).index();
        }
        return parameters;
    }

    /**
     * Compiles the code and ends the work of this instance.
     *
     * @param parameters slots of the parameters
     * @param body body
     * @param declared declared result type, or {@code null} to take it from the body
     * @return the compiled body
     * @throws IllegalArgumentException if the body has or returns a value of another type
     */
    @NotNull
    private Unit unit(@NotNull final int[] parameters, @NotNull final HirExpr body,
                      @Nullable final CheckType declared) {
        final StatementCode code = this.asTail(body);
        final CheckType result;
        if (declared != null) {
            result = declared;
        } else {
            result = isNever(body) && this.returned != null ? this.returned : body.type();
        }
        if (!isNever(body) && !body.type().equals(result)) {
            throw new IllegalArgumentException("a function of the type " + result.name() + " yields "
                    + body.type().name());
        }
        if (this.returned != null && !this.returned.equals(result)) {
            throw new IllegalArgumentException("a body of the type " + result.name() + " returns "
                    + this.returned.name());
        }
        this.failures.forEach(failure -> requireFailure(result, failure));
        return new Unit(this.slots.seal(), parameters, code, result, this.height, this.usesJump);
    }

    /**
     * Requires that the result of a body can be the value a {@code ?} leaves it with.
     *
     * @param result result type of the body
     * @param failure type of the operand of the {@code ?}
     * @throws IllegalArgumentException if an absent value or an error of the operand is none of the body
     */
    private static void requireFailure(@NotNull final CheckType result, @NotNull final CheckType failure) {
        final boolean fits = result.form() == CheckType.Form.NEVER || result.form() == failure.form()
                && (failure.form() == CheckType.Form.OPTIONAL
                || failure.arguments().getLast().form() == CheckType.Form.NEVER
                || failure.arguments().getLast().equals(result.arguments().getLast()));
        if (!fits) {
            throw new IllegalArgumentException("a body of the type " + result.name() + " cannot end with "
                    + failure.name());
        }
    }

    /**
     * Reports whether an expression has the type {@code never}.
     *
     * @param expression checked expression
     * @return {@code true} if it cannot complete with a value
     */
    static boolean isNever(@NotNull final HirExpr expression) {
        return expression.type().form() == CheckType.Form.NEVER;
    }

    /**
     * Compiles an expression whose value is held as a {@code long}.
     *
     * @param expression expression with the carrier {@link Carrier#LONG} or the type {@code never}
     * @return code of the value
     */
    @NotNull
    LongCode asLong(@NotNull final HirExpr expression) {
        if (isNever(expression)) {
            final StatementCode code = this.leaving(expression);
            return (frame, context) -> {
                throw left(code, frame, context);
            };
        }
        this.enterValue(expression, Carrier.LONG);
        final LongCode code = switch (expression) {
            case final HirExpr.Literal _, final HirExpr.Constant _, final HirExpr.Symbol _ -> {
                final long value = (Long) this.constant(expression);
                yield (_, _) -> value;
            }
            case final HirExpr.Local local -> {
                final int slot = this.slot(local, Carrier.LONG);
                yield slot < 0 ? (_, _) -> {
                    throw unbound();
                } : (frame, _) -> frame.getLong(slot);
            }
            case final HirExpr.Unary unary -> this.operators.unaryLong(unary);
            case final HirExpr.Binary binary -> this.operators.binaryLong(binary);
            case final HirExpr.Block block -> {
                final StatementCode prelude = this.prelude(block);
                final LongCode tail = this.asLong(tail(block));
                yield prelude == null ? tail : (frame, context) -> {
                    complete(prelude, frame, context);
                    return tail.executeLong(frame, context);
                };
            }
            case final HirExpr.If conditional -> {
                final List<BooleanCode> conditions = new ArrayList<>();
                final LongCode[] blocks = this.blocks(conditional, conditions, this::asLong)
                        .toArray(LongCode[]::new);
                final BooleanCode[] tests = conditions.toArray(BooleanCode[]::new);
                yield (frame, context) -> blocks[select(tests, frame, context)].executeLong(frame, context);
            }
            case final HirExpr.CallBuiltin call -> BuiltinCalls.asLong(this, call);
            case final HirExpr.CallHost call -> HostCalls.asLong(this, call);
            case final HirExpr.CallCapability call -> CapabilityCalls.asLong(this, call);
            case final HirExpr.Call _, final HirExpr.CallMethod _, final HirExpr.CallValue _ -> {
                final Invocation call = this.invocation(expression);
                yield (frame, context) -> call.run(frame, context).returnLong();
            }
            case final HirExpr.Match match -> {
                final Arms<LongCode> arms = this.arms(match, this::asLong);
                final LongCode[] bodies = arms.bodies().toArray(LongCode[]::new);
                yield (frame, context) -> {
                    complete(arms.scrutinee(), frame, context);
                    return bodies[arms.choose(frame, context)].executeLong(frame, context);
                };
            }
            case final HirExpr.Loop loop -> {
                final Slots.Slot result = Objects.requireNonNull(this.loops.result(loop), "result");
                final StatementCode running = this.loops.loop(loop, result);
                final int slot = result.index();
                yield (frame, context) -> {
                    complete(running, frame, context);
                    return frame.getLong(slot);
                };
            }
            case final HirExpr.Field _, final HirExpr.Index _, final HirExpr.Coalesce _, final HirExpr.Try _ -> {
                final ObjectCode boxed = this.boxed(expression);
                yield (frame, context) -> (Long) boxed.execute(frame, context);
            }
            case final HirExpr.KeyRead read -> {
                final ObjectCode boxed = this.keyRead(read);
                yield (frame, context) -> (Long) boxed.execute(frame, context);
            }
            default -> throw refuse(expression);
        };
        this.leaveValue();
        return code;
    }

    /**
     * Compiles an expression whose value is held as a {@code double}.
     *
     * @param expression expression with the carrier {@link Carrier#DOUBLE} or the type {@code never}
     * @return code of the value
     */
    @NotNull
    DoubleCode asDouble(@NotNull final HirExpr expression) {
        if (isNever(expression)) {
            final StatementCode code = this.leaving(expression);
            return (frame, context) -> {
                throw left(code, frame, context);
            };
        }
        this.enterValue(expression, Carrier.DOUBLE);
        final DoubleCode code = switch (expression) {
            case final HirExpr.Literal _, final HirExpr.Constant _, final HirExpr.Symbol _ -> {
                final double value = (Double) this.constant(expression);
                yield (_, _) -> value;
            }
            case final HirExpr.Local local -> {
                final int slot = this.slot(local, Carrier.DOUBLE);
                yield slot < 0 ? (_, _) -> {
                    throw unbound();
                } : (frame, _) -> frame.getDouble(slot);
            }
            case final HirExpr.Unary unary -> this.operators.unaryDouble(unary);
            case final HirExpr.Binary binary -> this.operators.binaryDouble(binary);
            case final HirExpr.Block block -> {
                final StatementCode prelude = this.prelude(block);
                final DoubleCode tail = this.asDouble(tail(block));
                yield prelude == null ? tail : (frame, context) -> {
                    complete(prelude, frame, context);
                    return tail.executeDouble(frame, context);
                };
            }
            case final HirExpr.If conditional -> {
                final List<BooleanCode> conditions = new ArrayList<>();
                final DoubleCode[] blocks = this.blocks(conditional, conditions, this::asDouble)
                        .toArray(DoubleCode[]::new);
                final BooleanCode[] tests = conditions.toArray(BooleanCode[]::new);
                yield (frame, context) -> blocks[select(tests, frame, context)].executeDouble(frame, context);
            }
            case final HirExpr.CallBuiltin call -> BuiltinCalls.asDouble(this, call);
            case final HirExpr.CallHost call -> HostCalls.asDouble(this, call);
            case final HirExpr.CallCapability call -> CapabilityCalls.asDouble(this, call);
            case final HirExpr.Call _, final HirExpr.CallMethod _, final HirExpr.CallValue _ -> {
                final Invocation call = this.invocation(expression);
                yield (frame, context) -> Double.longBitsToDouble(call.run(frame, context).returnLong());
            }
            case final HirExpr.Match match -> {
                final Arms<DoubleCode> arms = this.arms(match, this::asDouble);
                final DoubleCode[] bodies = arms.bodies().toArray(DoubleCode[]::new);
                yield (frame, context) -> {
                    complete(arms.scrutinee(), frame, context);
                    return bodies[arms.choose(frame, context)].executeDouble(frame, context);
                };
            }
            case final HirExpr.Loop loop -> {
                final Slots.Slot result = Objects.requireNonNull(this.loops.result(loop), "result");
                final StatementCode running = this.loops.loop(loop, result);
                final int slot = result.index();
                yield (frame, context) -> {
                    complete(running, frame, context);
                    return frame.getDouble(slot);
                };
            }
            case final HirExpr.Field _, final HirExpr.Index _, final HirExpr.Coalesce _, final HirExpr.Try _ -> {
                final ObjectCode boxed = this.boxed(expression);
                yield (frame, context) -> (Double) boxed.execute(frame, context);
            }
            case final HirExpr.KeyRead read -> {
                final ObjectCode boxed = this.keyRead(read);
                yield (frame, context) -> (Double) boxed.execute(frame, context);
            }
            default -> throw refuse(expression);
        };
        this.leaveValue();
        return code;
    }

    /**
     * Compiles an expression whose value is a {@code boolean}.
     *
     * @param expression expression with the carrier {@link Carrier#BOOLEAN} or the type {@code never}
     * @return code of the value
     */
    @NotNull
    BooleanCode asBoolean(@NotNull final HirExpr expression) {
        if (isNever(expression)) {
            final StatementCode code = this.leaving(expression);
            return (frame, context) -> {
                throw left(code, frame, context);
            };
        }
        this.enterValue(expression, Carrier.BOOLEAN);
        final BooleanCode code = switch (expression) {
            case final HirExpr.Literal _, final HirExpr.Constant _, final HirExpr.Symbol _ -> {
                final boolean value = (Boolean) this.constant(expression);
                yield (_, _) -> value;
            }
            case final HirExpr.Local local -> {
                final int slot = this.slot(local, Carrier.BOOLEAN);
                yield slot < 0 ? (_, _) -> {
                    throw unbound();
                } : (frame, _) -> frame.getLong(slot) != 0L;
            }
            case final HirExpr.Unary unary -> this.operators.unaryBoolean(unary);
            case final HirExpr.Binary binary -> this.operators.binaryBoolean(binary);
            case final HirExpr.Block block -> {
                final StatementCode prelude = this.prelude(block);
                final BooleanCode tail = this.asBoolean(tail(block));
                yield prelude == null ? tail : (frame, context) -> {
                    complete(prelude, frame, context);
                    return tail.executeBoolean(frame, context);
                };
            }
            case final HirExpr.If conditional -> {
                final List<BooleanCode> conditions = new ArrayList<>();
                final BooleanCode[] blocks = this.blocks(conditional, conditions, this::asBoolean)
                        .toArray(BooleanCode[]::new);
                final BooleanCode[] tests = conditions.toArray(BooleanCode[]::new);
                yield (frame, context) -> blocks[select(tests, frame, context)].executeBoolean(frame, context);
            }
            case final HirExpr.CallBuiltin call -> BuiltinCalls.asBoolean(this, call);
            case final HirExpr.CallHost call -> HostCalls.asBoolean(this, call);
            case final HirExpr.Call _, final HirExpr.CallMethod _, final HirExpr.CallValue _ -> {
                final Invocation call = this.invocation(expression);
                yield (frame, context) -> call.run(frame, context).returnLong() != 0L;
            }
            case final HirExpr.Match match -> {
                final Arms<BooleanCode> arms = this.arms(match, this::asBoolean);
                final BooleanCode[] bodies = arms.bodies().toArray(BooleanCode[]::new);
                yield (frame, context) -> {
                    complete(arms.scrutinee(), frame, context);
                    return bodies[arms.choose(frame, context)].executeBoolean(frame, context);
                };
            }
            case final HirExpr.Loop loop -> {
                final Slots.Slot result = Objects.requireNonNull(this.loops.result(loop), "result");
                final StatementCode running = this.loops.loop(loop, result);
                final int slot = result.index();
                yield (frame, context) -> {
                    complete(running, frame, context);
                    return frame.getLong(slot) != 0L;
                };
            }
            case final HirExpr.Matches matches -> {
                final Slots.Slot slot = this.patterns.tested(matches.value());
                final StatementCode value = this.holding(slot, matches.value());
                final BooleanCode test = this.patterns.compile(matches.pattern(), slot);
                yield (frame, context) -> {
                    complete(value, frame, context);
                    return test.executeBoolean(frame, context);
                };
            }
            case final HirExpr.Field _, final HirExpr.Index _, final HirExpr.Coalesce _, final HirExpr.Try _ -> {
                final ObjectCode boxed = this.boxed(expression);
                yield (frame, context) -> (Boolean) boxed.execute(frame, context);
            }
            case final HirExpr.KeyRead read -> {
                final ObjectCode boxed = this.keyRead(read);
                yield (frame, context) -> (Boolean) boxed.execute(frame, context);
            }
            default -> throw refuse(expression);
        };
        this.leaveValue();
        return code;
    }

    /**
     * Compiles an expression whose value is held as an object.
     *
     * @param expression expression with the carrier {@link Carrier#OBJECT} or the type {@code never}
     * @return code of the value, which never returns {@code null}
     */
    @NotNull
    ObjectCode asObject(@NotNull final HirExpr expression) {
        if (isNever(expression)) {
            final StatementCode code = this.leaving(expression);
            return (frame, context) -> {
                throw left(code, frame, context);
            };
        }
        this.enterValue(expression, Carrier.OBJECT);
        final ObjectCode code = switch (expression) {
            case final HirExpr.Unit _ -> (_, _) -> XiniVariant.unit();
            case final HirExpr.Literal _, final HirExpr.Constant _, final HirExpr.Symbol _ -> {
                final Object value = this.constant(expression);
                yield (_, _) -> value;
            }
            case final HirExpr.Local local -> {
                final int slot = this.slot(local, Carrier.OBJECT);
                yield slot < 0 ? (_, _) -> {
                    throw unbound();
                } : (frame, _) -> frame.get(slot);
            }
            case final HirExpr.Binary binary -> this.operators.binaryObject(binary);
            case final HirExpr.Block block when block.tail() == null -> {
                final StatementCode statements = this.inner(() -> this.sequence(block, null));
                yield (frame, context) -> {
                    complete(statements, frame, context);
                    return XiniVariant.unit();
                };
            }
            case final HirExpr.Block block -> {
                final StatementCode prelude = this.prelude(block);
                final ObjectCode tail = this.asObject(tail(block));
                yield prelude == null ? tail : (frame, context) -> {
                    complete(prelude, frame, context);
                    return tail.execute(frame, context);
                };
            }
            case final HirExpr.If conditional when conditional.otherwise() == null -> {
                final StatementCode branches = this.inner(() -> this.conditional(conditional, this::asStatement));
                yield (frame, context) -> {
                    complete(branches, frame, context);
                    return XiniVariant.unit();
                };
            }
            case final HirExpr.If conditional -> {
                final List<BooleanCode> conditions = new ArrayList<>();
                final ObjectCode[] blocks = this.blocks(conditional, conditions, this::asObject)
                        .toArray(ObjectCode[]::new);
                final BooleanCode[] tests = conditions.toArray(BooleanCode[]::new);
                yield (frame, context) -> blocks[select(tests, frame, context)].execute(frame, context);
            }
            case final HirExpr.CallBuiltin call -> BuiltinCalls.asObject(this, call);
            case final HirExpr.CallHost call -> HostCalls.asObject(this, call);
            case final HirExpr.CallCapability call -> CapabilityCalls.asObject(this, call);
            case final HirExpr.UpdateBuiltin call -> {
                final StatementCode change = this.changing(call);
                yield (frame, context) -> {
                    complete(change, frame, context);
                    return XiniVariant.unit();
                };
            }
            case final HirExpr.Call _, final HirExpr.CallMethod _, final HirExpr.CallValue _ -> {
                final Invocation call = this.invocation(expression);
                yield (frame, context) -> call.run(frame, context).returnValue();
            }
            case final HirExpr.FunctionValue function -> {
                final Target target = this.linker.target(function.function());
                yield (_, _) -> target;
            }
            case final HirExpr.Closure closure -> {
                final Closure.Form form = this.closure(closure);
                final int captures = closure.captures().size();
                yield (frame, context) -> {
                    Charges.composite(context, captures);
                    return new Closure(form, frame);
                };
            }
            case final HirExpr.Loop _, final HirExpr.While _, final HirExpr.ForEach _, final HirExpr.ForRange _
                    when expression.type().form() == CheckType.Form.UNIT -> {
                final StatementCode loop = this.looping(expression);
                yield (frame, context) -> {
                    complete(loop, frame, context);
                    return XiniVariant.unit();
                };
            }
            case final HirExpr.Interpolation string -> this.composites.interpolation(string);
            case final HirExpr.ListOf list -> this.composites.list(list);
            case final HirExpr.MapOf map -> this.composites.map(map);
            case final HirExpr.TupleOf tuple -> this.composites.tuple(tuple);
            case final HirExpr.OptionalOf optional -> this.composites.optional(optional);
            case final HirExpr.ResultOf result -> this.composites.result(result);
            case final HirExpr.StructOf struct -> this.composites.struct(struct);
            case final HirExpr.VariantOf variant -> this.composites.variant(variant);
            case final HirExpr.Match match -> {
                final Arms<ObjectCode> arms = this.arms(match, this::asObject);
                final ObjectCode[] bodies = arms.bodies().toArray(ObjectCode[]::new);
                yield (frame, context) -> {
                    complete(arms.scrutinee(), frame, context);
                    return bodies[arms.choose(frame, context)].execute(frame, context);
                };
            }
            case final HirExpr.Loop loop -> {
                final Slots.Slot result = Objects.requireNonNull(this.loops.result(loop), "result");
                final StatementCode running = this.loops.loop(loop, result);
                final int slot = result.index();
                yield (frame, context) -> {
                    complete(running, frame, context);
                    return frame.get(slot);
                };
            }
            case final HirExpr.Field _, final HirExpr.Index _, final HirExpr.Coalesce _, final HirExpr.Try _ -> 
                    this.boxed(expression);
            case final HirExpr.KeyRead read -> this.keyRead(read);
            case final HirExpr.SectionRead section -> sectionRead(section);
            default -> throw refuse(expression);
        };
        this.leaveValue();
        return code;
    }

    /**
     * Compiles an expression whose value is not used.
     *
     * @param expression expression of any type
     * @return code that completes normally or leaves the surrounding statements
     */
    @NotNull
    StatementCode asStatement(@NotNull final HirExpr expression) {
        return switch (expression) {
            case final HirExpr.Block block -> {
                this.enter(block);
                final StatementCode code = this.sequence(block, this::asStatement);
                this.leave();
                yield code;
            }
            case final HirExpr.If conditional -> {
                this.enter(conditional);
                final StatementCode code = this.conditional(conditional, this::asStatement);
                this.leave();
                yield code;
            }
            case final HirExpr.Return returning -> {
                this.enter(returning);
                final StatementCode code = this.returning(returning);
                this.leave();
                yield code;
            }
            case final HirExpr.Match match -> {
                this.enter(match);
                final StatementCode code = this.matching(match, this::asStatement);
                this.leave();
                yield code;
            }
            case final HirExpr.Loop _, final HirExpr.While _, final HirExpr.ForEach _, final HirExpr.ForRange _,
                 final HirExpr.Break _, final HirExpr.Continue _ -> {
                this.enter(expression);
                final StatementCode code = this.looping(expression);
                this.leave();
                yield code;
            }
            case final HirExpr.UpdateBuiltin call when !isNever(call) -> {
                this.enter(call);
                final StatementCode code = this.changing(call);
                this.leave();
                yield code;
            }
            default -> isNever(expression) ? this.never(expression) : this.dropping(expression);
        };
    }

    /**
     * Compiles an expression whose value is the result of the body.
     *
     * @param expression expression in tail position
     * @return code that stores the value and completes with {@link Completion#RETURN}; for the type {@code ()} code
     *         that completes normally
     */
    @NotNull
    StatementCode asTail(@NotNull final HirExpr expression) {
        final CheckType.Form form = expression.type().form();
        if (form == CheckType.Form.UNIT || form == CheckType.Form.NEVER) {
            return this.asStatement(expression);
        }
        return switch (expression) {
            case final HirExpr.Block block -> {
                this.enter(block);
                tail(block);
                final StatementCode code = this.sequence(block, this::asTail);
                this.leave();
                yield code;
            }
            case final HirExpr.If conditional -> {
                this.enter(conditional);
                final StatementCode code = this.conditional(conditional, this::asTail);
                this.leave();
                yield code;
            }
            case final HirExpr.Match match -> {
                this.enter(match);
                final StatementCode code = this.matching(match, this::asTail);
                this.leave();
                yield code;
            }
            case final HirExpr.Loop loop -> {
                this.enter(loop);
                final StatementCode code = this.loopResult(loop);
                this.leave();
                yield code;
            }
            default -> this.storingResult(expression);
        };
    }

    /**
     * Compiles one statement.
     *
     * @param statement checked statement
     * @return its code
     * @throws UnsupportedFormException if the backend does not compile the statement
     */
    @NotNull
    private StatementCode statement(@NotNull final HirStmt statement) {
        this.enterLevel(statement.span());
        final StatementCode code = switch (statement) {
            case final HirStmt.Expr expression -> this.asStatement(expression.expression());
            case final HirStmt.Let let -> this.let(let);
            case final HirStmt.Assign assign -> {
                final Slots.Slot slot = this.slots.find(assign.target());
                yield this.storing(slot, assign.value());
            }
            case final HirStmt.Update update -> this.updates.compile(update);
            case final HirStmt.WriteKey write -> this.writes.compile(write);
            case final HirStmt.Destructure destructure -> this.patterns.destructure(destructure);
            default -> throw new UnsupportedFormException(statement.getClass().getSimpleName(), statement.span());
        };
        this.depth--;
        return code;
    }

    /**
     * Compiles a binding; the name is visible only after its value.
     *
     * @param let binding
     * @return its code
     */
    @NotNull
    private StatementCode let(@NotNull final HirStmt.Let let) {
        if (let.local() == null) {
            return this.asStatement(let.value());
        }
        if (isNever(let.value())) {
            final StatementCode code = this.asStatement(let.value());
            final Slots.Slot _ = this.slots.declareVariable(let.local(), let.value().type());
            return code;
        }
        if (let.value().type().hasError()) {
            throw erroneous();
        }
        // the value cannot name the local, so the order of the two does not matter
        return this.storing(this.slots.declareVariable(let.local(), let.value().type()), let.value());
    }

    /**
     * Compiles the computation of a value into a slot.
     *
     * @param slot target
     * @param value value to store
     * @return code of the store
     */
    @NotNull
    StatementCode storing(@NotNull final Slots.Slot slot, @NotNull final HirExpr value) {
        final Carrier carrier = slot.carrier();
        if (carrier == null || isNever(value)) {
            return this.asStatement(value);
        }
        final int index = slot.index();
        this.enterObject();
        final StatementCode code = switch (carrier) {
            case LONG -> {
                final LongCode operand = this.asLong(value);
                yield (frame, context) -> {
                    frame.setLong(index, operand.executeLong(frame, context));
                    return Completion.NORMAL;
                };
            }
            case DOUBLE -> {
                final DoubleCode operand = this.asDouble(value);
                yield (frame, context) -> {
                    frame.setDouble(index, operand.executeDouble(frame, context));
                    return Completion.NORMAL;
                };
            }
            case BOOLEAN -> {
                final BooleanCode operand = this.asBoolean(value);
                yield (frame, context) -> {
                    frame.setLong(index, operand.executeBoolean(frame, context) ? 1L : 0L);
                    return Completion.NORMAL;
                };
            }
            case OBJECT -> {
                final ObjectCode operand = this.asObject(value);
                yield (frame, context) -> {
                    frame.set(index, operand.execute(frame, context));
                    return Completion.NORMAL;
                };
            }
        };
        this.leaveObject();
        return code;
    }

    /**
     * Compiles the computation of a value into the return register.
     *
     * @param value value to return, neither {@code ()} nor {@code never}
     * @return code that completes with {@link Completion#RETURN}
     */
    @NotNull
    private StatementCode storingResult(@NotNull final HirExpr value) {
        this.enterObject();
        final StatementCode code = switch (this.carrier(value)) {
            case LONG -> {
                final LongCode operand = this.asLong(value);
                yield (frame, context) -> {
                    frame.returnLong(operand.executeLong(frame, context));
                    return Completion.RETURN;
                };
            }
            case DOUBLE -> {
                final DoubleCode operand = this.asDouble(value);
                yield (frame, context) -> {
                    frame.returnLong(Double.doubleToRawLongBits(operand.executeDouble(frame, context)));
                    return Completion.RETURN;
                };
            }
            case BOOLEAN -> {
                final BooleanCode operand = this.asBoolean(value);
                yield (frame, context) -> {
                    frame.returnLong(operand.executeBoolean(frame, context) ? 1L : 0L);
                    return Completion.RETURN;
                };
            }
            case OBJECT -> {
                final ObjectCode operand = this.asObject(value);
                yield (frame, context) -> {
                    frame.returnValue(operand.execute(frame, context));
                    return Completion.RETURN;
                };
            }
        };
        this.leaveObject();
        return code;
    }

    /**
     * Compiles the computation of a value that is dropped.
     *
     * @param value expression with a value
     * @return code that completes normally
     */
    @NotNull
    private StatementCode dropping(@NotNull final HirExpr value) {
        this.enterObject();
        final StatementCode code = switch (this.carrier(value)) {
            case LONG -> {
                final LongCode operand = this.asLong(value);
                yield (frame, context) -> {
                    final long _ = operand.executeLong(frame, context);
                    return Completion.NORMAL;
                };
            }
            case DOUBLE -> {
                final DoubleCode operand = this.asDouble(value);
                yield (frame, context) -> {
                    final double _ = operand.executeDouble(frame, context);
                    return Completion.NORMAL;
                };
            }
            case BOOLEAN -> {
                final BooleanCode operand = this.asBoolean(value);
                yield (frame, context) -> {
                    final boolean _ = operand.executeBoolean(frame, context);
                    return Completion.NORMAL;
                };
            }
            case OBJECT -> {
                final ObjectCode operand = this.asObject(value);
                yield (frame, context) -> {
                    final Object _ = operand.execute(frame, context);
                    return Completion.NORMAL;
                };
            }
        };
        this.leaveObject();
        return code;
    }

    /**
     * Compiles an expression of the type {@code never} that is neither a block, an {@code if} nor a {@code return}.
     *
     * <p>A binary operator has that type only when its left operand has it. That operand decides; the right one never
     * runs and is compiled all the same, so that an unsupported form in it is found.
     *
     * @param expression expression of the type {@code never}
     * @return code that does not complete normally
     * @throws IllegalArgumentException if the left operand of an operator has another type
     */
    @NotNull
    private StatementCode never(@NotNull final HirExpr expression) {
        this.enter(expression);
        final StatementCode code = switch (expression) {
            case final HirExpr.Local local -> {
                this.slot(local, null);
                yield (_, _) -> {
                    throw unbound();
                };
            }
            case final HirExpr.Unary unary -> this.asStatement(unary.operand());
            case final HirExpr.Binary binary -> {
                if (!isNever(binary.left())) {
                    throw new IllegalArgumentException("an operator cannot have the type never");
                }
                final StatementCode left = this.asStatement(binary.left());
                final StatementCode _ = this.asStatement(binary.right());
                yield left;
            }
            case final HirExpr.Call call -> this.neverCall(call, call.arguments());
            case final HirExpr.CallMethod call -> this.neverCall(call, call.arguments());
            case final HirExpr.CallValue call -> {
                final List<HirExpr> operands = new ArrayList<>(call.arguments().size() + 1);
                operands.add(call.callee());
                operands.addAll(call.arguments());
                yield this.neverCall(call, operands);
            }
            case final HirExpr.CallBuiltin call -> this.neverBuiltin(call);
            case final HirExpr.CallHost call -> this.neverHost(call);
            case final HirExpr.CallCapability call -> this.diverging(call.arguments());
            case final HirExpr.UpdateBuiltin call -> {
                final BuiltinFunction _ = Updates.function(call);
                yield this.diverging(Updates.operands(call));
            }
            case final HirExpr.Coalesce coalesce when isNever(coalesce.left()) -> {
                final StatementCode left = this.asStatement(coalesce.left());
                final StatementCode _ = this.asStatement(coalesce.right());
                yield left;
            }
            case final HirExpr.Field field when isNever(field.receiver()) -> this.asStatement(field.receiver());
            case final HirExpr.Index index when isNever(index.receiver()) || isNever(index.index()) ->
                    this.diverging(List.of(index.receiver(), index.index()));
            case final HirExpr.Try attempt when isNever(attempt.operand()) -> this.asStatement(attempt.operand());
            case final HirExpr.ListOf list -> this.diverging(list.elements());
            case final HirExpr.MapOf map -> this.diverging(map.entries().stream()
                    .flatMap(entry -> Stream.of(entry.key(), entry.value())).toList());
            case final HirExpr.TupleOf tuple -> this.diverging(tuple.elements());
            case final HirExpr.OptionalOf optional when optional.value() != null ->
                    this.diverging(List.of(optional.value()));
            case final HirExpr.ResultOf result -> this.diverging(List.of(result.value()));
            case final HirExpr.StructOf struct -> this.diverging(Stream.concat(
                    struct.fields().stream().map(HirExpr.FieldValue::value),
                    Stream.ofNullable(struct.base())).toList());
            case final HirExpr.VariantOf variant -> this.diverging(variant.fields().stream()
                    .map(HirExpr.FieldValue::value).toList());
            case final HirExpr.Field _, final HirExpr.Index _, final HirExpr.Coalesce _, final HirExpr.Try _ -> {
                this.valueDepth++;
                final ObjectCode boxed = this.boxed(expression);
                this.valueDepth--;
                yield (frame, context) -> {
                    final Object _ = boxed.execute(frame, context);
                    throw new IllegalStateException("an expression of the type never completed");
                };
            }
            default -> throw refuse(expression);
        };
        this.leave();
        return code;
    }

    /**
     * Compiles a call that does not yield a value.
     *
     * <p>Either one operand has the type {@code never}; then the operands before it run and are dropped, and the rest
     * of the call is never reached. Or the function itself has that result.
     *
     * @param call call or call of a value
     * @param operands its operands in the order of evaluation
     * @return code that does not complete normally
     */
    @NotNull
    private StatementCode neverCall(@NotNull final HirExpr call, @NotNull final List<HirExpr> operands) {
        if (operands.stream().noneMatch(Expressions::isNever)) {
            final Invocation invocation = this.invocation(call);
            return (frame, context) -> {
                final Frame _ = invocation.run(frame, context);
                throw new IllegalStateException("a function of the type never returned");
            };
        }
        final StatementCode code = this.diverging(operands);
        // what is never reached must fit all the same
        this.requireArguments(call, operands);
        return code;
    }

    /**
     * Compiles a call of a built-in function that does not yield a value.
     *
     * <p>The function is looked up before its arguments are compiled, because a function that does not exist is refused
     * even when its call is never reached.
     *
     * @param call call with an operand of the type {@code never}, or of a function that never returns
     * @return code that does not complete normally
     */
    @NotNull
    private StatementCode neverBuiltin(@NotNull final HirExpr.CallBuiltin call) {
        final BuiltinFunction _ = BuiltinCalls.function(call);
        if (call.arguments().stream().anyMatch(Expressions::isNever)) {
            return this.diverging(call.arguments());
        }
        this.valueDepth++;
        final ObjectCode code = BuiltinCalls.asObject(this, call);
        this.valueDepth--;
        return (frame, context) -> {
            final Object _ = code.execute(frame, context);
            throw new IllegalStateException("a function of the type never returned");
        };
    }

    /**
     * Compiles a call of a host function with an operand of the type {@code never}.
     *
     * <p>The signature is looked up before the arguments are compiled, because a call the backend cannot compile is
     * refused even when it is never reached. A host function never has the result {@code never}, so one argument
     * leaves and the function is not called.
     *
     * @param call call with an operand of the type {@code never}
     * @return code that does not complete normally
     */
    @NotNull
    private StatementCode neverHost(@NotNull final HirExpr.CallHost call) {
        final HostSignature _ = HostCalls.signature(this.linker.source(), call);
        return this.diverging(call.arguments());
    }

    /**
     * Compiles a call of a built-in method that changes its receiver, as a statement.
     *
     * <p>An operand of the type {@code never} ends the call after the operands before it, and the function is only
     * looked up. Otherwise the variable changes as {@link Updates} describes.
     *
     * @param call the call
     * @return its code
     * @throws UnsupportedFormException if the runtime has no such function
     */
    @NotNull
    private StatementCode changing(@NotNull final HirExpr.UpdateBuiltin call) {
        final List<HirExpr> operands = Updates.operands(call);
        if (operands.stream().anyMatch(Expressions::isNever)) {
            final BuiltinFunction _ = Updates.function(call);
            return this.diverging(operands);
        }
        return this.updates.compile(call);
    }

    /**
     * Compiles operands of which one has the type {@code never}.
     *
     * <p>The operands before it run and are dropped. Those after it are never reached; they are compiled all the same,
     * because what they name may hold an unsupported form.
     *
     * @param operands operands in the order of evaluation
     * @return code that does not complete normally
     * @throws IllegalArgumentException if every operand has a value
     */
    @NotNull
    private StatementCode diverging(@NotNull final List<HirExpr> operands) {
        if (operands.stream().noneMatch(Expressions::isNever)) {
            throw new IllegalArgumentException("an expression of the type never has only operands with a value");
        }
        int first = 0;
        while (!isNever(operands.get(first))) {
            first++;
        }
        final Carrier[] carriers = new Carrier[first];
        final Object[] before = new Object[first];
        for (int index = 0; index < first; index++) {
            carriers[index] = this.carrier(operands.get(index));
            before[index] = this.value(operands.get(index), carriers[index]);
        }
        final StatementCode leaving = this.asStatement(operands.get(first));
        for (final HirExpr operand : operands.subList(first + 1, operands.size())) {
            final StatementCode _ = this.asStatement(operand);
        }
        if (first == 0) {
            return leaving;
        }
        return (frame, context) -> {
            Invocation.drop(carriers, before, frame, context);
            return leaving.execute(frame, context);
        };
    }

    /**
     * Requires that the arguments of a call that is never reached fit its function, and schedules that function.
     *
     * @param node call of a function, a method or a value with an operand of the type {@code never}
     * @param operands its operands in the order of evaluation
     * @throws IllegalArgumentException if an argument that has a value does not fit the type of the function
     */
    private void requireArguments(@NotNull final HirExpr node, @NotNull final List<HirExpr> operands) {
        if (node instanceof final HirExpr.CallValue call && isNever(call.callee())) {
            return;
        }
        final CheckType function = this.callee(node);
        final List<HirExpr> arguments = node instanceof HirExpr.CallValue
                ? operands.subList(1, operands.size()) : operands;
        final Carrier[] carriers = carriers(function, arguments.size());
        for (int index = 0; index < carriers.length; index++) {
            final HirExpr argument = arguments.get(index);
            if (!isNever(argument) && this.carrier(argument) != carriers[index]) {
                throw unfit(function);
            }
        }
    }

    /**
     * Returns the type of the function a call runs; an item function is scheduled for compilation.
     *
     * @param node call of a function, a method or a value
     * @return function type of the callee
     * @throws IllegalArgumentException if the callee is no function
     */
    @NotNull
    private CheckType callee(@NotNull final HirExpr node) {
        return switch (node) {
            case final HirExpr.Call call -> this.linker.target(call.function()).signature().functionType();
            case final HirExpr.CallMethod call -> this.linker.target(call.method()).signature().functionType();
            case final HirExpr.CallValue call -> {
                final CheckType type = call.callee().type();
                if (type.form() != CheckType.Form.FUNCTION) {
                    throw new IllegalArgumentException("a value of the type " + type.name() + " cannot be called");
                }
                yield type;
            }
            default -> throw refuse(node);
        };
    }

    /**
     * Returns the carriers of the parameters of a function.
     *
     * @param function function type
     * @param arguments number of arguments of the call
     * @return one carrier per argument
     * @throws IllegalArgumentException if the function has another number of parameters
     */
    @NotNull
    private static Carrier[] carriers(@NotNull final CheckType function, final int arguments) {
        final List<CheckType> types = function.arguments();
        if (types.size() != arguments + 1) {
            throw unfit(function);
        }
        final Carrier[] carriers = new Carrier[arguments];
        for (int index = 0; index < arguments; index++) {
            carriers[index] = Carrier.of(types.get(index));
        }
        return carriers;
    }

    /**
     * Creates the failure for a call whose operands or result do not fit its function.
     *
     * @param function function type
     * @return exception to throw
     */
    @NotNull
    private static IllegalArgumentException unfit(@NotNull final CheckType function) {
        return new IllegalArgumentException("a call does not fit the type " + function.name());
    }

    /**
     * Compiles a call with all its operands.
     *
     * @param node call of a function, a method or a value
     * @return the call, to be run by the code object of the node
     * @throws IllegalArgumentException if the node does not fit the type of the function
     */
    @NotNull
    private Invocation invocation(@NotNull final HirExpr node) {
        return switch (node) {
            case final HirExpr.Call call -> {
                final Target target = this.linker.target(call.function());
                yield this.invocation(call, call.arguments(), this.callee(call),
                        call.function().name().text(), (_, _) -> target);
            }
            case final HirExpr.CallMethod call -> {
                final Target target = this.linker.target(call.method());
                yield this.invocation(call, call.arguments(), this.callee(call),
                        call.method().owner().name().text() + "::" + call.method().name(), (_, _) -> target);
            }
            case final HirExpr.CallValue call -> this.invocation(call, call.arguments(), this.callee(call),
                    CLOSURE_NAME, this.asObject(call.callee()));
            default -> throw refuse(node);
        };
    }

    /**
     * Compiles the arguments of a call against the type of its function.
     *
     * @param node call of a function, a method or a value
     * @param arguments its arguments
     * @param function function type of the callee
     * @param name guest-visible name of the callee
     * @param callee code of the callee
     * @return the call
     * @throws IllegalArgumentException if the arguments or the result do not fit the type
     */
    @NotNull
    private Invocation invocation(@NotNull final HirExpr node, @NotNull final List<HirExpr> arguments,
                                  @NotNull final CheckType function, @NotNull final String name,
                                  @NotNull final ObjectCode callee) {
        final Carrier[] carriers = carriers(function, arguments.size());
        if (!function.arguments().getLast().equals(node.type())) {
            throw unfit(function);
        }
        final Object[] codes = new Object[carriers.length];
        for (int index = 0; index < carriers.length; index++) {
            codes[index] = this.value(arguments.get(index), carriers[index]);
        }
        return new Invocation(new GuestCallSite(name, node.span()), callee, carriers, codes);
    }

    /**
     * Compiles an operand of a call in value form.
     *
     * @param expression operand
     * @param carrier carrier the operand must have
     * @return code of the interface the carrier names
     */
    @NotNull
    Object value(@NotNull final HirExpr expression, @NotNull final Carrier carrier) {
        return switch (carrier) {
            case LONG -> this.asLong(expression);
            case DOUBLE -> this.asDouble(expression);
            case BOOLEAN -> this.asBoolean(expression);
            case OBJECT -> this.asObject(expression);
        };
    }

    /**
     * Compiles the body of a closure and the way its captured locals travel.
     *
     * @param node closure expression
     * @return what all values of the expression share
     * @throws IllegalArgumentException if the node does not fit its type
     */
    @NotNull
    private Closure.Form closure(@NotNull final HirExpr.Closure node) {
        final List<CheckType> types = node.type().arguments();
        if (node.type().form() != CheckType.Form.FUNCTION || types.size() != node.parameters().size() + 1) {
            throw new IllegalArgumentException("a closure does not fit the type " + node.type().name());
        }
        final Expressions inner = new Expressions("script closure", this.linker, this.depth, null);
        final int[] parameters = inner.parameters(node.parameters(), types.subList(0, types.size() - 1));
        final Copies objects = new Copies();
        final Copies primitives = new Copies();
        for (final LocalId capture : node.captures()) {
            final Slots.Slot source = this.slots.find(capture);
            final Slots.Slot slot = inner.slots.declare(capture, source.carrier());
            // a local without a carrier never has a value, so no closure is created where it is captured
            if (source.carrier() != null) {
                (source.carrier().slotKind() == SlotKind.OBJECT ? objects : primitives)
                        .add(source.index(), slot.index());
            }
        }
        final Unit unit = inner.unit(parameters, node.body(), types.getLast());
        return new Closure.Form(unit, objects.sources(), objects.targets(), primitives.sources(),
                primitives.targets());
    }

    /**
     * Compiles a {@code return}.
     *
     * @param node return node
     * @return code that stores the value and completes with {@link Completion#RETURN}
     */
    @NotNull
    private StatementCode returning(@NotNull final HirExpr.Return node) {
        final CheckType type = node.value() == null ? CheckType.UNIT : node.value().type();
        this.recordReturn(type);
        if (node.value() != null && type.form() != CheckType.Form.UNIT) {
            // the code of the value stands for the return, so the object counted for this node does not exist
            this.leaveObject();
            final StatementCode code = this.asTail(node.value());
            this.objects++;
            return code;
        }
        final StatementCode value = node.value() == null ? NOTHING : this.asTail(node.value());
        return (frame, context) -> {
            final Completion completion = value.execute(frame, context);
            if (completion != Completion.NORMAL) {
                return completion;
            }
            frame.returnValue(XiniVariant.unit());
            return Completion.RETURN;
        };
    }

    /**
     * Notes that a {@code ?} may leave the body.
     *
     * @param type type of its operand, whose absent value or error becomes the result
     */
    void recordFailure(@NotNull final CheckType type) {
        this.usesJump = true;
        this.failures.add(type);
    }

    /**
     * Compiles an operation on a composite whose result is boxed.
     *
     * @param expression field access, index access, {@code ??} or {@code ?}
     * @return code of the boxed value
     */
    @NotNull
    private ObjectCode boxed(@NotNull final HirExpr expression) {
        return switch (expression) {
            case final HirExpr.Field field -> this.composites.field(field);
            case final HirExpr.Index index -> this.composites.index(index);
            case final HirExpr.Coalesce coalesce -> this.composites.coalesce(coalesce);
            case final HirExpr.Try attempt -> this.composites.attempt(attempt);
            default -> throw refuse(expression);
        };
    }

    /**
     * Compiles a loop or a jump out of one, without the value the loop may have.
     *
     * @param expression loop, {@code break} or {@code continue}
     * @return code that completes normally when a loop ends
     */
    @NotNull
    private StatementCode looping(@NotNull final HirExpr expression) {
        return switch (expression) {
            case final HirExpr.Loop loop -> this.loops.loop(loop, this.loops.result(loop));
            case final HirExpr.While loop -> this.loops.whileLoop(loop);
            case final HirExpr.ForEach loop -> this.loops.forEach(loop);
            case final HirExpr.ForRange loop -> this.loops.forRange(loop);
            case final HirExpr.Break jump -> this.loops.breaking(jump);
            case final HirExpr.Continue _ -> this.loops.continuing();
            default -> throw refuse(expression);
        };
    }

    /**
     * Compiles a loop whose value is the result of the body.
     *
     * @param loop loop with a value
     * @return code that moves the value to the return register
     */
    @NotNull
    private StatementCode loopResult(@NotNull final HirExpr.Loop loop) {
        final Slots.Slot result = Objects.requireNonNull(this.loops.result(loop), "result");
        final StatementCode code = this.loops.loop(loop, result);
        final int slot = result.index();
        final boolean isObject = result.carrier() == Carrier.OBJECT;
        final boolean isDouble = result.carrier() == Carrier.DOUBLE;
        return (frame, context) -> {
            final Completion completion = code.execute(frame, context);
            if (completion != Completion.NORMAL) {
                return completion;
            }
            if (isObject) {
                frame.returnValue(frame.get(slot));
            } else {
                frame.returnLong(isDouble ? Double.doubleToRawLongBits(frame.getDouble(slot)) : frame.getLong(slot));
            }
            return Completion.RETURN;
        };
    }

    /**
     * Compiles a {@code match} whose arms are statements or results.
     *
     * @param node expression
     * @param form form of the arms
     * @return code that runs one arm and completes as it does
     */
    @NotNull
    private StatementCode matching(@NotNull final HirExpr.Match node,
                                   @NotNull final Function<HirExpr, StatementCode> form) {
        final Arms<StatementCode> arms = this.arms(node, form);
        final StatementCode[] bodies = arms.bodies().toArray(StatementCode[]::new);
        return (frame, context) -> {
            final Completion completion = arms.scrutinee().execute(frame, context);
            return completion == Completion.NORMAL ? bodies[arms.choose(frame, context)].execute(frame, context)
                    : completion;
        };
    }

    /**
     * Compiles the parts of a {@code match}.
     *
     * @param <T> code of an arm
     * @param node expression
     * @param form form of the arms
     * @return the parts
     */
    @NotNull
    private <T> Arms<T> arms(@NotNull final HirExpr.Match node, @NotNull final Function<HirExpr, T> form) {
        final Slots.Slot slot = this.patterns.tested(node.scrutinee());
        final StatementCode scrutinee = this.holding(slot, node.scrutinee());
        final List<BooleanCode> tests = new ArrayList<>(node.arms().size());
        final List<T> bodies = new ArrayList<>(node.arms().size());
        for (final HirExpr.Match.Arm arm : node.arms()) {
            this.enterLevel(arm.span());
            final BooleanCode pattern = this.patterns.compile(arm.pattern(), slot);
            if (arm.guard() == null) {
                tests.add(pattern);
            } else {
                this.enterObject();
                final BooleanCode guard = this.asBoolean(arm.guard());
                this.leaveObject();
                tests.add((frame, context) -> pattern.executeBoolean(frame, context)
                        && guard.executeBoolean(frame, context));
            }
            bodies.add(form.apply(arm.body()));
            this.depth--;
        }
        return new Arms<>(scrutinee, tests.toArray(BooleanCode[]::new), bodies);
    }

    /**
     * Compiles the evaluation of a value that patterns test.
     *
     * <p>The store and the code around it count as one object: both are small, and a tree may nest tested values as
     * deep as it has levels.
     *
     * @param slot slot of the value
     * @param value tested expression
     * @return code that stores the value
     */
    @NotNull
    private StatementCode holding(@NotNull final Slots.Slot slot, @NotNull final HirExpr value) {
        this.leaveObject();
        final StatementCode code = this.storing(slot, value);
        this.objects++;
        return code;
    }

    /**
     * Returns the number of value expressions around the current node.
     *
     * @return zero where a jump is an ordinary completion all the way to the end of the body
     */
    int valueDepth() {
        return this.valueDepth;
    }

    /**
     * Returns the compiler of composite values, which also knows the layouts.
     *
     * @return the helper of this body
     */
    @NotNull
    Composites composites() {
        return this.composites;
    }

    /**
     * Notes that the body returns from the current position.
     *
     * @param type type of the returned value; {@code never} if the value itself leaves
     * @throws IllegalArgumentException if the body already returns a value of another type
     */
    private void recordReturn(@NotNull final CheckType type) {
        if (this.valueDepth > 0) {
            this.usesJump = true;
        }
        if (type.hasError()) {
            throw erroneous();
        }
        if (type.form() == CheckType.Form.NEVER) {
            return;
        }
        if (this.returned != null && !this.returned.equals(type)) {
            throw new IllegalArgumentException("a body returns " + this.returned.name() + " and " + type.name());
        }
        this.returned = type;
    }

    /**
     * Compiles the statements of a block that yields a value.
     *
     * @param block block with a tail
     * @return code of the statements, or {@code null} if there are none
     */
    @Nullable
    private StatementCode prelude(@NotNull final HirExpr.Block block) {
        tail(block);
        return block.statements().isEmpty() ? null : this.inner(() -> this.sequence(block, null));
    }

    /**
     * Compiles statement code that runs inside the code object of the current node.
     *
     * @param compilation compiles the statement code
     * @return the compiled code
     */
    @NotNull
    StatementCode inner(@NotNull final Supplier<StatementCode> compilation) {
        this.enterObject();
        final StatementCode code = compilation.get();
        this.leaveObject();
        return code;
    }

    /**
     * Compiles the statements of a block and, if wanted, its tail.
     *
     * @param block block
     * @param tail how the tail is compiled, or {@code null} to leave it out
     * @return code that runs them in order up to the first that does not complete normally
     */
    @NotNull
    private StatementCode sequence(@NotNull final HirExpr.Block block,
                                   @Nullable final Function<HirExpr, StatementCode> tail) {
        final List<StatementCode> codes = new ArrayList<>(block.statements().size() + 1);
        for (final HirStmt statement : block.statements()) {
            codes.add(this.statement(statement));
        }
        if (tail != null && block.tail() != null) {
            codes.add(tail.apply(block.tail()));
        }
        if (codes.isEmpty()) {
            return NOTHING;
        }
        if (codes.size() == 1) {
            return codes.getFirst();
        }
        final StatementCode[] steps = codes.toArray(StatementCode[]::new);
        return (frame, context) -> {
            for (final StatementCode step : steps) {
                final Completion completion = step.execute(frame, context);
                if (completion != Completion.NORMAL) {
                    return completion;
                }
            }
            return Completion.NORMAL;
        };
    }

    /**
     * Compiles an {@code if} that is no value.
     *
     * @param node conditional
     * @param form how the blocks are compiled
     * @return code that runs the chosen block, or nothing without one
     */
    @NotNull
    private StatementCode conditional(@NotNull final HirExpr.If node,
                                      @NotNull final Function<HirExpr, StatementCode> form) {
        final List<BooleanCode> conditions = new ArrayList<>();
        final List<StatementCode> codes = this.blocks(node, conditions, form);
        if (node.otherwise() == null) {
            codes.add(NOTHING);
        }
        final StatementCode[] blocks = codes.toArray(StatementCode[]::new);
        final BooleanCode[] tests = conditions.toArray(BooleanCode[]::new);
        return (frame, context) -> blocks[select(tests, frame, context)].execute(frame, context);
    }

    /**
     * Compiles the conditions and blocks of an {@code if} in source order.
     *
     * @param <T> code interface of the blocks
     * @param node conditional
     * @param conditions receives one condition per branch
     * @param form how the blocks are compiled
     * @return one code per branch, followed by that of the {@code else} block if there is one
     */
    @NotNull
    private <T> List<T> blocks(@NotNull final HirExpr.If node, @NotNull final List<BooleanCode> conditions,
                               @NotNull final Function<HirExpr, T> form) {
        final List<T> codes = new ArrayList<>(node.branches().size() + 1);
        for (final HirExpr.If.Branch branch : node.branches()) {
            this.enterLevel(branch.block().span());
            conditions.add(this.asBoolean(branch.condition()));
            codes.add(form.apply(branch.block()));
            this.depth--;
        }
        if (node.otherwise() != null) {
            codes.add(form.apply(node.otherwise()));
        }
        return codes;
    }

    /**
     * Compiles an expression of the type {@code never} where a value is expected.
     *
     * @param expression expression of the type {@code never}
     * @return its statement form, to be run by {@link #left}
     */
    @NotNull
    private StatementCode leaving(@NotNull final HirExpr expression) {
        this.valueDepth++;
        this.enterObject();
        final StatementCode code = this.asStatement(expression);
        this.leaveObject();
        this.valueDepth--;
        return code;
    }

    /**
     * Compiles the read of a configuration key.
     *
     * <p>The environment of the run reads the key, from the file of an {@code m::} read or else from the winning
     * definition, and charges what a read costs; the read itself charges nothing more. Its value is converted to the
     * carrier of the key's type, an absent value to {@code None} of an optional type. An absent value of any other type
     * traps with {@code XINI3007}: the state a run reads may have lost a key after the check, by a removal.
     *
     * <p>The read of a key that is a function of its section, the callee of a call such as {@code self.helper(2)},
     * reads nothing at run time: the function is compiled like an item function, from what the source answers, and
     * the read gives its cell.
     *
     * @param read read of a key with a value, or of a function
     * @return code of the boxed carrier, or code that gives the cell of the function
     * @throws UnsupportedFormException if the key is a function the source does not supply or has a type no
     *         configuration value can have
     */
    @NotNull
    private ObjectCode keyRead(@NotNull final HirExpr.KeyRead read) {
        if (read.type().form() == CheckType.Form.FUNCTION) {
            final CheckedScript function = this.linker.source().keyFunction(read.target());
            if (function == null) {
                throw refuse(read);
            }
            final Target target = this.linker.target(function);
            return (_, _) -> target;
        }
        final XiniType type = read.type().toKeyType();
        if (type == null) {
            throw refuse(read);
        }
        final XiniPath path = read.target().path();
        final ResourceId file = read.target().definingFile();
        final VariantTypes variants = this.linker.source().variants(read.type());
        return (frame, context) -> {
            final XiniValue value = Run.of(frame).environment().read(context, path, file);
            if (value == null && !type.isOptional()) {
                // The state the run reads may lack a key the checker saw, after a removal; that is the guest's trap.
                throw XiniTrap.of(context, XiniRuntimeCodes.ABSENT_VALUE,
                        Arg.text("method", "the read of the key `" + path + "`"), Arg.text("detail", ""));
            }
            return Values.fromModel(value, type, variants);
        };
    }

    /**
     * Compiles a section as a value: its path and the lookup of the run, which the methods of the value ask.
     *
     * @param section the node
     * @return code that makes the value
     */
    @NotNull
    private static ObjectCode sectionRead(@NotNull final HirExpr.SectionRead section) {
        final XiniPath path = section.target().path();
        return (frame, context) -> new SectionRef(path, Run.of(frame).environment());
    }

    /**
     * Converts the value of a literal, constant or symbol.
     *
     * @param expression one of the three nodes
     * @return the run-time value
     * @throws UnsupportedFormException if a constant has a type no configuration value can have and the source has no
     *         carrier for it
     */
    @NotNull
    Object constant(@NotNull final HirExpr expression) {
        if (expression instanceof final HirExpr.Constant constant) {
            final Object carrier = this.linker.source().constantCarrier(constant.item());
            if (carrier != null) {
                return carrier;
            }
        }
        final XiniType type = expression.type().toKeyType();
        if (type == null) {
            throw refuse(expression);
        }
        final XiniValue value = switch (expression) {
            case final HirExpr.Literal literal -> literal.value();
            case final HirExpr.Symbol symbol -> symbol.value();
            case final HirExpr.Constant constant -> this.linker.source().constant(constant.item());
            default -> throw refuse(expression);
        };
        return Values.fromModel(value, type, this.linker.source().variants(expression.type()));
    }

    /**
     * Converts the value of a literal in a pattern.
     *
     * @param literal pattern
     * @return the run-time value
     * @throws IllegalArgumentException if no configuration value has the type
     */
    @NotNull
    Object constant(@NotNull final HirPattern.Literal literal) {
        final XiniType type = literal.type().toKeyType();
        if (type == null) {
            throw new IllegalArgumentException("no literal has the type " + literal.type().name());
        }
        return Values.fromModel(literal.value(), type, this.linker.source().variants(literal.type()));
    }

    /**
     * Finds the slot a local is read from.
     *
     * @param node local node
     * @param carrier carrier of the node's type, or {@code null} for the type {@code never}
     * @return slot number, or -1 if the local never receives a value
     * @throws IllegalArgumentException if the local is not bound or holds another kind of value
     */
    private int slot(@NotNull final HirExpr.Local node, @Nullable final Carrier carrier) {
        final Slots.Slot slot = this.slots.find(node.local());
        if (slot.carrier() != null && slot.carrier() != carrier) {
            throw new IllegalArgumentException("the local " + node.local().index() + " is not bound as "
                    + node.type().name());
        }
        return slot.index();
    }

    /**
     * Returns the carrier of an expression with a value.
     *
     * @param expression expression
     * @return carrier of its type
     */
    @NotNull
    Carrier carrier(@NotNull final HirExpr expression) {
        if (expression.type().hasError()) {
            throw erroneous();
        }
        return Carrier.of(expression.type());
    }

    /**
     * Enters a node in value form.
     *
     * @param expression node
     * @param wanted carrier the parent computes with
     * @throws IllegalArgumentException if the node has another carrier or is an error
     */
    private void enterValue(@NotNull final HirExpr expression, @NotNull final Carrier wanted) {
        this.enter(expression);
        this.valueDepth++;
        if (Carrier.of(expression.type()) != wanted) {
            throw new IllegalArgumentException("the type " + expression.type().name() + " does not fit its operation");
        }
    }

    /**
     * Leaves a node entered by {@link #enterValue}.
     */
    private void leaveValue() {
        this.valueDepth--;
        this.leave();
    }

    /**
     * Enters a link of a chain of operators, which is a code object in value form and no level of the tree.
     *
     * @param link operation
     * @throws IllegalArgumentException if it has the error type
     */
    void enterLink(@NotNull final HirExpr.Binary link) {
        if (link.type().hasError()) {
            throw erroneous();
        }
        this.valueDepth++;
        this.enterObject();
    }

    /**
     * Leaves a link entered by {@link #enterLink}.
     */
    void leaveLink() {
        this.leaveObject();
        this.valueDepth--;
    }

    /**
     * Enters a node that becomes one level of the tree and one code object.
     *
     * @param expression node
     * @throws IllegalArgumentException if the node is an error, a block or an {@code if} that cannot give the value its
     *         type promises, or if the tree is too deep
     */
    private void enter(@NotNull final HirExpr expression) {
        if (expression instanceof HirExpr.Error || expression.type().hasError()) {
            throw erroneous();
        }
        requireValue(expression);
        this.enterLevel(expression.span());
        this.enterObject();
    }

    /**
     * Leaves a node entered by {@link #enter}.
     */
    private void leave() {
        this.leaveObject();
        this.depth--;
    }

    /**
     * Enters one level of the tree.
     *
     * @param span location of the node
     * @throws IllegalArgumentException if the tree is deeper than the type checker allows
     */
    private void enterLevel(@NotNull final Span span) {
        this.depth++;
        if (this.depth > TypeChecker.MAX_DEPTH) {
            throw new IllegalArgumentException("the script tree is deeper than " + TypeChecker.MAX_DEPTH
                    + " levels at offset " + span.start());
        }
    }

    /**
     * Counts one code object around everything compiled until {@link #leaveObject()}.
     */
    void enterObject() {
        this.objects++;
        this.height = Math.max(this.height, this.objects);
    }

    /**
     * Takes back one {@link #enterObject()}.
     */
    void leaveObject() {
        this.objects--;
    }

    /**
     * Returns the tail of a block that yields a value.
     *
     * @param block block with a value type
     * @return its tail
     * @throws IllegalArgumentException if there is none
     */
    @NotNull
    private static HirExpr tail(@NotNull final HirExpr.Block block) {
        if (block.tail() == null) {
            throw new IllegalArgumentException("a block of the type " + block.type().name() + " has no tail");
        }
        return block.tail();
    }

    /**
     * Requires the tail of a block and the {@code else} block of an {@code if} that have another type than {@code ()}.
     *
     * <p>Every node is entered before it is compiled, so this holds in each form a node is compiled to. A block of the
     * type {@code never} may lack the tail, because its statements leave it.
     *
     * @param node any node
     * @throws IllegalArgumentException if the part that gives the value is missing
     */
    private static void requireValue(@NotNull final HirExpr node) {
        if (node.type().form() == CheckType.Form.UNIT) {
            return;
        }
        if (node instanceof final HirExpr.If conditional && conditional.otherwise() == null) {
            throw new IllegalArgumentException("an if of the type " + node.type().name() + " has no else block");
        }
        if (node instanceof final HirExpr.Block block && !isNever(block)) {
            final HirExpr _ = tail(block);
        }
    }

    /**
     * Evaluates conditions up to the first that holds.
     *
     * @param conditions conditions in source order
     * @param frame active frame
     * @param context active execution context
     * @return index of the condition that holds, or their number if none does
     */
    private static int select(@NotNull final BooleanCode[] conditions, @NotNull final Frame frame,
                              @NotNull final ExecutionContext context) {
        for (int index = 0; index < conditions.length; index++) {
            if (conditions[index].executeBoolean(frame, context)) {
                return index;
            }
        }
        return conditions.length;
    }

    /**
     * Runs statements inside a value expression and jumps if they do not complete normally.
     *
     * @param code statements
     * @param frame active frame
     * @param context active execution context
     */
    private static void complete(@NotNull final StatementCode code, @NotNull final Frame frame,
                                 @NotNull final ExecutionContext context) {
        final Completion completion = code.execute(frame, context);
        if (completion != Completion.NORMAL) {
            throw jump(completion);
        }
    }

    /**
     * Runs code of the type {@code never} inside a value expression.
     *
     * @param code code that does not complete normally
     * @param frame active frame
     * @param context active execution context
     * @return the jump to throw
     * @throws IllegalStateException if the code completed normally
     */
    @NotNull
    private static RuntimeException left(@NotNull final StatementCode code, @NotNull final Frame frame,
                                         @NotNull final ExecutionContext context) {
        final Completion completion = code.execute(frame, context);
        if (completion == Completion.NORMAL) {
            throw new IllegalStateException("an expression of the type never completed");
        }
        return jump(completion);
    }

    /**
     * Finds the jump that carries a completion through value expressions.
     *
     * @param completion abrupt completion
     * @return the shared jump
     */
    @NotNull
    private static RuntimeException jump(@NotNull final Completion completion) {
        return switch (completion) {
            case BREAK -> LoopJump.BREAK;
            case CONTINUE -> LoopJump.CONTINUE;
            case RETURN, NORMAL -> ReturnJump.INSTANCE;
        };
    }

    /**
     * Returns the source of the compilation.
     *
     * @return supplier of functions, constants, layouts and host signatures
     */
    @NotNull
    CompileSource source() {
        return this.linker.source();
    }

    /**
     * Reports a node this backend does not compile.
     *
     * @param expression node
     * @return the exception to throw
     */
    @NotNull
    private static RuntimeException refuse(@NotNull final HirExpr expression) {
        return new UnsupportedFormException(expression.getClass().getSimpleName(), expression.span());
    }

    /**
     * Reports a tree that the type checker has found faulty.
     *
     * @return the exception to throw
     */
    @NotNull
    static IllegalArgumentException erroneous() {
        return new IllegalArgumentException("a tree with errors cannot be compiled");
    }

    /**
     * Reports the read of a local whose initial value never completes; no such read is ever reached.
     *
     * @return the exception to throw
     */
    @NotNull
    static IllegalStateException unbound() {
        return new IllegalStateException("a local without a value was read");
    }

    /**
     * Parts of a compiled {@code match}.
     *
     * @param <T> code of an arm
     * @param scrutinee code that stores the tested value
     * @param tests code of pattern and guard, per arm
     * @param bodies code of the arms
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Arms<T>(@NotNull StatementCode scrutinee, @NotNull BooleanCode[] tests, @NotNull List<T> bodies) {

        /**
         * Finds the first arm that matches and whose guard holds.
         *
         * @param frame frame with the tested value
         * @param context active execution context
         * @return number of the arm
         * @throws IllegalStateException if no arm matches, which the checker rules out
         */
        private int choose(@NotNull final Frame frame, @NotNull final ExecutionContext context) {
            final int arm = select(this.tests, frame, context);
            if (arm == this.tests.length) {
                throw new IllegalStateException("no arm of a match fits its value");
            }
            return arm;
        }
    }

    /**
     * Collects pairs of slots to copy between.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Copies {

        /**
         * Slots to copy from.
         */
        @NotNull
        private final List<Integer> from = new ArrayList<>();

        /**
         * Slots to copy to, in the same order.
         */
        @NotNull
        private final List<Integer> to = new ArrayList<>();

        /**
         * Adds one pair.
         *
         * @param source slot to copy from
         * @param target slot to copy to
         */
        private void add(final int source, final int target) {
            this.from.add(source);
            this.to.add(target);
        }

        /**
         * Returns the slots to copy from.
         *
         * @return new array in the order of addition
         */
        private int @NotNull [] sources() {
            return this.from.stream().mapToInt(Integer::intValue).toArray();
        }

        /**
         * Returns the slots to copy to.
         *
         * @return new array in the order of addition
         */
        private int @NotNull [] targets() {
            return this.to.stream().mapToInt(Integer::intValue).toArray();
        }
    }
}
