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
import de.splatgames.aether.nodes.runtime.code.Completion;
import de.splatgames.aether.nodes.runtime.code.StatementCode;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.ScriptEnvironment;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.Values;
import de.splatgames.aether.xini.runtime.value.VariantTypes;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Compiles the write of a key in the body of a {@code mut fn}.
 *
 * <p>A compound write reads the old value of the key first, through the run, so that it sees an earlier write of the
 * same call; then the value is evaluated in the carrier of the key's type. The write costs one step and the
 * allocation units of its value, both charged before the value is converted, so a value too deep to convert or a
 * budget that is spent ends the call before anything is logged. The converted value goes to the run's environment,
 * which checks and logs it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Writes {

    /**
     * Compiler of the body.
     */
    @NotNull
    private final Expressions expressions;

    /**
     * Slots of the body.
     */
    @NotNull
    private final Slots slots;

    /**
     * Compiler of the operators.
     */
    @NotNull
    private final Operators operators;

    /**
     * Source of the layouts of declared types.
     *
     * @since 0.2.0
     */
    @NotNull
    private final CompileSource source;

    /**
     * Creates the compiler of the writes of one body.
     *
     * @param expressions compiler of the body
     * @param slots slots of the body
     * @param operators compiler of the operators
     * @param source source of the layouts of declared types
     */
    Writes(@NotNull final Expressions expressions, @NotNull final Slots slots, @NotNull final Operators operators,
           @NotNull final CompileSource source) {
        this.expressions = expressions;
        this.slots = slots;
        this.operators = operators;
        this.source = source;
    }

    /**
     * Compiles one write.
     *
     * @param write the statement
     * @return its code
     * @throws UnsupportedFormException if no configuration value has the type of the key
     * @throws IllegalArgumentException if the operator has no meaning for the type of the key
     */
    @NotNull
    StatementCode compile(@NotNull final HirStmt.WriteKey write) {
        final CheckType type = write.type();
        final XiniType keyType = type.toKeyType();
        if (keyType == null) {
            throw new UnsupportedFormException(write.getClass().getSimpleName(), write.span());
        }
        final XiniPath path = write.target().path();
        final VariantTypes types = this.source.variants(type);
        final Operands value = new Operands(this.expressions, 1);
        final BinaryOperator operator = write.operator();
        final Slots.Slot old;
        if (operator == null) {
            old = null;
            value.add(write.value(), type);
        } else {
            final Carrier carrier = Carrier.of(type);
            final Slots.Slot temporary = this.slots.temporary(carrier);
            final int slot = temporary.index();
            final Span span = write.span();
            this.expressions.enterObject();
            value.add(carrier, switch (carrier) {
                case LONG -> this.operators.binaryLong(operator, type, (frame, _) -> frame.getLong(slot),
                        write.value(), span);
                case DOUBLE -> this.operators.binaryDouble(operator, type, (frame, _) -> frame.getDouble(slot),
                        write.value());
                case OBJECT -> this.operators.binaryObject(operator, type, (frame, _) -> frame.get(slot),
                        write.value(), span);
                case BOOLEAN -> throw Operators.illTyped(operator.symbol(), type);
            });
            this.expressions.leaveObject();
            old = temporary;
        }
        final ResourceId file = write.target().definingFile();
        return (frame, context) -> {
            if (old != null) {
                old.store(frame, read(context, Run.of(frame).environment(), path, file, keyType, types));
            }
            final Object result = value.first(frame, context);
            context.step();
            context.allocate(Values.weight(result));
            final XiniValue model = Values.toModel(context, result, keyType, types);
            Run.of(frame).environment().write(context, path, model);
            return Completion.NORMAL;
        };
    }

    /**
     * Reads the old value of a key for a compound write.
     *
     * @param context active context
     * @param environment environment of the run
     * @param path the key
     * @param file file of the definition the checker resolved
     * @param type type of the key
     * @param variants layouts for the type of the key
     * @return the run-time value
     * @throws XiniTrap if the key has no value
     */
    @NotNull
    private static Object read(@NotNull final ExecutionContext context,
                               @NotNull final ScriptEnvironment environment,
                               @NotNull final XiniPath path, @Nullable final ResourceId file,
                               @NotNull final XiniType type, @NotNull final VariantTypes variants) {
        final XiniValue value = environment.read(context, path, file);
        if (value == null && !type.isOptional()) {
            throw XiniTrap.of(context, XiniRuntimeCodes.ABSENT_VALUE,
                    Arg.text("method", "the read of the key `" + path + "`"), Arg.text("detail", ""));
        }
        return Values.fromModel(value, type, variants);
    }
}
