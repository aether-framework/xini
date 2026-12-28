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

package de.splatgames.aether.xini.store.export;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.internal.LiteralRespeller;
import de.splatgames.aether.xini.store.internal.Spelling;
import de.splatgames.aether.xini.store.internal.TypeSpelling;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Writes an {@link ExportDocument} as a flattened XINI file.
 *
 * <h2>Layout</h2>
 * Lines end with {@code \n}, the text ends with one line feed, and one empty line precedes every block after the
 * header. The blocks are, in order: the header ({@code #xini 1}, or {@code #xini 1.1} and so on when a script text
 * comes from a file of that version, and {@code #scripts allow} when the document holds the text of a script that
 * runs, {@code #scripts text} when it holds script text that nothing runs); one
 * {@code unit} declaration per quantity type in use, in order of first use, each with the units in declaration order
 * and the factors as counts of the base unit; the keys that lie before the first section; and one block per
 * section, which gathers all keys of the section even when they were interleaved with other sections in the
 * snapshot.
 *
 * <p>A key line reads {@code [modifiers ]name[: type] = literal[ # file:line]}. The modifiers are written in the order
 * {@code read-only}, {@code volatile}, {@code secret}, {@code required}, {@code deprecated(...)}. A masked key is
 * written with its declared type and the bare placeholder {@code <redacted>} as in {@code secret name: string =
 * <redacted>}: the key, its modifiers and its type stay visible, and the loader refuses the placeholder with
 * {@code XINI1033}, so that the export is never used as a configuration with a value that nobody wrote. The literal
 * of a value is spelled by the same printer that edits use and is verified by reading it back; a value for which no
 * such spelling exists is refused with {@code XINI4103}.
 *
 * <p>The text is built in one {@link StringBuilder}; each line is charged to the output limit before it is appended.
 * Includes, symbols, conditionals, the module name and the layering modifiers are never written.
 *
 * <p>The sink holds no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FlatXiniSink implements ExportSink {

    /**
     * The one instance.
     */
    @NotNull
    static final FlatXiniSink INSTANCE = new FlatXiniSink();

    /**
     * Number of entries between cancellation checks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Longest file name written into an origin comment.
     */
    private static final int MAX_ORIGIN_NAME = 200;

    /**
     * Creates the sink.
     */
    private FlatXiniSink() {
        // stateless
    }

    /**
     * Writes a document as flattened XINI.
     *
     * @param document the prepared document
     * @param cancellation the cancellation token
     * @return the file text, or the refusal
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public ExportResult write(@NotNull final ExportDocument document, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final int limit = document.options().maxLength();
        final Out out = new Out(new ExportBudget(limit));
        try {
            out.line(document.versionMinor() == 0 ? "#xini 1" : "#xini 1." + document.versionMinor());
            if (document.runsScript()) {
                out.line("#scripts allow");
            } else if (document.hasScript()) {
                out.line("#scripts text");
            }
            if (!document.quantityTypes().isEmpty()) {
                out.line("");
                for (final XiniType type : document.quantityTypes()) {
                    out.line(unitLine(type, document));
                }
            }
            final TypeResolver resolver = resolver(document);
            final List<ExportEntry> root = new ArrayList<>();
            final Map<XiniPath, List<ExportEntry>> sections = new LinkedHashMap<>();
            for (final XiniPath section : document.sections()) {
                sections.put(section, new ArrayList<>());
            }
            for (final ExportEntry entry : document.entries()) {
                if (entry.path().length() == 1) {
                    root.add(entry);
                } else {
                    sections.get(entry.path().parent()).add(entry);
                }
            }
            writeBlocks(document, root, sections, resolver, out, cancellation);
            return ExportResult.written(out.text.toString());
        } catch (final ExportBudget.Exceeded exceeded) {
            return ExportResult.refused(List.of(ExportReports.tooLarge(limit)));
        } catch (final NotExportable refusal) {
            return ExportResult.refused(List.of(
                    ExportReports.notExportable(refusal.path, refusal.kind, ExportReports.FLAT_FORMAT)));
        }
    }

    /**
     * Writes the root block and the section blocks.
     *
     * @param document the document
     * @param root the keys before the first section
     * @param sections the keys of each section, in section order
     * @param resolver the resolver of written quantity names
     * @param out the output
     * @param cancellation the cancellation token
     * @throws NotExportable if a value has no spelling
     * @throws ExportBudget.Exceeded if the text passes the output limit
     */
    private static void writeBlocks(@NotNull final ExportDocument document, @NotNull final List<ExportEntry> root,
                                    @NotNull final Map<XiniPath, List<ExportEntry>> sections,
                                    @NotNull final TypeResolver resolver, @NotNull final Out out,
                                    @NotNull final Cancellation cancellation) {
        int steps = 0;
        if (!root.isEmpty()) {
            out.line("");
            for (final ExportEntry entry : root) {
                steps++;
                if (steps % CANCELLATION_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                out.line(keyLine(entry, document, resolver, out, cancellation));
            }
        }
        for (final Map.Entry<XiniPath, List<ExportEntry>> section : sections.entrySet()) {
            out.line("");
            out.line("[" + section.getKey() + "]");
            for (final ExportEntry entry : section.getValue()) {
                steps++;
                if (steps % CANCELLATION_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                out.line(keyLine(entry, document, resolver, out, cancellation));
            }
        }
    }

    /**
     * Builds the declaration line of a quantity type.
     *
     * @param type the quantity type
     * @param document the document that names it
     * @return the {@code unit} line
     */
    @NotNull
    private static String unitLine(@NotNull final XiniType type, @NotNull final ExportDocument document) {
        final StringBuilder line = new StringBuilder("unit ").append(document.quantityName(type)).append(": ")
                .append(Objects.requireNonNull(type.baseType(), "baseType").name()).append(" { ");
        boolean first = true;
        for (final XiniUnit unit : type.units()) {
            if (!first) {
                line.append(", ");
            }
            first = false;
            line.append(unit.name()).append(" = ").append(unit.factor());
        }
        return line.append(" }").toString();
    }

    /**
     * Creates the resolver of the written quantity names.
     *
     * @param document the document
     * @return a resolver that knows each written name
     */
    @NotNull
    private static TypeResolver resolver(@NotNull final ExportDocument document) {
        final Map<String, XiniType> byName = new HashMap<>();
        for (final XiniType type : document.quantityTypes()) {
            byName.put(document.quantityName(type), type);
        }
        return byName::get;
    }

    /**
     * Builds the line of one key.
     *
     * @param entry the key
     * @param document the document
     * @param resolver the resolver of written quantity names
     * @param out the output whose budget a value too long for the limit is refused against before it is spelled
     * @param cancellation the cancellation token
     * @return the line, without its line feed
     * @throws NotExportable if a value or modifier text has no spelling
     * @throws ExportBudget.Exceeded if the line cannot fit the output limit
     */
    @NotNull
    private static String keyLine(@NotNull final ExportEntry entry, @NotNull final ExportDocument document,
                                  @NotNull final TypeResolver resolver, @NotNull final Out out,
                                  @NotNull final Cancellation cancellation) {
        if (entry.content() instanceof final ExportContent.Value held) {
            out.budget.require(textLength(held.value()));
        }
        final StringBuilder line = new StringBuilder();
        appendModifiers(entry, line, cancellation);
        line.append(XiniPath.of(entry.path().last()));
        if (entry.type() != null) {
            line.append(": ").append(TypeSpelling.spell(entry.type(), document::quantityName,
                    document::declares));
        }
        line.append(" = ");
        final ExportContent content = entry.content();
        if (content instanceof ExportContent.Redacted) {
            line.append(LiteralClassifier.REDACTED);
        } else if (content instanceof final ExportContent.Source source) {
            line.append("${").append(source.body()).append('}');
        } else {
            final XiniValue value = ((ExportContent.Value) content).value();
            line.append(literal(entry, value, resolver, cancellation));
        }
        if (document.options().origins()) {
            line.append(" # ").append(originName(entry.origin().file().name())).append(':')
                    .append(entry.origin().line());
        }
        return line.toString();
    }

    /**
     * Counts the characters of all text a value holds, which every spelling of it contains at least once.
     *
     * @param value the value
     * @return the sum of the lengths of its strings, map keys included
     */
    private static long textLength(@NotNull final XiniValue value) {
        long total = 0;
        final java.util.ArrayDeque<XiniValue> pending = new java.util.ArrayDeque<>();
        pending.push(value);
        while (!pending.isEmpty()) {
            final XiniValue current = pending.pop();
            if (current instanceof final XiniValue.Text text) {
                total += text.value().length();
            } else if (current instanceof final XiniValue.Typed typed) {
                total += typed.value().length();
            } else if (current instanceof final XiniValue.ListValue list) {
                list.elements().forEach(pending::push);
            } else if (current instanceof final XiniValue.MapValue map) {
                for (final Map.Entry<String, XiniValue> item : map.entries().entrySet()) {
                    total += item.getKey().length();
                    pending.push(item.getValue());
                }
            }
        }
        return total;
    }

    /**
     * Appends the modifiers of a key, each followed by a blank.
     *
     * @param entry the key
     * @param line the line under construction
     * @param cancellation the cancellation token
     * @throws NotExportable if the deprecation message has no spelling
     */
    private static void appendModifiers(@NotNull final ExportEntry entry, @NotNull final StringBuilder line,
                                        @NotNull final Cancellation cancellation) {
        final ModifierSet set = entry.modifiers();
        if (set.contains(XiniModifier.READ_ONLY)) {
            line.append("read-only ");
        }
        if (set.contains(XiniModifier.VOLATILE)) {
            line.append("volatile ");
        }
        if (set.contains(XiniModifier.SECRET)) {
            line.append("secret ");
        }
        if (set.contains(XiniModifier.REQUIRED)) {
            line.append("required ");
        }
        if (set.contains(XiniModifier.DEPRECATED)) {
            line.append("deprecated");
            final String message = set.deprecation();
            if (message != null) {
                final Spelling spelling = LiteralRespeller.respell(null, XiniValue.of(message),
                        XiniLanguage.xini(), null, TypeResolver.NONE, cancellation);
                if (!spelling.isRepresentable()) {
                    throw new NotExportable(entry.path(), XiniValueKind.TEXT);
                }
                line.append('(').append(spelling.text()).append(')');
            }
            line.append(' ');
        }
    }

    /**
     * Makes a file name fit on a comment line.
     *
     * <p>Line breaks and other control characters become {@code ?}, and a name longer than 200 characters keeps its
     * end behind an ellipsis.
     *
     * @param name the file name
     * @return the name as written into the comment
     */
    @NotNull
    private static String originName(@NotNull final String name) {
        String shown = name;
        if (shown.length() > MAX_ORIGIN_NAME) {
            int start = shown.length() - MAX_ORIGIN_NAME;
            if (Character.isLowSurrogate(shown.charAt(start))) {
                start++;
            }
            shown = "..." + shown.substring(start);
        }
        final StringBuilder clean = new StringBuilder(shown.length());
        for (int index = 0; index < shown.length(); index++) {
            final char unit = shown.charAt(index);
            final boolean control = unit < 0x20 || unit == 0x7F || (unit >= 0x80 && unit < 0xA0)
                    || unit == 0x2028 || unit == 0x2029;
            clean.append(control ? '?' : unit);
        }
        return clean.toString();
    }

    /**
     * Spells the value of a key as a literal.
     *
     * <p>A path or URI is spelled as the string it holds, because the declared type turns the string back; the
     * printer itself has no spelling for typed values. A value of a script-declared structured or named type has none
     * in a file that declares no types.
     *
     * @param entry the key
     * @param value the value
     * @param resolver the resolver of written quantity names
     * @param cancellation the cancellation token
     * @return the literal
     * @throws NotExportable if no spelling exists
     */
    @NotNull
    private static String literal(@NotNull final ExportEntry entry, @NotNull final XiniValue value,
                                  @NotNull final TypeResolver resolver, @NotNull final Cancellation cancellation) {
        final Spelling spelling;
        if (value instanceof final XiniValue.Typed typed) {
            if (!typed.type().equals(XiniType.PATH) && !typed.type().equals(XiniType.URI)) {
                throw new NotExportable(entry.path(), value.kind());
            }
            spelling = LiteralRespeller.respell(null, XiniValue.of(typed.value()), XiniLanguage.xini(), null,
                    resolver, cancellation);
        } else {
            spelling = LiteralRespeller.respell(null, value, XiniLanguage.xini(), entry.type(), resolver,
                    cancellation);
        }
        if (!spelling.isRepresentable()) {
            throw new NotExportable(entry.path(), value.kind());
        }
        return spelling.text();
    }

    /**
     * The stackless abort of a value that has no spelling in a file.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NotExportable extends RuntimeException {

        /**
         * Serialization version of the exception.
         */
        private static final long serialVersionUID = 1L;

        /**
         * The path of the key.
         */
        private final transient XiniPath path;

        /**
         * The kind of the value.
         */
        private final transient XiniValueKind kind;

        /**
         * Creates the abort without a message and without a stack trace.
         *
         * @param path the path of the key
         * @param kind the kind of the value
         */
        private NotExportable(@NotNull final XiniPath path, @NotNull final XiniValueKind kind) {
            super(null, null, false, false);
            this.path = path;
            this.kind = kind;
        }
    }

    /**
     * The output text with its budget.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Out {

        /**
         * The text so far.
         */
        @NotNull
        private final StringBuilder text = new StringBuilder();

        /**
         * The budget every line is charged to.
         */
        @NotNull
        private final ExportBudget budget;

        /**
         * Creates the output.
         *
         * @param budget the budget
         */
        private Out(@NotNull final ExportBudget budget) {
            this.budget = budget;
        }

        /**
         * Charges a line with its line feed and appends it.
         *
         * @param line the line without its line feed
         * @throws ExportBudget.Exceeded if the text would pass the output limit
         */
        private void line(@NotNull final String line) {
            this.budget.charge(line.length() + 1L);
            this.text.append(line).append('\n');
        }
    }
}
