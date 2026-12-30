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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Tracks the locals that are visible at one point of a body.
 *
 * <p>Each name maps to a stack of bindings in a hash map, and each open block keeps the list of names it declared.
 * A lookup is one hash probe and leaving a block costs as much as the block declared, so a body of twenty thousand
 * {@code let} statements is linear. A scope chain that is walked on every lookup would make the same body quadratic.
 *
 * <p>Every binding gets the next {@link LocalId} index; an index is never reused after its block ends. Declaring a name
 * that the same block already declared records a {@link Shadow} for the type-change lint.
 *
 * <p>The instance is confined to the checker that owns it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LocalScopes {

    /**
     * What a new name for a binding changes in the source.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    enum Renaming {
        /**
         * Only the name.
         */
        NAME,
        /**
         * The name is also the one of a field, which has to stay.
         */
        FIELD,
        /**
         * Several places hold the name.
         */
        NONE
    }

    /**
     * One declared local.
     *
     * <p>The read counter is the only mutable part.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Binding {
        /**
         * Identity in the body.
         */
        @NotNull private final LocalId id;
        /**
         * Type, possibly still an inference variable.
         */
        @NotNull private CheckType type;
        /**
         * Whether the binding was declared {@code let mut}.
         */
        private final boolean mutable;
        /**
         * Nesting depth of the declaring block.
         */
        private final int block;
        /**
         * Span of the declared name.
         */
        @NotNull private final Span span;
        /**
         * Whether the binding is a parameter of the function or of a closure.
         */
        private final boolean parameter;
        /**
         * Number of reads.
         */
        private int reads;
        /**
         * What a new name for the binding changes in the source.
         *
         * @since 0.2.0
         */
        @NotNull private Renaming renaming = Renaming.NAME;
        /**
         * Whether {@code mut} in front of the name makes the binding mutable.
         *
         * @since 0.2.0
         */
        private boolean changeable;

        /**
         * Stores one binding.
         *
         * @param id identity
         * @param type type
         * @param mutable whether it was declared mutable
         * @param block depth of the declaring block
         * @param span span of the declared name
         * @param parameter whether it is a parameter
         */
        private Binding(@NotNull final LocalId id, @NotNull final CheckType type, final boolean mutable,
                        final int block, @NotNull final Span span, final boolean parameter) {
            this.id = id;
            this.type = type;
            this.mutable = mutable;
            this.block = block;
            this.span = span;
            this.parameter = parameter;
        }

        /**
         * Returns the identity.
         *
         * @return the local identity
         */
        @NotNull
        LocalId id() {
            return this.id;
        }

        /**
         * Returns the type.
         *
         * @return the type, possibly an unbound variable
         */
        @NotNull
        CheckType type() {
            return this.type;
        }

        /**
         * Replaces the type {@code never} of a name whose first alternative cannot match by the one of another
         * alternative, which is the one that gives the name its value.
         *
         * @param other the type in the other alternative
         * @throws NullPointerException if {@code other} is {@code null}
         * @throws IllegalStateException if the name has another type already
         */
        void widen(@NotNull final CheckType other) {
            if (this.type.form() != CheckType.Form.NEVER) {
                throw new IllegalStateException("a value of this type may exist: " + this.type);
            }
            this.type = Objects.requireNonNull(other, "other");
        }

        /**
         * Reports whether the binding is mutable.
         *
         * @return whether it was declared {@code let mut}
         */
        boolean mutable() {
            return this.mutable;
        }

        /**
         * Returns the span of the declared name.
         *
         * @return the span
         */
        @NotNull
        Span span() {
            return this.span;
        }

        /**
         * Reports whether the binding is a parameter.
         *
         * @return whether it is a parameter
         */
        boolean parameter() {
            return this.parameter;
        }

        /**
         * Returns the number of reads.
         *
         * @return the count of reads
         */
        int reads() {
            return this.reads;
        }

        /**
         * Tells what a new name for the binding changes in the source.
         *
         * @return the way to give a name that is not used another one
         * @since 0.2.0
         */
        @NotNull
        Renaming renaming() {
            return this.renaming;
        }

        /**
         * Records what a new name for the binding changes in the source.
         *
         * @param way the way; {@link Renaming#NONE} stays
         * @since 0.2.0
         */
        void renamedAs(@NotNull final Renaming way) {
            if (this.renaming != Renaming.NONE) {
                this.renaming = way;
            }
        }

        /**
         * Reports whether {@code mut} in front of the name makes the binding mutable.
         *
         * @return whether a {@code let} without {@code mut} declares the plain name
         * @since 0.2.0
         */
        boolean changeable() {
            return this.changeable;
        }

        /**
         * Reports whether the declaration has a place for a type behind the name.
         *
         * @return {@code true} for a parameter and for a plain name that {@code let} declares
         * @since 0.2.0
         */
        boolean takesType() {
            return this.parameter || this.mutable || this.changeable;
        }

        /**
         * Records that a {@code let} without {@code mut} declares the plain name.
         *
         * @since 0.2.0
         */
        void changeableByMut() {
            this.changeable = true;
        }

        /**
         * Counts one use without recording a capture, for an assignment that was reported.
         */
        void read() {
            this.reads++;
        }
    }

    /**
     * The locals of one closure.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Frame {
        /**
         * Depth of the outermost block of the closure.
         */
        private final int block;
        /**
         * Locals of surrounding bodies in the order of their first read.
         */
        @NotNull private final Set<LocalId> captures = new LinkedHashSet<>();
        /**
         * Locals the closure declares itself, parameters first.
         */
        @NotNull private final List<LocalId> locals = new ArrayList<>();
        /**
         * Number of parameters.
         */
        private int parameters;

        /**
         * Creates the locals of a closure.
         *
         * @param block depth of the outermost block of the closure
         */
        private Frame(final int block) {
            this.block = block;
        }

        /**
         * Returns the parameters.
         *
         * @return the identities in source order
         */
        @NotNull
        List<LocalId> parameters() {
            return this.locals.subList(0, this.parameters);
        }

        /**
         * Returns the captured locals.
         *
         * @return the identities in the order of the first read
         */
        @NotNull
        List<LocalId> captures() {
            return List.copyOf(this.captures);
        }

        /**
         * Returns the locals the closure declares itself.
         *
         * @return the identities in index order, parameters first
         */
        @NotNull
        List<LocalId> locals() {
            return this.locals;
        }
    }

    /**
     * A second declaration of one name in one block.
     *
     * @param previous the earlier binding
     * @param current the later binding
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Shadow(@NotNull Binding previous, @NotNull Binding current) {
        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Shadow {
            Objects.requireNonNull(previous, "previous");
            Objects.requireNonNull(current, "current");
        }
    }

    /**
     * Closures around the current point, innermost first.
     */
    @NotNull private final ArrayDeque<Frame> frames = new ArrayDeque<>();
    /**
     * Binding stacks by name.
     */
    @NotNull private final Map<String, ArrayDeque<Binding>> byName = new HashMap<>();
    /**
     * Names declared by each open block, innermost last.
     */
    @NotNull private final ArrayDeque<List<String>> undo = new ArrayDeque<>();
    /**
     * Every binding in allocation order.
     */
    @NotNull private final List<Binding> all = new ArrayList<>();
    /**
     * Same-block redeclarations in source order.
     */
    @NotNull private final List<Shadow> shadows = new ArrayList<>();
    /**
     * Counted hash and stack operations, for the linear-time test.
     */
    private long steps;

    /**
     * Creates an empty scope structure with no open block.
     */
    LocalScopes() {
    }

    /**
     * Opens a block.
     */
    void open() {
        this.undo.push(new ArrayList<>());
    }

    /**
     * Closes the innermost block and hides the bindings it declared.
     *
     * @throws IllegalStateException if no block is open
     */
    void close() {
        if (this.undo.isEmpty()) {
            throw new IllegalStateException("no open block");
        }
        for (final String name : this.undo.pop()) {
            this.steps++;
            final ArrayDeque<Binding> stack = this.byName.get(name);
            stack.pop();
            if (stack.isEmpty()) {
                this.byName.remove(name);
            }
        }
    }

    /**
     * Opens a closure and the block that holds its parameters.
     *
     * @return the locals of the closure, filled while its body is checked
     */
    @NotNull
    Frame openClosure() {
        this.open();
        final Frame frame = new Frame(this.undo.size());
        this.frames.push(frame);
        return frame;
    }

    /**
     * Closes the innermost closure and the block that holds its parameters.
     *
     * @throws IllegalStateException if no closure is open
     */
    void closeClosure() {
        if (this.frames.isEmpty()) {
            throw new IllegalStateException("no open closure");
        }
        this.frames.pop();
        this.close();
    }

    /**
     * Counts a read of a binding and records it as a capture of every closure between the read and the declaration.
     *
     * @param binding the binding that is read
     */
    void read(@NotNull final Binding binding) {
        binding.read();
        for (final Frame frame : this.frames) {
            this.steps++;
            // a closure further out has the capture already when this one has it
            if (binding.block >= frame.block || !frame.captures.add(binding.id)) {
                break;
            }
        }
    }

    /**
     * Reports whether an assignment at this point can change a binding.
     *
     * @param binding the binding
     * @return {@code true} for a mutable binding that no closure captures
     * @since 0.2.0
     */
    boolean isAssignable(@NotNull final Binding binding) {
        return binding.mutable() && !this.isCaptured(binding);
    }

    /**
     * Reports whether a binding is declared outside of the innermost closure.
     *
     * @param binding the binding
     * @return {@code true} when a read at this point captures it
     */
    boolean isCaptured(@NotNull final Binding binding) {
        final Frame frame = this.frames.peek();
        return frame != null && binding.block < frame.block;
    }

    /**
     * Returns the number of open blocks.
     *
     * @return the nesting depth
     */
    int depth() {
        return this.undo.size();
    }

    /**
     * Declares a local in the innermost block.
     *
     * @param name NFC name
     * @param type type of the local
     * @param mutable whether it is declared mutable
     * @param span span of the declared name
     * @param parameter whether it is a parameter of the function or of a closure
     * @return the new binding
     * @throws IllegalStateException if no block is open
     */
    @NotNull
    Binding declare(@NotNull final String name, @NotNull final CheckType type, final boolean mutable,
                    @NotNull final Span span, final boolean parameter) {
        if (this.undo.isEmpty()) {
            throw new IllegalStateException("no open block");
        }
        this.steps++;
        final int block = this.undo.size();
        final Binding binding = new Binding(new LocalId(this.all.size(), name), type, mutable, block, span, parameter);
        final ArrayDeque<Binding> stack = this.byName.computeIfAbsent(name, key -> new ArrayDeque<>());
        final Binding previous = stack.peek();
        if (previous != null && previous.block == block) {
            this.shadows.add(new Shadow(previous, binding));
        }
        stack.push(binding);
        this.undo.peek().add(name);
        this.add(binding);
        return binding;
    }

    /**
     * Declares a local that no name reaches, for the pattern {@code _} and for a value that a pattern takes apart.
     *
     * @param type type of the local
     * @param span span of the pattern
     * @param parameter whether it is a parameter of the function or of a closure
     * @return the new binding
     * @throws IllegalStateException if no block is open
     */
    @NotNull
    Binding declareHidden(@NotNull final CheckType type, @NotNull final Span span, final boolean parameter) {
        if (this.undo.isEmpty()) {
            throw new IllegalStateException("no open block");
        }
        this.steps++;
        final Binding binding = new Binding(new LocalId(this.all.size(), "_"), type, false, this.undo.size(), span,
                parameter);
        this.add(binding);
        return binding;
    }

    /**
     * Records a new binding in the body and in the innermost closure.
     *
     * @param binding the binding
     */
    private void add(@NotNull final Binding binding) {
        this.all.add(binding);
        final Frame frame = this.frames.peek();
        if (frame != null) {
            frame.locals.add(binding.id);
            if (binding.parameter) {
                frame.parameters++;
            }
        }
    }

    /**
     * Finds the innermost visible binding of a name.
     *
     * @param name NFC name
     * @return the binding, or {@code null} when no local of that name is visible
     */
    @Nullable
    Binding find(@NotNull final String name) {
        this.steps++;
        final ArrayDeque<Binding> stack = this.byName.get(name);
        return stack == null ? null : stack.peek();
    }

    /**
     * Finds a binding that the innermost block declares.
     *
     * @param name NFC name
     * @return the binding, or {@code null} when the block does not declare the name
     */
    @Nullable
    Binding findInBlock(@NotNull final String name) {
        final Binding binding = this.find(name);
        return binding != null && binding.block == this.undo.size() ? binding : null;
    }

    /**
     * Lists the locals that a name could mean here, the innermost block first and the latest declaration of a block
     * first.
     *
     * <p>A shadowed local is left out. Only names that the search passes cost anything, never the whole body.
     *
     * @param limit the most declarations to look at
     * @return the visible bindings, each name once
     * @since 0.2.0
     */
    @NotNull
    List<Binding> visible(final int limit) {
        final Map<String, Binding> found = new LinkedHashMap<>();
        int left = limit;
        for (final List<String> names : this.undo) {
            for (int index = names.size() - 1; index >= 0; index--) {
                if (left <= 0) {
                    return List.copyOf(found.values());
                }
                left--;
                this.steps++;
                final String name = names.get(index);
                found.putIfAbsent(name, this.byName.get(name).element());
            }
        }
        return List.copyOf(found.values());
    }

    /**
     * Returns every binding in allocation order, parameters first.
     *
     * @return an unmodifiable copy
     */
    @NotNull
    List<Binding> bindings() {
        return List.copyOf(this.all);
    }

    /**
     * Returns the same-block redeclarations in source order.
     *
     * @return an unmodifiable copy
     */
    @NotNull
    List<Shadow> shadows() {
        return List.copyOf(this.shadows);
    }

    /**
     * Returns the number of counted operations.
     *
     * @return the operation count, which grows linearly with declarations, lookups and block exits
     */
    long steps() {
        return this.steps;
    }
}
