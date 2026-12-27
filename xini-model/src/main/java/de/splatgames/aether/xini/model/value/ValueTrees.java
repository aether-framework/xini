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

package de.splatgames.aether.xini.model.value;

import de.splatgames.aether.xini.model.path.PathSegment;
import de.splatgames.aether.xini.model.path.internal.QuotedText;
import org.jetbrains.annotations.NotNull;

import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Implements the bounded iterative walks shared by tree-shaped values.
 *
 * <p>Composite constructors cache depth and hash. The remaining whole-tree operations use explicit stacks so the
 * public nesting ceiling is independent of the Java call stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ValueTrees {

    /**
     * Holds one pending equality comparison.
     *
     * @param left value from the left tree
     * @param right value from the right tree
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Pair(@NotNull XiniValue left, @NotNull XiniValue right) {
    }

    /**
     * Marks a composite whose converted children are ready to assemble.
     *
     * @param value list or map value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ConversionFrame(@NotNull XiniValue value) {
    }

    /**
     * Prevents construction of the stateless tree operations holder.
     */
    private ValueTrees() {
    }

    /**
     * Number of UTF-16 units after which {@link #display} cuts a literal.
     */
    static final int DISPLAY_LIMIT = 256;

    /**
     * Returns cached depth for a composite or zero for a scalar.
     *
     * @param value the value to inspect
     * @return cached nesting depth
     * @throws NullPointerException if {@code value} is {@code null}
     */
    static int depthOf(@NotNull final XiniValue value) {
        Objects.requireNonNull(value, "value");
        return switch (value) {
            case XiniValue.ListValue list -> list.depth();
            case XiniValue.MapValue map -> map.depth();
            case XiniValue.Struct struct -> struct.depth();
            case XiniValue.Secret secret -> secret.depth();
            default -> 0;
        };
    }


    /**
     * Compares value trees structurally without recursive calls.
     *
     * @param left the first value
     * @param right the second value
     * @return {@code true} when all structure and scalar components are equal
     * @throws NullPointerException if an argument is {@code null}
     */
    @SuppressWarnings("ReferenceEquality")
    static boolean equal(@NotNull final XiniValue left, @NotNull final XiniValue right) {
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        final ArrayDeque<Pair> pending = new ArrayDeque<>();
        pending.push(new Pair(left, right));
        while (!pending.isEmpty()) {
            final Pair pair = pending.pop();
            if (pair.left == pair.right) {
                continue;
            }
            if (pair.left.getClass() != pair.right.getClass()) {
                return false;
            }
            if (pair.left instanceof XiniValue.ListValue first) {
                final XiniValue.ListValue second = (XiniValue.ListValue) pair.right;
                if (first.hashCode() != second.hashCode() || !first.type().equals(second.type())
                        || !Objects.equals(first.sourceText(), second.sourceText())
                        || first.elements().size() != second.elements().size()) {
                    return false;
                }
                for (int index = first.elements().size() - 1; index >= 0; index--) {
                    pending.push(new Pair(first.elements().get(index), second.elements().get(index)));
                }
            } else if (pair.left instanceof XiniValue.MapValue first) {
                final XiniValue.MapValue second = (XiniValue.MapValue) pair.right;
                if (first.hashCode() != second.hashCode() || !first.type().equals(second.type())
                        || !Objects.equals(first.sourceText(), second.sourceText())
                        || first.entries().size() != second.entries().size()) {
                    return false;
                }
                final List<Map.Entry<String, XiniValue>> firstEntries = List.copyOf(first.entries().entrySet());
                final List<Map.Entry<String, XiniValue>> secondEntries = List.copyOf(second.entries().entrySet());
                for (int index = firstEntries.size() - 1; index >= 0; index--) {
                    if (!firstEntries.get(index).getKey().equals(secondEntries.get(index).getKey())) {
                        return false;
                    }
                    pending.push(new Pair(firstEntries.get(index).getValue(), secondEntries.get(index).getValue()));
                }
            } else if (pair.left instanceof XiniValue.Struct first) {
                final XiniValue.Struct second = (XiniValue.Struct) pair.right;
                if (first.hashCode() != second.hashCode() || !first.type().equals(second.type())
                        || !first.variant().equals(second.variant())
                        || first.fields().size() != second.fields().size()) {
                    return false;
                }
                for (int index = first.fields().size() - 1; index >= 0; index--) {
                    pending.push(new Pair(first.fields().get(index), second.fields().get(index)));
                }
            } else if (pair.left instanceof XiniValue.Secret first) {
                final XiniValue.Secret second = (XiniValue.Secret) pair.right;
                pending.push(new Pair(first.reveal(), second.reveal()));
            } else if (!pair.left.equals(pair.right)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Appends a canonical element literal without recursively traversing composites.
     *
     * @param out destination builder
     * @param value root value
     * @throws NullPointerException if an argument is {@code null}
     */
    static void appendLiteral(@NotNull final StringBuilder out, @NotNull final XiniValue value) {
        appendLiteral(out, value, false, Integer.MAX_VALUE);
    }

    /**
     * Returns the bounded XINI literal that {@link XiniValue#toString()} shows.
     *
     * <p>The literal is the text the value would have in a file: source spelling where the value has one, quoted text,
     * bracketed lists, braced maps. A masked value is {@link XiniValue#MASK}. A script never
     * shows its source, which may hold a secret literal: it is {@code ${ <n characters at file:line:column> }}. The
     * walk stops once the text passes {@value #DISPLAY_LIMIT} UTF-16 units, so a large value costs no more than its
     * first units; a longer literal is cut there, without splitting a surrogate pair, and ends with {@code ...}.
     *
     * @param value the value to show
     * @return the literal, at most {@value #DISPLAY_LIMIT} UTF-16 units followed by {@code ...} when cut
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    static String display(@NotNull final XiniValue value) {
        final StringBuilder out = new StringBuilder();
        appendLiteral(out, value, true, DISPLAY_LIMIT);
        if (out.length() <= DISPLAY_LIMIT) {
            return out.toString();
        }
        int end = DISPLAY_LIMIT;
        if (Character.isHighSurrogate(out.charAt(end - 1))) {
            end--;
        }
        return out.substring(0, end) + "...";
    }

    /**
     * Appends a literal iteratively, either exactly or in the masked and bounded form of {@link #display}.
     *
     * @param out destination builder
     * @param value root value
     * @param display whether scripts show only their length and location
     * @param limit length after which the walk stops; the builder may hold one item more than it
     * @throws NullPointerException if an argument is {@code null}
     */
    private static void appendLiteral(@NotNull final StringBuilder out, @NotNull final XiniValue value,
                                      final boolean display, final int limit) {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(value, "value");
        final ArrayDeque<Object> pending = new ArrayDeque<>();
        pending.push(value);
        while (!pending.isEmpty() && out.length() <= limit) {
            final Object item = pending.pop();
            if (item instanceof String text) {
                out.append(text);
                continue;
            }
            final XiniValue current = (XiniValue) item;
            if (display && current instanceof XiniValue.Secret) {
                out.append(XiniValue.MASK);
            } else if (display && current instanceof XiniValue.Script script) {
                out.append("${ <").append(script.script().source().length()).append(" characters at ")
                        .append(preview(script.script().file())).append(':').append(script.script().line())
                        .append(':').append(script.script().column()).append("> }");
            } else if (current instanceof XiniValue.Text text) {
                QuotedText.appendQuoted(out, text.value());
            } else if (current instanceof XiniValue.Typed typed) {
                QuotedText.appendQuoted(out, typed.value());
            } else if (current.sourceText() != null) {
                out.append(current.sourceText());
            } else if (current instanceof XiniValue.ListValue list) {
                pending.push("]");
                for (int index = list.elements().size() - 1; index >= 0; index--) {
                    pending.push(list.elements().get(index));
                    if (index > 0) {
                        pending.push(", ");
                    }
                }
                pending.push("[");
            } else if (current instanceof XiniValue.MapValue map) {
                pending.push("}");
                final List<Map.Entry<String, XiniValue>> entries = List.copyOf(map.entries().entrySet());
                for (int index = entries.size() - 1; index >= 0; index--) {
                    pending.push(entries.get(index).getValue());
                    pending.push(" = ");
                    pending.push(mapKey(entries.get(index).getKey()));
                    if (index > 0) {
                        pending.push(", ");
                    }
                }
                pending.push("{");
            } else if (current instanceof XiniValue.Struct struct) {
                if (!struct.fields().isEmpty()) {
                    pending.push(")");
                    for (int index = struct.fields().size() - 1; index >= 0; index--) {
                        pending.push(struct.fields().get(index));
                        if (index > 0) {
                            pending.push(", ");
                        }
                    }
                    pending.push("(");
                }
                pending.push(struct.variant());
            } else {
                out.append(current.text());
            }
        }
    }

    /**
     * Converts list and map trees bottom-up into immutable Java collections.
     *
     * @param value root value
     * @return the closest Java carrier
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    static Object toJava(@NotNull final XiniValue value) {
        Objects.requireNonNull(value, "value");
        final ArrayDeque<Object> pending = new ArrayDeque<>();
        final ArrayDeque<Object> results = new ArrayDeque<>();
        pending.push(value);
        while (!pending.isEmpty()) {
            final Object item = pending.pop();
            if (item instanceof ConversionFrame frame) {
                if (frame.value instanceof XiniValue.ListValue list) {
                    final Object[] converted = new Object[list.elements().size()];
                    for (int index = converted.length - 1; index >= 0; index--) {
                        converted[index] = results.pop();
                    }
                    results.push(List.of(converted));
                } else {
                    final XiniValue.MapValue map = (XiniValue.MapValue) frame.value;
                    final List<String> keys = List.copyOf(map.entries().keySet());
                    final Object[] converted = new Object[keys.size()];
                    for (int index = converted.length - 1; index >= 0; index--) {
                        converted[index] = results.pop();
                    }
                    final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
                    for (int index = 0; index < keys.size(); index++) {
                        result.put(keys.get(index), converted[index]);
                    }
                    results.push(Collections.unmodifiableMap(result));
                }
            } else {
                final XiniValue current = (XiniValue) item;
                if (current instanceof XiniValue.ListValue list) {
                    pending.push(new ConversionFrame(list));
                    for (int index = list.elements().size() - 1; index >= 0; index--) {
                        pending.push(list.elements().get(index));
                    }
                } else if (current instanceof XiniValue.MapValue map) {
                    pending.push(new ConversionFrame(map));
                    final List<XiniValue> values = List.copyOf(map.entries().values());
                    for (int index = values.size() - 1; index >= 0; index--) {
                        pending.push(values.get(index));
                    }
                } else {
                    results.push(current.toJava());
                }
            }
        }
        return results.pop();
    }

    /**
     * Produces a bounded rendering without splitting a surrogate pair.
     *
     * @param text the text to abbreviate
     * @return at most 64 UTF-16 units, followed by an ellipsis when abbreviated
     */
    @NotNull
    private static String preview(@NotNull final String text) {
        if (text.length() <= 64) {
            return text;
        }
        int end = 64;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "...";
    }

    /**
     * Returns a canonical map-key spelling without changing key identity.
     *
     * @param key well-formed map key, which may be empty
     * @return bare identifier text or a double-quoted key
     */
    @NotNull
    private static String mapKey(@NotNull final String key) {
        if (PathSegment.isIdentifier(key) && Normalizer.isNormalized(key, Normalizer.Form.NFC)) {
            return key;
        }
        final StringBuilder result = new StringBuilder();
        QuotedText.appendQuoted(result, key);
        return result.toString();
    }
}
