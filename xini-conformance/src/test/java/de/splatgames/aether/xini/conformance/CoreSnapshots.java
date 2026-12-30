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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.OpenTarget;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniConversion;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Produces the stable entry, value, conversion and diagnostic listings of the core corpus.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CoreSnapshots {

    /**
     * Snapshot kind for resolved entries and section declarations.
     */
    static final String ENTRIES = "entries";

    /**
     * Snapshot kind for inferred typed values.
     */
    static final String VALUES = "values";

    /**
     * Snapshot kind for the strict and lenient conversion relation.
     */
    static final String ACCESS = "access";

    /**
     * Snapshot kind for sorted diagnostic coordinates.
     */
    static final String DIAGNOSTICS = "diagnostics";

    /**
     * Snapshot kind for the INI-level reading of reserved syntax.
     */
    static final String INI = "ini";

    /**
     * Access types requested from every file in stable presentation order.
     */
    @NotNull
    private static final List<XiniType> ACCESS_TYPES = List.of(
            requiredBuiltIn("boolean"), requiredBuiltIn("i8"), requiredBuiltIn("i16"), requiredBuiltIn("int"),
            requiredBuiltIn("long"), requiredBuiltIn("u8"), requiredBuiltIn("u16"), requiredBuiltIn("u32"),
            requiredBuiltIn("u64"), requiredBuiltIn("bigint"), requiredBuiltIn("float"), requiredBuiltIn("double"),
            requiredBuiltIn("decimal"), requiredBuiltIn("char"), requiredBuiltIn("string"),
            requiredBuiltIn("duration"), requiredBuiltIn("period"), requiredBuiltIn("size"),
            requiredBuiltIn("date"), requiredBuiltIn("time"), requiredBuiltIn("datetime"),
            requiredBuiltIn("offsetdatetime"), XiniType.listOf(XiniType.INT), XiniType.listOf(XiniType.STRING),
            XiniType.mapOf(XiniType.INT));

    /**
     * Modifier order used by the language formatter.
     */
    @NotNull
    private static final List<XiniModifier> MODIFIER_ORDER = List.of(
            XiniModifier.DEPRECATED, XiniModifier.REQUIRED, XiniModifier.LOCAL, XiniModifier.OVERRIDE,
            XiniModifier.OPEN, XiniModifier.FINAL, XiniModifier.SECRET, XiniModifier.READ_ONLY,
            XiniModifier.VOLATILE);

    /**
     * Prevents instantiation of the core snapshot utility.
     */
    private CoreSnapshots() {
    }

    /**
     * Lists resolved entries, written sections and sorted diagnostics of one XINI input.
     *
     * @param input complete XINI source beginning with the version marker
     * @return deterministic newline-terminated listing, or empty text
     * @throws NullPointerException if {@code input} is {@code null}
     * @throws AssertionError if the marker, language level or diagnostic ownership is invalid
     */
    @NotNull
    static String entries(@NotNull final String input) {
        return xiniSnapshot(input, CoreSnapshots::entriesOf);
    }

    /**
     * Lists value categories, adaptability, types, carriers and retained string views of one XINI input.
     *
     * @param input complete XINI source beginning with the version marker
     * @return deterministic newline-terminated listing, or empty text
     * @throws NullPointerException if {@code input} is {@code null}
     * @throws AssertionError if the input has an unsupported model value
     */
    @NotNull
    static String values(@NotNull final String input) {
        return xiniSnapshot(input, CoreSnapshots::valuesOf);
    }

    /**
     * Lists strict and lenient conversion outcomes for every data entry and requested type.
     *
     * @param input complete XINI source beginning with the version marker
     * @return deterministic newline-terminated listing, or empty text
     * @throws NullPointerException if {@code input} is {@code null}
     * @throws AssertionError if the marker, language level or diagnostic ownership is invalid
     */
    @NotNull
    static String access(@NotNull final String input) {
        return xiniSnapshot(input, CoreSnapshots::accessOf);
    }

    /**
     * Lists warning and error identities with one-based root coordinates.
     *
     * @param input complete XINI source beginning with the version marker
     * @return sorted deterministic diagnostic listing, or empty text
     * @throws NullPointerException if {@code input} is {@code null}
     * @throws AssertionError if a retained diagnostic lacks a XINI code or points outside the root
     */
    @NotNull
    static String diagnostics(@NotNull final String input) {
        return xiniSnapshot(input, CoreSnapshots::diagnosticsOf);
    }

    /**
     * Lists the INI-level mapping and diagnostics of text that contains no XINI marker.
     *
     * @param input complete INI source without a first-line XINI marker
     * @return deterministic mapping followed by sorted diagnostic coordinates
     * @throws NullPointerException if {@code input} is {@code null}
     * @throws AssertionError if the first line is a XINI marker or the two loads differ
     */
    @NotNull
    static String ini(@NotNull final String input) {
        Objects.requireNonNull(input, "input");
        final int end = firstLineEnd(input);
        if (input.substring(0, end).startsWith("#xini")) {
            throw new AssertionError("a core INI input has no XINI marker on line 1");
        }
        final byte[] bytes = input.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        final String first = iniOf(IniModel.load(bytes));
        final String second = iniOf(IniModel.load(bytes));
        if (!first.equals(second)) {
            throw new AssertionError("two snapshots of one core INI input differ");
        }
        return first;
    }

    /**
     * Renders resolved entries from an exact-byte case load.
     *
     * @param load completed XINI load
     * @return entry listing
     * @throws NullPointerException if {@code load} is {@code null}
     * @throws AssertionError if a retained diagnostic lacks a XINI code or points outside the root
     */
    @NotNull
    static String entriesOf(@NotNull final XiniLoad load) {
        Objects.requireNonNull(load, "load");
        final StringBuilder result = new StringBuilder();
        for (final ResolvedEntry entry : load.snapshot().entries()) {
            result.append(escape(entry.path().toString()));
            if (entry.declaredType() != null) {
                result.append(" : ").append(entry.declaredType().name());
            }
            appendModifiers(result, entry.modifiers());
            final XiniValue value = entry.value();
            if (value == null) {
                result.append(" -\n");
            } else if (entry.isSecret() || value instanceof XiniValue.Secret) {
                result.append(" = ").append(XiniValue.MASK).append('\n');
            } else if (value instanceof XiniValue.Script) {
                result.append(" = script\n");
            } else {
                result.append(" = ").append(value.type().name());
                final String view = escape(value.text());
                if (!view.isEmpty()) {
                    result.append(' ').append(view);
                }
                result.append('\n');
            }
        }
        for (final SectionDeclaration section : load.snapshot().sectionDeclarations()) {
            result.append("section ").append(escape(section.path().toString()));
            appendModifiers(result, section.modifiers());
            result.append('\n');
        }
        result.append(diagnosticsOf(load));
        return result.toString();
    }

    /**
     * Renders inferred values from an exact-byte case load.
     *
     * @param load completed XINI load
     * @return value listing
     * @throws NullPointerException if {@code load} is {@code null}
     * @throws AssertionError if a value is unsupported or a retained diagnostic is invalid
     */
    @NotNull
    static String valuesOf(@NotNull final XiniLoad load) {
        Objects.requireNonNull(load, "load");
        return valueLines(load.snapshot()) + diagnosticsOf(load);
    }

    /**
     * Renders inferred values without appending load diagnostics.
     *
     * @param snapshot resolved model snapshot
     * @return value lines ending in a line feed when non-empty
     * @throws NullPointerException if {@code snapshot} is {@code null}
     * @throws AssertionError if a value is unsupported
     */
    @NotNull
    static String valueLines(@NotNull final XiniResolvedSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        final StringBuilder result = new StringBuilder();
        for (final ResolvedEntry entry : snapshot.entries()) {
            result.append(escape(entry.path().toString()));
            final XiniValue value = entry.value();
            if (value == null) {
                result.append(" -\n");
            } else if (entry.isSecret() || value instanceof XiniValue.Secret) {
                result.append(" = ").append(XiniValue.MASK).append('\n');
            } else if (value instanceof XiniValue.Script) {
                result.append(" = script\n");
            } else {
                result.append(" = ").append(snapshotKind(value)).append(' ')
                        .append(value.isAdaptable() ? "adaptable" : "fixed").append(' ')
                        .append(value.type().name()).append(' ').append(typed(value)).append(" |");
                final String view = escape(value.text());
                if (!view.isEmpty()) {
                    result.append(' ').append(view);
                }
                result.append('\n');
            }
        }
        return result.toString();
    }

    /**
     * Renders conversion outcomes from an exact-byte case load.
     *
     * <p>Every quantity type the file declares adds itself, its list and its string-keyed map behind the fixed types,
     * so the listing of a file without a declaration holds the fixed types only.
     *
     * @param load completed XINI load
     * @return access listing
     * @throws NullPointerException if {@code load} is {@code null}
     * @throws AssertionError if a conversion outcome or retained diagnostic is invalid
     */
    @NotNull
    static String accessOf(@NotNull final XiniLoad load) {
        Objects.requireNonNull(load, "load");
        final List<XiniType> requestedTypes = new ArrayList<>(ACCESS_TYPES);
        for (final XiniType quantity : load.quantityTypes()) {
            requestedTypes.add(quantity);
            requestedTypes.add(XiniType.listOf(quantity));
            requestedTypes.add(XiniType.mapOf(quantity));
        }
        final StringBuilder result = new StringBuilder();
        for (final ResolvedEntry entry : load.snapshot().entries()) {
            final XiniValue value = entry.value();
            if (value == null || entry.isSecret() || value instanceof XiniValue.Secret
                    || value instanceof XiniValue.Script) {
                continue;
            }
            for (final XiniType requested : requestedTypes) {
                result.append(escape(entry.path().toString())).append(' ').append(requested.name()).append(' ')
                        .append(outcome(XiniConversion.convert(value, requested))).append(" | ")
                        .append(outcome(XiniConversion.convertLenient(value, requested))).append('\n');
            }
        }
        result.append(diagnosticsOf(load));
        return result.toString();
    }

    /**
     * Renders sorted diagnostic coordinates from an exact-byte case load.
     *
     * @param load completed XINI load
     * @return diagnostic listing
     * @throws NullPointerException if {@code load} is {@code null}
     * @throws AssertionError if a retained diagnostic lacks a XINI code or points outside the root
     */
    @NotNull
    static String diagnosticsOf(@NotNull final XiniLoad load) {
        Objects.requireNonNull(load, "load");
        final List<DiagnosticRow> rows = new ArrayList<>();
        int index = 0;
        for (final Diagnostic diagnostic : load.diagnostics()) {
            if (!diagnostic.severity().isAtLeast(Severity.WARNING)) {
                index++;
                continue;
            }
            if (diagnostic.code() == null || !SyntaxChecks.XINI_CODE.matcher(diagnostic.code().id()).matches()) {
                throw new AssertionError(index + ": a diagnostic of the core corpus carries a XINI code");
            }
            final Span span = diagnostic.anchorSpan();
            if (span == null) {
                rows.add(new DiagnosticRow(-1, -1, diagnostic.code().id(), diagnostic.severity()));
            } else {
                if (load.graph().root() == null || !span.unit().equals(load.graph().root().unit().id())) {
                    throw new AssertionError("a diagnostic of a core load points outside the root unit");
                }
                final SourceUnit unit = load.graph().sources().unit(span.unit());
                rows.add(new DiagnosticRow(unit.text().lines().lineOf(span.start()) + 1,
                        unit.text().lines().column(span.start(), ColumnUnit.CODE_POINT) + 1,
                        diagnostic.code().id(), diagnostic.severity()));
            }
            index++;
        }
        rows.sort(Comparator.comparingInt(DiagnosticRow::line)
                .thenComparingInt(DiagnosticRow::column)
                .thenComparing(DiagnosticRow::code)
                .thenComparing(row -> row.severity().name()));
        final StringBuilder result = new StringBuilder();
        for (final DiagnosticRow row : rows) {
            result.append(row.severity().name().toLowerCase(Locale.ROOT)).append(' ').append(row.code()).append(' ');
            if (row.line() < 0) {
                result.append('-');
            } else {
                result.append(row.line()).append(':').append(row.column());
            }
            result.append('\n');
        }
        return result.toString();
    }

    /**
     * Reuses the reference-profile printable escape without duplicating its edge rules.
     *
     * @param text text to escape
     * @return printable deterministic text
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    static String escape(@NotNull final String text) {
        return ModelSnapshots.escape(text);
    }

    /**
     * Loads and snapshots one marked XINI input twice to prove determinism.
     *
     * @param input complete source text
     * @param renderer load renderer
     * @return first snapshot after equality with the second
     * @throws AssertionError if the marker is absent or snapshots differ
     */
    @NotNull
    private static String xiniSnapshot(@NotNull final String input, @NotNull final LoadRenderer renderer) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(renderer, "renderer");
        if (!input.startsWith("#xini 1\n") && !input.startsWith("#xini 1.")) {
            throw new AssertionError("a core input starts with the marker");
        }
        final String first = renderer.render(XiniModel.load(input));
        final String second = renderer.render(XiniModel.load(input));
        if (!first.equals(second)) {
            throw new AssertionError("two snapshots of one core input differ");
        }
        return first;
    }

    /**
     * Produces the combined INI mapping and diagnostic listing.
     *
     * @param load completed INI load
     * @return mapping followed by diagnostics
     */
    @NotNull
    private static String iniOf(@NotNull final IniLoad load) {
        return ModelSnapshots.mapping(load) + ModelSnapshots.diagnostics(load);
    }

    /**
     * Appends one modifier set in canonical formatter order.
     *
     * @param result destination
     * @param modifiers modifier facts
     */
    private static void appendModifiers(@NotNull final StringBuilder result,
                                        @NotNull final ModifierSet modifiers) {
        if (modifiers.isEmpty()) {
            return;
        }
        final List<String> parts = new ArrayList<>();
        for (final XiniModifier modifier : MODIFIER_ORDER) {
            if (!modifiers.contains(modifier)) {
                continue;
            }
            if (modifier == XiniModifier.DEPRECATED && modifiers.deprecation() != null) {
                parts.add("deprecated(\"" + escape(modifiers.deprecation()) + "\")");
            } else if (modifier == XiniModifier.OPEN && !modifiers.openTargets().isEmpty()) {
                final List<String> targets = new ArrayList<>();
                for (final OpenTarget target : modifiers.openTargets()) {
                    targets.add(target.isModule() ? escape(target.text()) : "'" + escape(target.text()) + "'");
                }
                parts.add("open(" + String.join(", ", targets) + ")");
            } else {
                parts.add(modifier.keyword());
            }
        }
        result.append(" {").append(String.join(" ", parts)).append('}');
    }

    /**
     * Returns the language kind of a value as it was written in the source.
     *
     * <p>The model uses one {@link de.splatgames.aether.xini.model.type.XiniValueKind#TEXT} carrier for both forms,
     * while the language distinguishes a bare {@code text} value from a quoted {@code string} value.
     *
     * @param value resolved value to classify
     * @return lower-case language kind used by the values snapshot
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    static String snapshotKind(@NotNull final XiniValue value) {
        Objects.requireNonNull(value, "value");
        if (value instanceof final XiniValue.Text text) {
            final String source = text.sourceText();
            if (source != null && (source.startsWith("\"") || source.startsWith("'"))) {
                return "string";
            }
            return "text";
        }
        return value.kind().name().toLowerCase(Locale.ROOT);
    }

    /**
     * Renders the typed carrier of one non-special value without traversing recursively.
     *
     * @param value value to render
     * @return deterministic carrier spelling
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws AssertionError if the value kind is not part of the core snapshot format
     */
    @NotNull
    static String typed(@NotNull final XiniValue value) {
        Objects.requireNonNull(value, "value");
        if (value instanceof final XiniValue.Bool bool) {
            return Boolean.toString(bool.value());
        }
        if (value instanceof final XiniValue.Int integer) {
            return integer.value().toString();
        }
        if (value instanceof final XiniValue.Real real) {
            return real.type().equals(XiniType.FLOAT)
                    ? Float.toString((float) real.value()) : Double.toString(real.value());
        }
        if (value instanceof final XiniValue.Decimal decimal) {
            return decimal.value().toPlainString();
        }
        if (value instanceof XiniValue.Text) {
            return "-";
        }
        if (value instanceof final XiniValue.Typed typed) {
            return typed.value();
        }
        if (value instanceof final XiniValue.DurationValue duration) {
            return duration.value().toString();
        }
        if (value instanceof final XiniValue.PeriodValue period) {
            return period.value().toString();
        }
        if (value instanceof final XiniValue.Size size) {
            return size.bytes().toString();
        }
        if (value instanceof final XiniValue.Temporal temporal) {
            return temporal.value().toString();
        }
        if (value instanceof final XiniValue.Quantity quantity) {
            return quantity.value().toBigInteger().toString();
        }
        if (value instanceof XiniValue.ListValue || value instanceof XiniValue.MapValue) {
            return dataValue(value);
        }
        if (value instanceof final XiniValue.Struct struct && struct.fields().isEmpty()) {
            return struct.variant();
        }
        throw new AssertionError("unsupported core value kind " + value.kind());
    }

    /**
     * Renders a nested list or map through an explicit work stack.
     *
     * @param root composite value
     * @return deterministic nested carrier spelling
     * @throws NullPointerException if {@code root}, a composite element or map value is {@code null}
     * @throws AssertionError if a nested value is outside the core snapshot format
     */
    @NotNull
    private static String dataValue(@NotNull final XiniValue root) {
        Objects.requireNonNull(root, "root");
        final StringBuilder result = new StringBuilder();
        final ArrayDeque<Object> pending = new ArrayDeque<>();
        pending.push(root);
        while (!pending.isEmpty()) {
            final Object item = pending.pop();
            if (item instanceof final String text) {
                result.append(text);
            } else if (item instanceof final XiniValue.ListValue list) {
                pending.push("]");
                for (int index = list.elements().size() - 1; index >= 0; index--) {
                    pending.push(list.elements().get(index));
                    if (index > 0) {
                        pending.push(", ");
                    }
                }
                pending.push("[");
            } else if (item instanceof final XiniValue.MapValue map) {
                final List<Map.Entry<String, XiniValue>> entries = new ArrayList<>(map.entries().entrySet());
                pending.push("}");
                for (int index = entries.size() - 1; index >= 0; index--) {
                    final Map.Entry<String, XiniValue> entry = entries.get(index);
                    pending.push(entry.getValue());
                    pending.push("\"" + escape(entry.getKey()) + "\" = ");
                    if (index > 0) {
                        pending.push(", ");
                    }
                }
                pending.push("{");
            } else if (item instanceof final XiniValue.Text text) {
                result.append('"').append(escape(text.value())).append('"');
            } else if (item instanceof final XiniValue.Bool bool) {
                result.append(bool.value());
            } else if (item instanceof final XiniValue.Int integer) {
                result.append(integer.value());
            } else if (item instanceof final XiniValue.Real real) {
                result.append(real.type().equals(XiniType.FLOAT)
                        ? Float.toString((float) real.value()) : Double.toString(real.value()));
            } else if (item instanceof final XiniValue.Decimal decimal) {
                result.append(decimal.value().toPlainString());
            } else if (item instanceof final XiniValue.DurationValue duration) {
                result.append(duration.value());
            } else if (item instanceof final XiniValue.PeriodValue period) {
                result.append(period.value());
            } else if (item instanceof final XiniValue.Size size) {
                result.append(size.bytes());
            } else if (item instanceof final XiniValue.Temporal temporal) {
                result.append(temporal.value());
            } else if (item instanceof final XiniValue.Quantity quantity) {
                result.append(quantity.value().toBigInteger());
            } else if (item instanceof final XiniValue.Typed typed) {
                result.append('"').append(escape(typed.value())).append('"');
            } else {
                throw new AssertionError("unsupported nested core value " + item.getClass().getSimpleName());
            }
        }
        return result.toString();
    }

    /**
     * Renders one conversion outcome without exposing a secret value.
     *
     * @param outcome conversion result
     * @return stable outcome spelling
     */
    @NotNull
    private static String outcome(@NotNull final XiniConversion.Outcome outcome) {
        if (outcome instanceof final XiniConversion.Converted converted) {
            return carrier(converted.value());
        }
        if (outcome instanceof final XiniConversion.Mismatch mismatch) {
            return failure("mismatch", mismatch.at());
        }
        if (outcome instanceof final XiniConversion.OutOfRange range) {
            return failure("unrepresentable", range.at());
        }
        if (outcome instanceof final XiniConversion.Unparsable unparsable) {
            return failure("unparsable", unparsable.at());
        }
        throw new AssertionError("unknown conversion outcome " + outcome.getClass().getName());
    }

    /**
     * Appends a nested converted carrier through an explicit work stack.
     *
     * @param value converted carrier
     * @return carrier class and deterministic value spelling
     * @throws NullPointerException if {@code value}, a list element or a map value is {@code null}
     */
    @NotNull
    private static String carrier(@NotNull final Object value) {
        Objects.requireNonNull(value, "value");
        final StringBuilder result = new StringBuilder();
        if (value instanceof List<?>) {
            result.append("List ");
        } else if (value instanceof Map<?, ?>) {
            result.append("Map ");
        } else {
            result.append(value.getClass().getSimpleName()).append(' ');
        }
        final ArrayDeque<Object> pending = new ArrayDeque<>();
        pending.push(value);
        while (!pending.isEmpty()) {
            final Object item = pending.pop();
            if (item instanceof final CarrierText text) {
                result.append(text.text());
            } else if (item instanceof final List<?> list) {
                pending.push(new CarrierText("]"));
                for (int index = list.size() - 1; index >= 0; index--) {
                    pending.push(Objects.requireNonNull(list.get(index), "converted list element"));
                    if (index > 0) {
                        pending.push(new CarrierText(", "));
                    }
                }
                pending.push(new CarrierText("["));
            } else if (item instanceof final Map<?, ?> map) {
                final List<? extends Map.Entry<?, ?>> entries = new ArrayList<>(map.entrySet());
                pending.push(new CarrierText("}"));
                for (int index = entries.size() - 1; index >= 0; index--) {
                    final Map.Entry<?, ?> entry = entries.get(index);
                    pending.push(Objects.requireNonNull(entry.getValue(), "converted map value"));
                    pending.push(new CarrierText("\"" + escape(String.valueOf(entry.getKey())) + "\" = "));
                    if (index > 0) {
                        pending.push(new CarrierText(", "));
                    }
                }
                pending.push(new CarrierText("{"));
            } else if (item instanceof final String text) {
                result.append('"').append(escape(text)).append('"');
            } else if (item instanceof final BigDecimal decimal) {
                result.append(decimal.toPlainString());
            } else {
                result.append(item);
            }
        }
        return result.toString();
    }

    /**
     * Adds a nested failure position only when one exists.
     *
     * @param word base failure word
     * @param at nested display position
     * @return stable failure spelling
     */
    @NotNull
    private static String failure(@NotNull final String word, @NotNull final String at) {
        return at.isEmpty() ? word : word + ' ' + at;
    }

    /**
     * Resolves one built-in type used by the fixed conversion matrix.
     *
     * @param name exact built-in spelling
     * @return shared built-in type
     * @throws AssertionError if the spelling is not registered
     */
    @NotNull
    private static XiniType requiredBuiltIn(@NotNull final String name) {
        final XiniType type = XiniType.builtIn(name);
        if (type == null) {
            throw new AssertionError("missing built-in type " + name);
        }
        return type;
    }

    /**
     * Finds the exclusive end of the first physical line.
     *
     * @param input complete input
     * @return offset before the first line terminator, or the input length
     */
    private static int firstLineEnd(@NotNull final String input) {
        for (int index = 0; index < input.length(); index++) {
            final char unit = input.charAt(index);
            if (unit == '\r' || unit == '\n') {
                return index;
            }
        }
        return input.length();
    }

    /**
     * Computes one snapshot from a completed XINI load.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface LoadRenderer {

        /**
         * Renders one completed load.
         *
         * @param load completed XINI load
         * @return stable snapshot text
         */
        @NotNull
        String render(@NotNull final XiniLoad load);
    }

    /**
     * Carries literal punctuation on the converted-carrier work stack.
     *
     * @param text punctuation to append
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record CarrierText(@NotNull String text) {

        /**
         * Rejects a null punctuation string.
         *
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private CarrierText {
            Objects.requireNonNull(text, "text");
        }
    }

    /**
     * Carries sortable coordinates and identity of one retained diagnostic.
     *
     * @param line one-based line, or {@code -1}
     * @param column one-based code-point column, or {@code -1}
     * @param code XINI diagnostic identifier
     * @param severity diagnostic severity
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DiagnosticRow(int line, int column, @NotNull String code, @NotNull Severity severity) {

        /**
         * Rejects null diagnostic-row components.
         *
         * @throws NullPointerException if a reference component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private DiagnosticRow {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(severity, "severity");
        }
    }
}
