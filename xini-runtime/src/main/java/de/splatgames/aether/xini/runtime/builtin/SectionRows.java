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


package de.splatgames.aether.xini.runtime.builtin;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.DynamicValues;
import de.splatgames.aether.xini.runtime.value.SectionRef;
import de.splatgames.aether.xini.runtime.value.XiniList;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Implements the methods of a {@code Section} value: {@code keys}, {@code sections}, {@code has} and {@code get}.
 *
 * <p>Each method asks the lookup the value holds, which records the read. {@code has} and {@code get} charge one step
 * plus the UTF-16 length of their path text before they parse it, and resolve it against the section; a malformed
 * path, one that would be longer than a path may be, and the empty path, which names the section itself, name no key,
 * so {@code has} gives {@code false} and {@code get} gives {@code None} without asking for a value and without a trap.
 * {@code get} converts what it reads with {@link DynamicValues}, which charges every part before it builds it. The two
 * listings charge one step plus one per name and the units of their list.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SectionRows {

    /**
     * Cost of a listing of names.
     */
    @NotNull
    private static final BuiltinCost LISTING = new BuiltinCost(
            BuiltinCost.Steps.RESULT_LENGTH, BuiltinCost.Allocation.LIST);

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private SectionRows() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the methods of a section.
     *
     * @return immutable function rows
     */
    @NotNull
    static List<BuiltinFunction> rows() {
        return List.of(
                new BuiltinFunction("Section.keys", LISTING, (call, cost) ->
                        listing(call, (context, section) -> section.lookup().keys(context, section.path()), cost)),
                new BuiltinFunction("Section.sections", LISTING, (call, cost) ->
                        listing(call, (context, section) -> section.lookup().sections(context, section.path()), cost)),
                new BuiltinFunction("Section.has",
                        new BuiltinCost(BuiltinCost.Steps.WALKED, BuiltinCost.Allocation.NONE), (call, cost) ->
                        lookup(call, XiniType.BOOLEAN, cost, (context, maxLength, section, path) -> path != null
                                && section.lookup().has(context, path))),
                new BuiltinFunction("Section.get",
                        new BuiltinCost(BuiltinCost.Steps.WALKED, BuiltinCost.Allocation.VALUE), (call, cost) ->
                        lookup(call, null, cost, SectionRows::get)));
    }

    /**
     * Reads a key and wraps its value.
     *
     * @param context active execution context
     * @param maxLength length limit of strings, lists and maps
     * @param section receiver
     * @param path resolved path, or {@code null} if the text names no key
     * @return {@code Some} of the {@code Value}, or {@code None}
     */
    @NotNull
    private static Object get(@NotNull final ExecutionContext context, final int maxLength,
                              @NotNull final SectionRef section, @Nullable final XiniPath path) {
        if (path == null) {
            return XiniVariant.none();
        }
        final XiniValue value = section.lookup().get(context, path);
        return value == null ? XiniVariant.none() : XiniVariant.some(context, DynamicValues.of(context, maxLength,
                value));
    }

    /**
     * Compiles a listing of the names in the section.
     *
     * @param call call site
     * @param names lookup of the names
     * @param cost cost of the method
     * @return code of the call
     * @throws IllegalArgumentException if the receiver is no section
     */
    @NotNull
    private static BuiltinCode listing(@NotNull final BuiltinCall call, @NotNull final Names names,
                                       @NotNull final BuiltinCost cost) {
        Shapes.requireCount(call, 1);
        requireSection(call);
        final ObjectCode receiver = call.asObject(0);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final SectionRef section = (SectionRef) receiver.execute(frame, context);
            try {
                final List<String> found = names.find(context, section);
                context.step(cost.steps().charge(found.size()));
                return XiniList.of(context, call.maxLength(frame), found);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a method with a relative path.
     *
     * @param call call site
     * @param result scalar type of the result, or {@code null} if the result is another object
     * @param cost cost of the method
     * @param operation work of the method after the path is charged and resolved
     * @return code of the call
     * @throws IllegalArgumentException if the receiver is no section or the argument no string
     */
    @NotNull
    private static BuiltinCode lookup(@NotNull final BuiltinCall call, @Nullable final XiniType result,
                                      @NotNull final BuiltinCost cost, @NotNull final PathOperation operation) {
        Shapes.requireCount(call, 2);
        requireSection(call);
        Shapes.requireAlike(CheckType.STRING, call.type(1));
        final ObjectCode receiver = call.asObject(0);
        final ObjectCode argument = call.asObject(1);
        final Span span = call.span();
        return Shapes.unboxed(result, (frame, context) -> {
            final SectionRef section = (SectionRef) receiver.execute(frame, context);
            final String text = (String) argument.execute(frame, context);
            try {
                context.step(cost.steps().charge(text.length()));
                return operation.apply(context, call.maxLength(frame), section, resolve(section.path(), text));
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Resolves the relative path text of a script against a section.
     *
     * @param section absolute path of the section
     * @param text relative dotted path
     * @return the absolute path, or {@code null} if the text is malformed, empty or makes a path that is too long
     */
    @Nullable
    static XiniPath resolve(@NotNull final XiniPath section, @NotNull final String text) {
        final XiniPath relative = XiniPath.tryParse(text);
        if (relative == null || relative.isRoot()
                || (long) section.length() + relative.length() > XiniPath.MAX_LENGTH) {
            return null;
        }
        return section.resolve(relative);
    }

    /**
     * Checks that the receiver is a section.
     *
     * @param call call site
     * @throws IllegalArgumentException if the receiver is no section
     */
    private static void requireSection(@NotNull final BuiltinCall call) {
        if (call.type(0).form() != CheckType.Form.SECTION) {
            throw new IllegalArgumentException("the function takes a section, not " + call.type(0).name());
        }
    }

    /**
     * Lookup of the names of a listing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Names {

        /**
         * Lists the names, which records the section.
         *
         * @param context active execution context
         * @param section receiver
         * @return the names
         */
        @NotNull
        List<String> find(@NotNull final ExecutionContext context, @NotNull final SectionRef section);
    }

    /**
     * Work of a method with a resolved path.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface PathOperation {

        /**
         * Computes the result.
         *
         * @param context active execution context
         * @param maxLength length limit of strings, lists and maps
         * @param section receiver
         * @param path resolved path, or {@code null} if the text names no key
         * @return the result as a list holds it
         */
        @NotNull
        Object apply(@NotNull final ExecutionContext context, final int maxLength, @NotNull final SectionRef section,
                     @Nullable final XiniPath path);
    }
}
