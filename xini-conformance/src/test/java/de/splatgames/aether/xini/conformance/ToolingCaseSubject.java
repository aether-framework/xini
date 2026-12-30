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

import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.hints.InlayHint;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.ide.structure.FoldingRange;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.format.XiniFormatOptions;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Runs the editor and formatter cases of the {@code tooling} group.
 *
 * <p>Kinds:
 * <ul>
 *   <li>{@code inactive} - per symbol set of the manifest's {@code editor} member a line {@code [<set>]}, then one
 *       line {@code L:C-L:C} per inactive-range hint {@code XINI7200} in start order, one-based lines and UTF-16
 *       columns, the end exclusive; no text of a range is printed;</li>
 *   <li>{@code folding} - one line {@code L-L <kind>} per folding range, from the line of its first to the line of its
 *       last character, sorted by start and then by end descending;</li>
 *   <li>{@code outline} - one line per symbol in tree order, two blanks per depth,
 *       {@code <name> <SymbolKind> L:C-L:C}, followed by {@code  inactive} for a symbol the editor marks inactive;</li>
 *   <li>{@code hover} - one line {@code L:C-L:C <text>} per range that answers with a hover, in start order, the end
 *       exclusive; {@code  | } stands for a line break of the text;</li>
 *   <li>{@code definition} - one line {@code L:C-L:C -> <file> L:C-L:C} per run of neighbouring caret positions with
 *       the same targets, both ends of the run inclusive, further targets behind a comma;</li>
 *   <li>{@code actions} - one line {@code <title><tab><kind>} per action at the caret mark {@code <|>}, {@code
 *       preferred} behind a preferred one, then the action for the whole file; below each its edits, {@code L:C-L:C
 *       "<new text>"};</li>
 *   <li>{@code overrides} - {@code [<file>]} per file of the case, then {@code <key> L:C-L:C} per key that overrides
 *       or is overridden and one indented line per related occurrence, the nearest first; {@code not complete} stands
 *       behind the file when a bound cut the answer;</li>
 *   <li>{@code inlay} - one line {@code L:C <kind> "<label>"} per hint that the editor shows with its settings
 *       unchanged, the kind in small letters;</li>
 *   <li>{@code rename} - for the mark {@code <|name>} in the root, which gives the caret and the new name: {@code
 *       [<file>]} per changed file and {@code L:C-L:C "<new text>"} per change, or {@code refused: } and the message
 *       with the place in the way;</li>
 *   <li>{@code format} - the formatter status, then {@code code severity} per diagnostic;</li>
 *   <li>{@code formatted} - the exact bytes the formatter returns.</li>
 * </ul>
 *
 * <p>Folding, outline, hover and definition are taken under the first symbol set of the manifest, or with nothing
 * configured when it names none. The check refuses a condition that reads a platform built-in ({@code os.}, {@code
 * java.}, {@code file.}), because the editor reads the real machine, and runs the formatting invariants of {@link
 * FormatRun} for every case that formats. A case named {@code reserved-*} must keep every reserved directive line
 * byte for byte.
 *
 * <p>A listed known defect is a case whose expectation states the rule while the implementation still deviates. It
 * records the exact deviating output: the snapshot passes only while the actual output equals that record, and fails
 * both once the output matches the expectation (repaired) and when it differs in any other way.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ToolingCaseSubject implements CaseSubject {

    /**
     * A conditional directive line.
     */
    private static final Pattern CONDITION = Pattern.compile("[ \\t]*#(?:if|elif|ifdef|ifndef)\\b.*");

    /**
     * A platform built-in the editor reads from the machine.
     */
    private static final Pattern PLATFORM = Pattern.compile("\\b(?:os|java|file)\\.");

    /**
     * A reserved directive line.
     */
    private static final Pattern RESERVED = Pattern.compile("(?m)^[ \\t]*#(?:feature|preview|unsafe)\\b[^\\r\\n]*");

    /**
     * Folder of the texts that the editor holds for the files of the same name.
     */
    private static final String UNSAVED = "unsaved/";

    /**
     * Marks the caret of a completion or quick-fix case in its input.
     */
    @NotNull
    private static final String CARET = "<|>";

    /**
     * Marks the caret and the new name of a rename case in its input.
     */
    @NotNull
    private static final Pattern NEW_NAME = Pattern.compile("<\\|([^<>|\\s]+)>");

    /**
     * The place that the editor selects after an action, at the end of its kind.
     */
    @NotNull
    private static final Pattern SELECTED = Pattern.compile("\\.select\\.(\\d+)\\.(\\d+)$");

    /**
     * Upper bound of outline symbols rendered for one document.
     */
    private static final int MAX_SYMBOLS = 100_000;

    /**
     * Known defects by {@code <case>/<kind>}, each with the deviation it stands for.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, Deviation> knownDefects;

    /**
     * Creates a subject.
     *
     * @param knownDefects known defects by {@code <case>/<kind>}
     */
    private ToolingCaseSubject(@NotNull final Map<String, Deviation> knownDefects) {
        this.knownDefects = Map.copyOf(knownDefects);
    }

    /**
     * Creates a subject with its known defects.
     *
     * @param knownDefects deviations by {@code <case>/<kind>}, the case named relative to the group root
     * @return subject
     * @throws NullPointerException if {@code knownDefects} or an entry is {@code null}
     */
    @NotNull
    static ToolingCaseSubject create(@NotNull final Map<String, Deviation> knownDefects) {
        return new ToolingCaseSubject(Objects.requireNonNull(knownDefects, "knownDefects"));
    }

    /**
     * Produces a text kind of the case.
     *
     * @param subject case and parsed manifest
     * @param kind {@code inactive}, {@code folding}, {@code outline}, {@code hover}, {@code definition},
     *             {@code completion}, {@code actions}, {@code overrides}, {@code rename},
     *             {@code inlay} or {@code format}
     * @return newline-terminated lines
     * @throws AssertionError if the kind is not produced by tooling cases, or a known defect no longer
     *         deviates as recorded
     */
    @NotNull
    @Override
    public String snapshot(@NotNull final ConformanceCase subject, @NotNull final String kind) {
        final String actual = switch (kind) {
            case "inactive" -> inactive(subject);
            case "folding" -> folding(subject);
            case "outline" -> outline(subject);
            case "hover" -> hover(subject);
            case "definition" -> definition(subject);
            case "completion" -> completion(subject);
            case "actions" -> actions(subject);
            case "overrides" -> overrides(subject);
            case "rename" -> rename(subject);
            case "inlay" -> inlay(subject);
            case "format" -> run(subject).report();
            default -> throw new AssertionError(subject.name() + ": tooling cases do not produce kind '" + kind + "'");
        };
        return knownDefect(subject, kind, actual, this.knownDefects.get(subject.name() + '/' + kind));
    }

    /**
     * Compares a kind's output with a recorded known defect.
     *
     * <p>Without a deviation the output is returned as it is. With one, the output must equal the recorded deviation
     * exactly, and the committed expectation, which states the rule, is returned in its place; an output that matches
     * the expectation or deviates differently fails, so the list cannot outlive the defect or hide a new one.
     *
     * @param subject case and parsed manifest
     * @param kind snapshot kind
     * @param actual output the implementation produces now
     * @param deviation recorded deviation of the case and kind, or {@code null} when none is listed
     * @return the output to compare with the expectation
     * @throws AssertionError if a listed defect is gone or deviates in another way than recorded
     * @throws UncheckedIOException if the expectation cannot be read
     */
    @NotNull
    static String knownDefect(@NotNull final ConformanceCase subject,
                              @NotNull final String kind,
                              @NotNull final String actual,
                              @Nullable final Deviation deviation) {
        if (deviation == null) {
            return actual;
        }
        final String expected = expectation(subject, kind);
        if (expected.equals(actual)) {
            throw new AssertionError(subject.name() + '/' + kind + " is listed as a known defect ("
                    + deviation.description() + ") but now matches its expectation; remove it from the list");
        }
        if (!deviation.recorded().equals(actual)) {
            throw new AssertionError(subject.name() + '/' + kind + " is listed as a known defect ("
                    + deviation.description() + ") but deviates in another way than recorded:\n" + actual);
        }
        return expected;
    }

    /**
     * Returns the formatted bytes of the case.
     *
     * @param subject case and parsed manifest
     * @param kind {@code formatted}
     * @return the formatter output, or {@code null} for any other kind
     */
    @Override
    public byte @Nullable [] bytes(@NotNull final ConformanceCase subject, @NotNull final String kind) {
        return kind.equals("formatted") ? run(subject).output() : null;
    }

    /**
     * Reports whether the root parses with an error at the manifest's level and profile.
     *
     * @param subject case and parsed manifest
     * @return error presence
     */
    @Override
    public boolean hasErrors(@NotNull final ConformanceCase subject) {
        final String marked = FormatRun.decode(subject.bytes(subject.manifest().root())).replace(CARET, "");
        final String text = subject.manifest().snapshots().contains("rename")
                ? NEW_NAME.matcher(marked).replaceFirst("") : marked;
        return XiniLanguage.of(subject.manifest().level(),
                        XiniSyntax.versioned(XiniFormatOptions.defaults().parseOptions()
                                .withProfile(subject.manifest().profile()), text))
                .parse(SourceUnit.standalone(SourceText.of(subject.manifest().root(), text))).hasErrors();
    }

    /**
     * Requires platform-free conditions, the formatting invariants and kept reserved directive lines.
     *
     * @param subject case and parsed manifest
     * @throws AssertionError if one of the rules is broken
     */
    @Override
    public void check(@NotNull final ConformanceCase subject) {
        final String input = FormatRun.decode(subject.bytes(subject.manifest().root()));
        for (final String line : input.split("\r\n|\r|\n", -1)) {
            if (CONDITION.matcher(line).matches() && PLATFORM.matcher(line).find()) {
                throw new AssertionError(subject.name() + ": a condition reads a platform built-in, which the "
                        + "editor takes from the machine");
            }
        }
        if (!subject.manifest().snapshots().contains("format")
                && !subject.manifest().snapshots().contains("formatted")) {
            return;
        }
        final FormatRun run = run(subject);
        final List<String> violations = run.violations();
        if (!violations.isEmpty()) {
            throw new AssertionError(subject.name() + ": " + violations);
        }
        if (subject.name().startsWith("reserved-")) {
            final String output = run.result().text();
            final Matcher reserved = RESERVED.matcher(input);
            boolean any = false;
            while (reserved.find()) {
                any = true;
                if (!output.contains(reserved.group())) {
                    throw new AssertionError(subject.name() + ": reserved directive line " + reserved.group()
                            + " was not kept byte for byte");
                }
            }
            if (!any) {
                throw new AssertionError(subject.name() + ": a reserved case holds no reserved directive");
            }
        }
    }

    /**
     * Formats the root of the case with the manifest's options.
     *
     * @param subject case and parsed manifest
     * @return the run
     */
    @NotNull
    private static FormatRun run(@NotNull final ConformanceCase subject) {
        final String root = subject.manifest().root();
        final boolean named = root.endsWith(".ini") || root.endsWith(".xini");
        return FormatRun.of(subject.bytes(root), root, subject.manifest().profile(),
                named ? null : subject.manifest().level(), FormatRun.options(subject.manifest().format()));
    }

    /**
     * Renders the inactive ranges under every symbol set.
     *
     * @param subject case and parsed manifest
     * @return set headers and range lines
     * @throws AssertionError if the manifest names no symbol set
     */
    @NotNull
    private static String inactive(@NotNull final ConformanceCase subject) {
        if (subject.manifest().editor().isEmpty()) {
            throw new AssertionError(subject.name() + ": kind 'inactive' needs the manifest member 'editor'");
        }
        final StringBuilder text = new StringBuilder();
        try (EditorHost host = open(subject)) {
            for (final Map.Entry<String, Map<String, String>> set : subject.manifest().editor().entrySet()) {
                host.symbols(set.getValue());
                text.append('[').append(set.getKey()).append("]\n");
                final List<FileDiagnostic> hints = new ArrayList<>(host.inactive());
                hints.sort(Comparator.comparingInt((FileDiagnostic hint) -> hint.range().start())
                        .thenComparingInt(hint -> hint.range().end()));
                for (final FileDiagnostic hint : hints) {
                    text.append(host.position(hint.range().start())).append('-')
                            .append(host.position(hint.range().end())).append('\n');
                }
            }
        }
        return text.toString();
    }

    /**
     * Renders the folding ranges.
     *
     * @param subject case and parsed manifest
     * @return range lines
     */
    @NotNull
    private static String folding(@NotNull final ConformanceCase subject) {
        final StringBuilder text = new StringBuilder();
        try (EditorHost host = opened(subject)) {
            final List<FoldingRange> ranges = new ArrayList<>(host.folding());
            ranges.sort(Comparator.comparingInt(FoldingRange::start)
                    .thenComparing(Comparator.comparingInt(FoldingRange::end).reversed()));
            for (final FoldingRange range : ranges) {
                text.append(host.line(range.start())).append('-')
                        .append(host.line(Math.max(range.start(), range.end() - 1))).append(' ')
                        .append(range.kind().name()).append('\n');
            }
        }
        return text.toString();
    }

    /**
     * Renders the outline.
     *
     * @param subject case and parsed manifest
     * @return symbol lines in tree order
     * @throws IllegalStateException if the outline has more than 100,000 symbols
     */
    @NotNull
    private static String outline(@NotNull final ConformanceCase subject) {
        final StringBuilder text = new StringBuilder();
        try (EditorHost host = opened(subject)) {
            final Deque<Pending> pending = new ArrayDeque<>();
            final List<DocumentSymbol> roots = host.outline();
            for (int index = roots.size() - 1; index >= 0; index--) {
                pending.push(new Pending(roots.get(index), 0));
            }
            int rendered = 0;
            while (!pending.isEmpty()) {
                if (++rendered > MAX_SYMBOLS) {
                    throw new IllegalStateException("more than " + MAX_SYMBOLS + " outline symbols");
                }
                final Pending next = pending.pop();
                final DocumentSymbol symbol = next.symbol();
                final int depth = next.depth();
                text.append("  ".repeat(depth)).append(symbol.name()).append(' ').append(symbol.kind().name())
                        .append(' ').append(host.position(symbol.range().start())).append('-')
                        .append(host.position(symbol.range().end()));
                if (markedInactive(symbol)) {
                    text.append(" inactive");
                }
                text.append('\n');
                final List<DocumentSymbol> children = symbol.children();
                for (int index = children.size() - 1; index >= 0; index--) {
                    pending.push(new Pending(children.get(index), depth + 1));
                }
            }
        }
        return text.toString();
    }

    /**
     * Renders the hover of every range that has one.
     *
     * @param subject case and parsed manifest
     * @return hover lines in start order
     * @throws AssertionError if a hover names no range
     */
    @NotNull
    private static String hover(@NotNull final ConformanceCase subject) {
        final Map<TextRange, String> hovers = new TreeMap<>(Comparator.comparingInt(TextRange::start)
                .thenComparingInt(TextRange::end));
        final StringBuilder text = new StringBuilder();
        try (EditorHost host = opened(subject)) {
            for (int offset = 0; offset <= host.length(); offset++) {
                final Hover hover = host.hover(offset);
                if (hover == null) {
                    continue;
                }
                final TextRange range = hover.range();
                if (range == null) {
                    throw new AssertionError(subject.name() + ": the hover at " + host.position(offset)
                            + " names no range");
                }
                hovers.put(range, hover.contents().value().replace("\n", " | "));
            }
            hovers.forEach((range, value) -> text.append(host.position(range.start())).append('-')
                    .append(host.position(range.end())).append(' ').append(value).append('\n'));
        }
        return text.toString();
    }

    /**
     * Renders the items offered at the caret mark of the root.
     *
     * @param subject completion case
     * @return one line {@code <label><tab><kind>} per item, with a further tab and the detail where it has one
     */
    @NotNull
    private static String completion(@NotNull final ConformanceCase subject) {
        final String marked = subject.text(subject.manifest().root());
        final int caret = marked.indexOf(CARET);
        if (caret < 0) {
            throw new AssertionError(subject.name() + ": kind 'completion' needs the mark " + CARET + " in the root");
        }
        final StringBuilder text = new StringBuilder();
        try (EditorHost host = EditorHost.open("file:///w/" + subject.manifest().root(), marked.replace(CARET, ""))) {
            for (final CompletionItem item : host.completion(caret)) {
                text.append(item.label()).append('\t').append(item.kind().name());
                if (item.detail() != null) {
                    text.append('\t').append(item.detail());
                }
                text.append('\n');
            }
        }
        return text.toString();
    }

    /**
     * Renders the actions at the caret mark of the root, then the one that repairs the whole document.
     *
     * @param subject case with a caret mark
     * @return {@code <title><tab><kind>} per action, {@code <tab>preferred} behind a preferred one, and its edits
     */
    @NotNull
    private static String actions(@NotNull final ConformanceCase subject) {
        final String marked = subject.text(subject.manifest().root());
        final int caret = marked.indexOf(CARET);
        if (caret < 0) {
            throw new AssertionError(subject.name() + ": kind 'actions' needs the mark " + CARET + " in the root");
        }
        final StringBuilder text = new StringBuilder();
        try (EditorHost host = EditorHost.open("file:///w/" + subject.manifest().root(), marked.replace(CARET, ""))) {
            final List<CodeAction> offered = new ArrayList<>(host.actions(TextRange.of(caret, caret), Set.of()));
            offered.addAll(host.actions(TextRange.of(0, host.length()), Set.of(CodeActionKind.SOURCE_FIX_ALL)));
            for (final CodeAction action : offered) {
                text.append(action.title()).append('\t').append(action.kind().value())
                        .append(action.isPreferred() ? "\tpreferred" : "").append('\n');
                host.edits(action).forEach(edit -> text.append("  ").append(edit).append('\n'));
            }
        }
        return text.toString();
    }

    /**
     * Collects what a quick-fix case offers when something stands in front of its text.
     *
     * @param root the name of the file
     * @param front the text in front
     * @param marked the text of the file with the mark of the caret
     * @return the kind with the selected words and the changed text without {@code front}, by the title of the action
     * @throws AssertionError if an action writes before a byte order mark or a line for the system, or changes a
     *                        comment in front
     */
    @NotNull
    static Map<String, String> offers(@NotNull final String root, @NotNull final String front,
                                      @NotNull final String marked) {
        final int caret = front.length() + marked.indexOf(CARET);
        final String rest = front.replaceFirst("\\A\uFEFF?(#![^\n]*\n)?", "");
        final String first = front.substring(0, front.length() - rest.length());
        final Map<String, String> offers = new TreeMap<>();
        try (EditorHost host = EditorHost.open("file:///w/" + root, front + marked.replace(CARET, ""))) {
            for (final CodeAction action : host.actions(TextRange.of(caret, caret), Set.of())) {
                final String text = host.applied(action);
                if (!text.startsWith(first) || !text.contains(rest)) {
                    throw new AssertionError(action.title() + " changes what stands in front");
                }
                // the place moves with the text, so the words there are compared
                final String kind = SELECTED.matcher(action.kind().value()).replaceFirst(place -> {
                    final int start = Integer.parseInt(place.group(1));
                    return Matcher.quoteReplacement(" of "
                            + text.substring(start, start + Integer.parseInt(place.group(2))));
                });
                offers.put(action.title(), kind + (action.isPreferred() ? " preferred" : "") + '\n'
                        // a comment right above a key belongs to it, so a new item can stand above the comment
                        + text.substring(first.length()).replaceFirst(Pattern.quote(rest), ""));
            }
        }
        return offers;
    }

    /**
     * Renders where <em>Go to definition</em> leads from every caret position.
     *
     * @param subject case and parsed manifest
     * @return one line per run of caret positions with the same targets
     */
    @NotNull
    private static String definition(@NotNull final ConformanceCase subject) {
        final StringBuilder text = new StringBuilder();
        try (EditorHost host = opened(subject)) {
            List<String> current = List.of();
            int start = 0;
            for (int offset = 0; offset <= host.length() + 1; offset++) {
                final List<String> targets = offset > host.length() ? List.of() : host.definition(offset);
                if (targets.equals(current)) {
                    continue;
                }
                if (!current.isEmpty()) {
                    text.append(host.position(start)).append('-').append(host.position(offset - 1)).append(" -> ")
                            .append(String.join(", ", current)).append('\n');
                }
                current = targets;
                start = offset;
            }
        }
        return text.toString();
    }

    /**
     * Renders the relations of every file of the case, with the case directory as the workspace of a language server.
     *
     * <p>A file below {@code unsaved/} is the text that the editor holds for the file of the same name, all the time.
     * Every other file is open only while the server is asked about it.
     *
     * @param subject case and parsed manifest
     * @return the relations of the files in lexical order
     */
    @NotNull
    private static String overrides(@NotNull final ConformanceCase subject) {
        final List<String> files = subject.files();
        final StringBuilder text = new StringBuilder();
        try (EditorServer server = EditorServer.open(subject.directory())) {
            for (final String file : files) {
                if (file.startsWith(UNSAVED)) {
                    server.show(file.substring(UNSAVED.length()), subject.text(file));
                }
            }
            for (final String file : files) {
                if (file.startsWith(UNSAVED)) {
                    continue;
                }
                final boolean unsaved = files.contains(UNSAVED + file);
                if (!unsaved) {
                    server.show(file, subject.text(file));
                }
                text.append(server.overrides(file));
                if (!unsaved) {
                    server.hide(file);
                }
            }
        }
        return text.toString();
    }

    /**
     * Renders the answer to a rename, with the case directory as the workspace of a language server and only the root
     * open.
     *
     * @param subject case and parsed manifest
     * @return the changes per file, or the refusal
     * @throws AssertionError if the root holds no mark
     */
    @NotNull
    private static String rename(@NotNull final ConformanceCase subject) {
        final String root = subject.manifest().root();
        final String marked = subject.text(root);
        final Matcher mark = NEW_NAME.matcher(marked);
        if (!mark.find()) {
            throw new AssertionError(subject.name() + ": the root holds no mark with a new name");
        }
        final String text = marked.substring(0, mark.start()) + marked.substring(mark.end());
        try (EditorServer server = EditorServer.open(subject.directory())) {
            server.show(root, text);
            return server.rename(root, text, mark.start(), mark.group(1)).render();
        }
    }

    /**
     * Renders the hints that the editor shows between the characters of the root.
     *
     * @param subject case and parsed manifest
     * @return one line per hint
     */
    @NotNull
    private static String inlay(@NotNull final ConformanceCase subject) {
        final StringBuilder text = new StringBuilder();
        try (EditorHost host = opened(subject)) {
            for (final InlayHint hint : host.hints()) {
                text.append(host.position(hint.offset())).append(' ')
                        .append(hint.kind().name().toLowerCase(Locale.ROOT)).append(" \"").append(hint.label())
                        .append("\"\n");
            }
        }
        return text.toString();
    }

    /**
     * Tells whether the editor marks a symbol inactive, by the deprecated tag or by a detail naming it inactive.
     *
     * @param symbol outline symbol
     * @return whether the symbol is shown as inactive
     */
    private static boolean markedInactive(@NotNull final DocumentSymbol symbol) {
        final String detail = symbol.detail();
        return symbol.deprecated() || (detail != null && detail.toLowerCase(Locale.ROOT).contains("inactive"));
    }

    /**
     * Opens the root of the case in an editor host.
     *
     * @param subject case and parsed manifest
     * @return open host, to be closed by the caller
     */
    @NotNull
    private static EditorHost open(@NotNull final ConformanceCase subject) {
        return EditorHost.open("file:///w/" + subject.manifest().root(), subject.text(subject.manifest().root()));
    }

    /**
     * Opens the root of the case with the first symbol set of the manifest applied, if it names one.
     *
     * @param subject case and parsed manifest
     * @return open host, to be closed by the caller
     */
    @NotNull
    private static EditorHost opened(@NotNull final ConformanceCase subject) {
        final EditorHost host = open(subject);
        try {
            final Iterator<Map<String, String>> sets = subject.manifest().editor().values().iterator();
            if (sets.hasNext()) {
                host.symbols(sets.next());
            }
            return host;
        } catch (final RuntimeException | Error failure) {
            host.close();
            throw failure;
        }
    }

    /**
     * Reads the committed expectation of a text kind.
     *
     * @param subject case
     * @param kind snapshot kind
     * @return expectation text with line feeds
     * @throws UncheckedIOException if the file cannot be read
     */
    @NotNull
    static String expectation(@NotNull final ConformanceCase subject, @NotNull final String kind) {
        final Path file = subject.directory().resolve(ConformanceLayout.EXPECTED_PREFIX + kind);
        try {
            return Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + subject.name() + '/' + file.getFileName(), exception);
        }
    }

    /**
     * A deviation of the implementation that a committed expectation states against.
     *
     * @param description what the implementation does wrongly
     * @param recorded the exact output the implementation gives while the deviation exists
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Deviation(@NotNull String description, @NotNull String recorded) {

        /**
         * Rejects absent components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Deviation {
            Objects.requireNonNull(description, "description");
            Objects.requireNonNull(recorded, "recorded");
        }
    }

    /**
     * One outline symbol waiting to be rendered at its depth.
     *
     * @param symbol symbol
     * @param depth nesting depth, zero for a top-level symbol
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Pending(@NotNull DocumentSymbol symbol, int depth) {
    }
}
