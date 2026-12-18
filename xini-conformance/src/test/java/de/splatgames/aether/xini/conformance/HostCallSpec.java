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
package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * Describes one function call that a case host makes after the keys of a {@code results} snapshot.
 *
 * <p>A call names the function by its path and carries the arguments that the manifest member {@code calls} gives:
 * integers as {@code long}, strings, booleans and lists of them. The runtime adapts each argument to its parameter.
 *
 * @param function path of the called function
 * @param arguments arguments in parameter order
 * @author Erik Pförtner
 * @since 0.1.0
 */
record HostCallSpec(@NotNull XiniPath function, @NotNull @Unmodifiable List<XiniValue> arguments) {

    /**
     * Rejects missing components and freezes the arguments.
     *
     * @throws NullPointerException if a component or an argument is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    HostCallSpec {
        Objects.requireNonNull(function, "function");
        arguments = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
    }

    /**
     * Returns the call as it is written in a snapshot: {@code a.f(3, "x", true, [1, 2])}.
     *
     * <p>A string is quoted and escaped like a snapshot value; a list is written in brackets. Nested lists are written
     * with an explicit stack, so the depth of a list never reaches the Java stack.
     *
     * @return one-line call text
     */
    @NotNull
    String text() {
        final StringBuilder text = new StringBuilder(this.function.toString()).append('(');
        final Deque<Object> pending = new ArrayDeque<>();
        pushAll(pending, this.arguments);
        while (!pending.isEmpty()) {
            final Object next = pending.pop();
            if (next instanceof final String literal) {
                text.append(literal);
            } else if (next instanceof final XiniValue.ListValue list) {
                pending.push("]");
                pushAll(pending, list.elements());
                pending.push("[");
            } else if (next instanceof final XiniValue.Text string) {
                text.append('"').append(ExecutionSnapshots.escape(string.text())).append('"');
            } else {
                text.append(((XiniValue) next).text());
            }
        }
        return text.append(')').toString();
    }

    /**
     * Pushes values so that they are popped in order, separated by commas.
     *
     * @param pending stack of values and literal text
     * @param values values to write in order
     */
    private static void pushAll(@NotNull final Deque<Object> pending, @NotNull final List<? extends XiniValue> values) {
        for (int index = values.size() - 1; index >= 0; index--) {
            pending.push(values.get(index));
            if (index > 0) {
                pending.push(", ");
            }
        }
    }
}
