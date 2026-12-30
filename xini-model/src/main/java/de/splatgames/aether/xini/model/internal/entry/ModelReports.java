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

package de.splatgames.aether.xini.model.internal.entry;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.xini.model.diagnostic.XiniIncludeCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniPreprocessCodes;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.load.internal.ReadReasons;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.source.FileRead;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.diagnostic.MessageTexts;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPathSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniValueSyntaxCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniPathCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.Charset;
import java.util.List;
import java.util.Objects;

/**
 * Builds every model diagnostic with consistent typed arguments, labels and bounded names.
 *
 * <p>No method receives or stores a configuration value. The helper is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModelReports {

    /**
     * Prevents instantiation of the static helper.
     */
    private ModelReports() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports a root read failure under a XINI code.
     *
     * @param diagnostics active query collector
     * @param failure failed read
     * @param maxFileBytes configured model byte limit
     * @throws NullPointerException if {@code diagnostics} or {@code failure} is {@code null}
     */
    public static void failure(@NotNull final Diagnostics diagnostics, @NotNull final FileRead.Failed failure,
                        final int maxFileBytes) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(failure, "failure");
        final LoadProblem problem = failure.problem();
        switch (problem.kind()) {
            case MALFORMED_INPUT, UNMAPPABLE_CHARACTER, UNEXPECTED_BYTE_ORDER_MARK -> {
                final Charset charset = failure.charset();
                final Diagnostic diagnostic = Diagnostic.builder(XiniSyntaxCodes.MALFORMED_INPUT,
                                XiniSyntaxCodes.MALFORMED_INPUT.message(
                                        Arg.text("charset", charset == null ? "unknown" : charset.name()),
                                        Arg.number("offset", Math.max(0L, problem.byteOffset()))))
                        .note("in " + boundedFileName(problem.name()))
                        .help("pass the charset of the file to the loader, or save it as UTF-8")
                        .build();
                diagnostics.emit(diagnostic);
            }
            case TOO_LARGE -> {
                final long limit = problem.byteOffset() >= 0 ? problem.byteOffset() : maxFileBytes;
                final Diagnostic diagnostic = Diagnostic.builder(XiniIncludeCodes.FILE_TOO_LARGE,
                                XiniIncludeCodes.FILE_TOO_LARGE.message(
                                        Arg.path("path", boundedFileName(problem.name())), Arg.number("limit", limit)))
                        .help("raise the limit with `LoadLimits.withMaxFileBytes(int)`")
                        .build();
                diagnostics.emit(diagnostic);
            }
            case IO -> diagnostics.report(XiniIncludeCodes.FILE_UNREADABLE, null,
                    Arg.path("path", boundedFileName(problem.name())),
                    Arg.text("reason", bounded(ReadReasons.of(problem.detail()))));
        }
    }

    /**
     * Reports one configured finite limit.
     *
     * @param diagnostics active collector
     * @param span optional refused node span
     * @param file source display name
     * @param maximum configured maximum
     * @param unit count unit
     * @param help optional actionable help
     * @throws NullPointerException if {@code diagnostics}, {@code file}, or {@code unit} is {@code null}
     */
    @SuppressWarnings("CheckReturnValue")
    public static void limit(@NotNull final Diagnostics diagnostics, @Nullable final Span span,
                      @NotNull final String file, final long maximum, @NotNull final String unit,
                      @Nullable final String help) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(unit, "unit");
        final Diagnostic.Builder builder = Diagnostic.builder(XiniSyntaxCodes.LIMIT_EXCEEDED,
                XiniSyntaxCodes.LIMIT_EXCEEDED.message(Arg.code("file", boundedFileName(file)),
                        Arg.number("max", maximum), Arg.text("unit", unit)));
        if (span != null) {
            builder.primary(span, null);
        }
        if (help != null) {
            builder.help(help);
        }
        diagnostics.emit(builder.build());
    }

    /**
     * Reports malformed UTF-16 text at a token.
     *
     * @param diagnostics active collector
     * @param span malformed token span
     * @param byteOffset twice the UTF-16 index in the file
     */
    static void malformedUtf16(@NotNull final Diagnostics diagnostics, @NotNull final Span span,
                               final long byteOffset) {
        diagnostics.report(XiniSyntaxCodes.MALFORMED_INPUT, span,
                Arg.text("charset", "UTF-16"), Arg.number("offset", byteOffset));
    }

    /**
     * Reports an undefined one-name computed body while withholding any value or longer script source.
     *
     * @param diagnostics active collector
     * @param name exact symbol-name span
     * @param symbol valid undefined symbol name
     * @param textMode whether the file retains script source as text
     * @throws NullPointerException if a reference argument is {@code null}
     */
    static void undefinedSymbolReference(@NotNull final Diagnostics diagnostics, @NotNull final Span name,
                                         @NotNull final String symbol, final boolean textMode) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(symbol, "symbol");
        final Diagnostic diagnostic = Diagnostic.builder(XiniPreprocessCodes.UNDEFINED_SYMBOL_REFERENCE,
                        XiniPreprocessCodes.UNDEFINED_SYMBOL_REFERENCE.message(Arg.code("name", symbol)))
                .primary(name, null)
                .help(textMode
                        ? "define it with `#define NAME value`, have the host define it, or request and grant "
                        + "script execution with `#scripts allow`"
                        : "define it with `#define NAME value`, have the host define it, or enable scripts with "
                        + "`#scripts allow`")
                .build();
        diagnostics.emit(diagnostic);
    }

    /**
     * Reports an unknown escape in a quoted path segment.
     *
     * @param diagnostics active collector
     * @param span span from the backslash through the escaped unit
     * @throws NullPointerException if {@code diagnostics} or {@code span} is {@code null}
     */
    public static void unknownEscape(@NotNull final Diagnostics diagnostics, @NotNull final Span span) {
        unknownEscape(diagnostics, span, null);
    }

    /**
     * Reports an unknown escape in a quoted text with the change that repairs it.
     *
     * @param diagnostics active collector
     * @param span span from the backslash through the escaped unit
     * @param fix the change for tools, or {@code null}
     * @throws NullPointerException if {@code diagnostics} or {@code span} is {@code null}
     * @since 0.2.0
     */
    public static void unknownEscape(@NotNull final Diagnostics diagnostics, @NotNull final Span span,
                                     @Nullable final Suggestion fix) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(span, "span");
        final Diagnostic.Builder diagnostic = Diagnostic.builder(XiniValueSyntaxCodes.UNKNOWN_ESCAPE,
                        XiniValueSyntaxCodes.UNKNOWN_ESCAPE.message())
                .primary(span, null)
                .help("use \\\\, \\" + '\"' + ", \\n, \\t, \\u{...}, or a raw 'single-quoted' segment");
        diagnostics.emit((fix == null ? diagnostic : diagnostic.suggest(fix)).build());
    }

    /**
     * Reports an empty part in a separator-split INI section name.
     *
     * @param diagnostics active collector
     * @param span complete section-name span
     * @throws NullPointerException if {@code diagnostics} or {@code span} is {@code null}
     */
    static void emptySegment(@NotNull final Diagnostics diagnostics, @NotNull final Span span) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(span, "span");
        final Diagnostic diagnostic = Diagnostic.builder(XiniPathSyntaxCodes.EMPTY_PATH_SEGMENT,
                        XiniPathSyntaxCodes.EMPTY_PATH_SEGMENT.message())
                .primary(span, null)
                .note("the section name is split at the INI path separator")
                .build();
        diagnostics.emit(diagnostic);
    }

    /**
     * Reports a bare-name character rejected by model path decoding.
     *
     * @param diagnostics active collector
     * @param span rejected code-point span
     * @param codePoint rejected Unicode code point
     * @throws NullPointerException if {@code diagnostics} or {@code span} is {@code null}
     */
    static void invalidNameCharacter(@NotNull final Diagnostics diagnostics, @NotNull final Span span,
                                     final int codePoint) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(span, "span");
        diagnostics.report(XiniSyntaxCodes.INVALID_NAME_CHARACTER, span,
                Arg.code("char", String.format(java.util.Locale.ROOT, "U+%04X", codePoint)));
    }

    /**
     * Reports a later header that reopens the first declaration of one section.
     *
     * @param diagnostics active collector
     * @param first first header declaration
     * @param later later header declaration
     * @throws NullPointerException if an argument is {@code null}
     */
    static void sectionReopened(@NotNull final Diagnostics diagnostics, @NotNull final SectionDeclaration first,
                                @NotNull final SectionDeclaration later) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(later, "later");
        final Diagnostic diagnostic = Diagnostic.builder(XiniPathCodes.SECTION_REOPENED,
                        XiniPathCodes.SECTION_REOPENED.message(
                                Arg.code("path", bounded(later.path().toString()))))
                .primary(later.pathSpan(), null)
                .secondary(first.pathSpan(), "first opened here")
                .build();
        diagnostics.emit(diagnostic);
    }

    /**
     * Reports a key path that also denotes a section.
     *
     * @param diagnostics active collector
     * @param declaration first declaration of the key path
     * @param witness source span proving section membership
     * @param witnessLabel explanation attached to the witness
     * @throws NullPointerException if an argument is {@code null}
     */
    static void valueAndSection(@NotNull final Diagnostics diagnostics, @NotNull final Declaration declaration,
                                @NotNull final Span witness, @NotNull final String witnessLabel) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(declaration, "declaration");
        Objects.requireNonNull(witness, "witness");
        Objects.requireNonNull(witnessLabel, "witnessLabel");
        final Diagnostic diagnostic = Diagnostic.builder(XiniPathCodes.VALUE_AND_SECTION,
                        XiniPathCodes.VALUE_AND_SECTION.message(
                                Arg.code("path", bounded(declaration.path().toString()))))
                .primary(declaration.keySpan(), null)
                .secondary(witness, witnessLabel)
                .build();
        diagnostics.emit(diagnostic);
    }

    /**
     * Reports distinct sibling key names with the same confusable comparison key.
     *
     * @param diagnostics active collector
     * @param first first spelling
     * @param later later spelling
     * @throws NullPointerException if an argument is {@code null}
     */
    static void confusableKeys(@NotNull final Diagnostics diagnostics, @NotNull final Declaration first,
                               @NotNull final Declaration later) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(later, "later");
        final Diagnostic diagnostic = Diagnostic.builder(XiniPathCodes.CONFUSABLE_KEYS,
                        XiniPathCodes.CONFUSABLE_KEYS.message(
                                Arg.code("a", bounded(first.path().last())),
                                Arg.code("b", bounded(later.path().last()))))
                .primary(later.keySpan(), null)
                .secondary(first.keySpan(), "the other spelling")
                .build();
        diagnostics.emit(diagnostic);
    }

    /**
     * Reports one decoded name whose spelling is not NFC.
     *
     * @param diagnostics active collector
     * @param span segment token span
     * @param name decoded name before normalization
     * @throws NullPointerException if an argument is {@code null}
     */
    static void nonNfcName(@NotNull final Diagnostics diagnostics, @NotNull final Span span,
                           @NotNull final String name) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(name, "name");
        diagnostics.report(XiniPathCodes.NON_NFC_NAME, span, Arg.code("name", bounded(name)));
    }

    /**
     * Reports a duplicate definition at the later occurrence.
     *
     * @param diagnostics active collector
     * @param level document language level
     * @param path duplicated path
     * @param first first occurrence
     * @param later later occurrence
     * @param winner whether the first or last occurrence wins
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     */
    public static void duplicate(@NotNull final Diagnostics diagnostics, @NotNull final XiniLevel level,
                          @NotNull final XiniPath path, @NotNull final Declaration first,
                          @NotNull final Declaration later, @NotNull final String winner) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        final Diagnostic diagnostic;
        if (level == XiniLevel.INI) {
            diagnostic = Diagnostic.builder(XiniPathCodes.KEY_DEFINED_AGAIN,
                            XiniPathCodes.KEY_DEFINED_AGAIN.message(
                                    Arg.code("key", bounded(path.last())), Arg.text("winner", winner)))
                    .primary(later.keySpan(), null)
                    .secondary(first.keySpan(), "first defined here")
                    .build();
        } else {
            diagnostic = Diagnostic.builder(XiniPathCodes.KEY_DEFINED_TWICE,
                            XiniPathCodes.KEY_DEFINED_TWICE.message(Arg.code("path", bounded(path.toString()))))
                    .primary(later.keySpan(), null)
                    .secondary(first.keySpan(), "first defined here")
                    .build();
        }
        diagnostics.emit(diagnostic);
    }

    /**
     * Adds the include site that first entered a represented file when it is not the load root.
     *
     * @param builder diagnostic under construction
     * @param resource represented file identity
     * @param graph source graph
     * @throws NullPointerException if an argument is {@code null}
     */
    public static void enteringNote(@NotNull final Diagnostic.Builder builder,
                             @NotNull final ResourceId resource,
                             @NotNull final XiniSourceGraph graph) {
        Objects.requireNonNull(builder, "builder");
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(graph, "graph");
        final IncludeEdgeInfo edge = graph.enteredBy(resource);
        if (edge != null) {
            final XiniDocument document = graph.find(resource);
            final String display = document == null ? displayName(resource)
                    : boundedFileName(document.unit().name());
            final Diagnostic.Builder _ = builder.note(edge.directive(), display + " is included from here");
        }
    }

    /**
     * Finds the first unpaired surrogate in text.
     *
     * @param text candidate text
     * @param cancellation cooperative token
     * @return its UTF-16 index, or {@code -1} when well formed
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws NullPointerException if {@code text} or {@code cancellation} is {@code null}
     */
    static int malformedIndex(@NotNull final String text,
                              @NotNull final de.splatgames.aether.nodes.control.Cancellation cancellation) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(cancellation, "cancellation");
        for (int index = 0; index < text.length(); index++) {
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final char current = text.charAt(index);
            if (Character.isHighSurrogate(current)) {
                if (index + 1 >= text.length() || !Character.isLowSurrogate(text.charAt(index + 1))) {
                    return index;
                }
                index++;
            } else if (Character.isLowSurrogate(current)) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Builds a note whose names and values can hold a backquote, as a quoted key or a file name can.
     *
     * <p>A name written into the text of a note cannot be told from the text; an argument stays apart from it.
     *
     * @param kind kind of the note
     * @param template text with a placeholder for each argument
     * @param arguments the names and values
     * @return the note
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the arguments do not fit the template
     * @since 0.2.0
     */
    @NotNull
    public static Note note(@NotNull final NoteKind kind, @NotNull final String template,
                            @NotNull final Arg... arguments) {
        return Note.of(Objects.requireNonNull(kind, "kind"),
                MessageTemplate.of(Objects.requireNonNull(template, "template")).bind(arguments), List.of());
    }

    /**
     * Brings user-controlled text into one line and truncates it without splitting a surrogate pair.
     *
     * @param value unbounded text
     * @return one line of at most 63 UTF-16 units including an ellipsis
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    public static String bounded(@NotNull final String value) {
        return MessageTexts.shortened(Objects.requireNonNull(value, "value"), 60);
    }

    /**
     * Names a resource that has no loaded document, for a message.
     *
     * <p>A load names the files it read by their path below the load root. A resource without a document has no such
     * name, so a file is named by its last path segment, never by its directories; any other resource is named by its
     * canonical form, which carries no directory.
     *
     * @param resource resource identity
     * @return bounded display name
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @NotNull
    public static String displayName(@NotNull final ResourceId resource) {
        Objects.requireNonNull(resource, "resource");
        final String canonical = resource.canonical();
        if (!"file".equals(resource.scheme())) {
            return boundedFileName(canonical);
        }
        final int slash = Math.max(canonical.lastIndexOf('/'), canonical.lastIndexOf('\\'));
        return boundedFileName(slash < 0 ? canonical : canonical.substring(slash + 1));
    }

    /**
     * Truncates a file name from the front without splitting a surrogate pair.
     *
     * <p>File-system paths commonly share a long deployment prefix. Retaining the suffix keeps the named file
     * identifiable while preserving the same bounded diagnostic size as other user-controlled names.
     *
     * @param value unbounded file name
     * @return text of at most 63 UTF-16 units including a leading ellipsis
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    public static String boundedFileName(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        if (value.length() <= 60) {
            return value;
        }
        int start = value.length() - 60;
        if (Character.isLowSurrogate(value.charAt(start))) {
            start++;
        }
        return "..." + value.substring(start);
    }
}
