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

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Decides which bodies may write keys and call a {@code mut fn}, and what a constant may do.
 *
 * <p>Only the body of a {@code mut fn} changes keys, and only outside its closures. A closure is refused first,
 * because the remedy for it is another one than for the body around it. A constant reads no key at all, which is
 * reported when its paths are resolved; here it stays silent about them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EffectChecker {

    /**
     * Report sink.
     */
    @NotNull private final CheckReports reports;
    /**
     * Stack of bodies, which tells whether a closure is open.
     */
    @NotNull private final FlowTyping flow;
    /**
     * Places that were refused already.
     */
    @NotNull private final Set<Span> refused = new HashSet<>();
    /**
     * What the outermost body is.
     */
    @NotNull private Place place = Place.FUNCTION;

    /**
     * Stores the collaborators.
     *
     * @param reports report sink
     * @param flow stack of bodies
     * @throws NullPointerException if an argument is {@code null}
     */
    EffectChecker(@NotNull final CheckReports reports, @NotNull final FlowTyping flow) {
        this.reports = Objects.requireNonNull(reports, "reports");
        this.flow = Objects.requireNonNull(flow, "flow");
    }

    /**
     * Starts the outermost body.
     *
     * @param kind what the body is
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    void begin(@NotNull final Place kind) {
        this.place = Objects.requireNonNull(kind, "kind");
    }

    /**
     * Reports whether the code being checked is inside a closure.
     *
     * @return {@code true} inside a closure
     */
    boolean isInClosure() {
        return this.flow.isInClosure();
    }

    /**
     * Reports whether keys may be written here.
     *
     * @return whether an assignment of a key and a call of a {@code mut fn} are allowed
     * @since 0.2.0
     */
    boolean mayWrite() {
        return this.place == Place.MUT_FUNCTION && !this.flow.isInClosure();
    }

    /**
     * Reports whether a key can be assigned here.
     *
     * @param span span of the assigned place
     * @return {@code false} after a report
     */
    boolean write(@NotNull final Span span) {
        if (this.place == Place.CONSTANT) {
            return false;
        }
        if (this.flow.isInClosure()) {
            this.closure(span);
            return false;
        }
        if (this.place != Place.MUT_FUNCTION) {
            if (this.refused.add(span)) {
                this.reports.writeOutsideMutFunction(span);
            }
            return false;
        }
        return true;
    }

    /**
     * Reports whether a {@code mut fn} can be called here.
     *
     * @param span span of the path of the function
     * @param path path of the function
     * @return {@code false} after a report
     */
    boolean call(@NotNull final Span span, @NotNull final XiniPath path) {
        if (this.flow.isInClosure()) {
            this.closure(span);
            return false;
        }
        if (this.place != Place.MUT_FUNCTION) {
            if (this.refused.add(span)) {
                this.reports.mutFunctionCall(span, path, this.place.text);
            }
            return false;
        }
        return true;
    }

    /**
     * Reports an effect in a closure.
     *
     * @param span span of the assigned place or of the called path
     */
    private void closure(@NotNull final Span span) {
        if (this.refused.add(span)) {
            this.reports.effectInClosure(span);
        }
    }

    /**
     * Reports what a constant must not do.
     *
     * <p>The value of a constant has to be known before any script runs. It calls no function and no method of the
     * file, also not in a closure, and it does not name a function to have it called later. Built-in functions are
     * allowed, except {@code debug}, which does nothing but write a message. A host function and a capability are not:
     * their results come from outside the file.
     *
     * @param value the value of the constant
     * @param budget budget stepped for every node
     */
    void constant(@NotNull final Draft value, @NotNull final Budget budget) {
        final ArrayDeque<Draft> open = new ArrayDeque<>();
        open.push(value);
        while (!open.isEmpty()) {
            final Draft node = open.pop();
            budget.step();
            final String action = switch (node.kind) {
                case CALL, FUNCTION -> "call a function";
                case CALL_METHOD -> "call a method";
                case CALL_BUILTIN -> node.builtin != null && "debug".equals(node.builtin.name()) ? "call debug" : null;
                case CALL_HOST -> "call a host function";
                case CALL_CAPABILITY -> node.capability == null ? "use a capability"
                        : "use `" + node.capability.module() + "`";
                default -> null;
            };
            if (action != null && this.refused.add(node.span)) {
                this.reports.notConstant(node.span, action);
            }
            for (int index = node.children.size() - 1; index >= 0; index--) {
                open.push(node.children.get(index));
            }
        }
    }

    /**
     * Names the kinds of outermost bodies.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Place {
        /**
         * The value of a key.
         */
        VALUE("a computed value"),
        /**
         * The condition of a check.
         */
        CHECK("a check"),
        /**
         * The value of a constant.
         */
        CONSTANT("a constant"),
        /**
         * A function without {@code mut}, in a section or in a {@code script} block.
         */
        FUNCTION("a function"),
        /**
         * A method or an associated function.
         */
        METHOD("a method"),
        /**
         * A {@code mut fn} of a section, the only body that may change keys.
         */
        MUT_FUNCTION("a `mut fn`");

        /**
         * Name of the kind in a message.
         */
        @NotNull private final String text;

        /**
         * Stores the name.
         *
         * @param text name of the kind in a message, with its article
         */
        Place(@NotNull final String text) {
            this.text = text;
        }
    }
}
