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

package de.splatgames.aether.xini.script.type;

import de.splatgames.aether.nodes.analysis.unify.InferenceVar;
import de.splatgames.aether.nodes.analysis.unify.TypeStructure;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Adapts {@link CheckType} to the framework's structural unifier.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=unifyBuiltInGenerics :
 * final UnificationTable<CheckType> table = UnificationTable.create();
 * final CheckType key = CheckType.variable(table.newVar(0));
 * final CheckType value = CheckType.variable(table.newVar(0));
 * final CheckType inferred = CheckType.mapOf(key, CheckType.listOf(value));
 * final CheckType actual = CheckType.mapOf(CheckType.STRING, CheckType.listOf(CheckType.INT));
 * final Unifier<CheckType> unifier = Unifier.of(table, XiniTypeStructure.INSTANCE);
 * unifier.unify(inferred, actual);
 * final String resolved = unifier.resolve(inferred).name();
 * final boolean poisonUnifies = unifier.unify(CheckType.ERROR, CheckType.INT) instanceof UnifyResult.Unified;
 * return List.of(resolved, poisonUnifies);
 * }
 * <!-- @formatter:on -->
 *
 * <p>The adapter is stateless, immutable and thread-safe. Rebuilding never rejects a type for size or depth; callers
 * inspect {@link CheckType#withinLimits()} after unification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.analysis.unify.Unifier
 */
public final class XiniTypeStructure implements TypeStructure<CheckType> {

    /**
     * Shared stateless adapter.
     */
    @NotNull
    public static final XiniTypeStructure INSTANCE = new XiniTypeStructure();

    /**
     * Restricts construction to the shared instance.
     */
    private XiniTypeStructure() {
    }

    /**
     * Returns the variable payload of a variable term.
     *
     * @param type term to inspect
     * @return variable handle, or {@code null}
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @Nullable
    @Override
    public InferenceVar asVariable(@NotNull final CheckType type) {
        return Objects.requireNonNull(type, "type").variable();
    }

    /**
     * Wraps a framework variable as a checker term.
     *
     * @param variable variable handle
     * @return variable term
     * @throws NullPointerException if {@code variable} is {@code null}
     */
    @NotNull
    @Override
    public CheckType fromVariable(@NotNull final InferenceVar variable) {
        return CheckType.variable(Objects.requireNonNull(variable, "variable"));
    }

    /**
     * Tests constructor shape without visiting children.
     *
     * @param a first non-variable, non-error term
     * @param b second non-variable, non-error term
     * @return whether children can be unified pairwise
     * @throws NullPointerException if either argument is {@code null}
     */
    @Override
    public boolean sameShape(@NotNull final CheckType a, @NotNull final CheckType b) {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
        if (a.form() != b.form()) {
            return false;
        }
        return switch (a.form()) {
            case ATOM -> Objects.equals(a.atom(), b.atom())
                    && Objects.equals(a.declaration(), b.declaration())
                    && Objects.equals(a.origin(), b.origin());
            case VARIABLE -> Objects.equals(a.variable(), b.variable());
            case TUPLE, FUNCTION -> a.arguments().size() == b.arguments().size();
            default -> true;
        };
    }

    /**
     * Returns the direct child count.
     *
     * @param type term to inspect
     * @return non-negative child count
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @Override
    public @Range(from = 0, to = Integer.MAX_VALUE) int arity(@NotNull final CheckType type) {
        return Objects.requireNonNull(type, "type").arguments().size();
    }

    /**
     * Returns one direct child.
     *
     * @param type term to inspect
     * @param index zero-based child index
     * @return requested child
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IndexOutOfBoundsException if {@code index} is outside the child range
     */
    @NotNull
    @Override
    public CheckType child(@NotNull final CheckType type,
                           @Range(from = 0, to = Integer.MAX_VALUE) final int index) {
        return Objects.requireNonNull(type, "type").arguments().get(index);
    }

    /**
     * Rebuilds a term with replacement children.
     *
     * @param type original term
     * @param children replacement children
     * @return rebuilt term, or {@code type} when every child is identical
     * @throws NullPointerException if an argument or child is {@code null}
     * @throws IllegalArgumentException if the child count differs
     */
    @NotNull
    @Override
    public CheckType withChildren(@NotNull final CheckType type,
                                  @NotNull @Unmodifiable final List<CheckType> children) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(children, "children");
        return type.withArguments(children);
    }

    /**
     * Recognizes the poison term.
     *
     * @param type term to inspect
     * @return whether the term is {@link CheckType#ERROR}
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @Override
    public boolean isError(@NotNull final CheckType type) {
        return Objects.requireNonNull(type, "type").form() == CheckType.Form.ERROR;
    }
}
