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


package de.splatgames.aether.xini.cli.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.read.XiniEntry;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.cli.diagnostic.XiniCliCodes;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.PathSegment;
import de.splatgames.aether.xini.syntax.LevelDetection;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import de.splatgames.aether.xini.syntax.view.directive.DirectiveView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.directive.XiniDirectiveView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Rewrites the text of an INI file into XINI-level text with the same model.
 *
 * <p>The input is read twice at INI level under the chosen profile: through the facade, which yields the model and its
 * diagnostics, and through the syntax tree, which locates section headers and entries by line. The rewrite then goes
 * line by line. A marker {@code #xini 1} is inserted at line 1, or at line 2 behind a {@code #!} line. A section header
 * is spelled from the model's section name, quoted where the name is not an identifier. An entry is kept only where
 * the model's winning origin lies; it is written as {@code key = value} with the key spelled like a path segment and
 * the value bare, single-quoted or double-quoted with escapes, whichever reads back as the same string. Every entry
 * line the model does not use becomes a {@code ;} comment, and a comment line whose {@code #} is followed by text gets
 * a leading {@code ;} so it cannot read as a directive. A {@code []} header, which re-enters the root at INI level and
 * is an error at XINI level, becomes a comment and its winning entries move to the end of the root area.
 *
 * <p>Before a text is returned it is checked: it must load at XINI level without errors, hold no directive but the
 * marker and no computed value, and have the same section paths and the same entry paths with equal string views as
 * the input. A value that reads back differently is quoted and the check runs once more; any remaining difference
 * refuses the migration with {@link XiniCliCodes#MIGRATION_MISMATCH}. The class performs no I/O.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Migration {

    /**
     * Name of the in-memory source both loads read.
     */
    @NotNull
    private static final String NAME = "migrate.ini";

    /**
     * Marker line written in front of the migrated text, without its line ending.
     */
    @NotNull
    private static final String MARKER = "#xini 1";

    /**
     * Prevents construction of the static rewriter.
     */
    private Migration() {
        throw new AssertionError("no instances");
    }

    /**
     * Result of a migration: the XINI-level text or the reason it was refused.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface Migrated permits Text, Refused {
    }

    /**
     * A migrated text, without byte-order mark.
     *
     * @param xini the XINI-level text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Text(@NotNull String xini) implements Migrated {

        /**
         * Validates the text.
         *
         * @throws NullPointerException if {@code xini} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Text {
            Objects.requireNonNull(xini, "xini");
        }
    }

    /**
     * A refused migration.
     *
     * @param code   {@link XiniCliCodes#ALREADY_XINI}, {@link XiniCliCodes#NOT_INI} or
     *               {@link XiniCliCodes#MIGRATION_MISMATCH}
     * @param causes the INI-level diagnostics behind {@link XiniCliCodes#NOT_INI}, else empty
     * @param path   the path at which the migrated model differs, else empty
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Refused(@NotNull XiniCliCodes code, @NotNull List<XiniDiagnostic> causes, @NotNull String path)
            implements Migrated {

        /**
         * Validates and copies the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Refused {
            Objects.requireNonNull(code, "code");
            causes = List.copyOf(causes);
            Objects.requireNonNull(path, "path");
        }
    }

    /**
     * Migrates the text of an INI file.
     *
     * <p>A first line that is spelled like a marker but gives no version, such as {@code #xini rocks}, is a comment at
     * INI level. It gets a blank behind its {@code #}, because behind the new marker it would be a misplaced one.
     *
     * @param text         the decoded text, without byte-order mark
     * @param profile      the profile the INI file was written for
     * @param cancellation the cooperative cancellation signal
     * @return the XINI-level text, or the refusal
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if the migration is cancelled
     */
    @NotNull
    static Migrated migrate(@NotNull final String text,
                            @NotNull final XiniProfile profile,
                            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(cancellation, "cancellation");
        // without a name only the marker can select XINI level
        final LevelDetection claim = XiniLanguage.detectLevel(SourceText.of(NAME, text), null, null);
        if (claim.level() == XiniLevel.XINI) {
            return new Refused(XiniCliCodes.ALREADY_XINI, List.of(), "");
        }
        final String input = claim.marker() == LevelDetection.MarkerState.NONE
                ? text
                : text.substring(0, claim.markerStart() + 1) + ' ' + text.substring(claim.markerStart() + 1);
        final SourceText source = SourceText.of(NAME, input);
        final XiniLoadResult ini = Xini.loader().level(XiniLevel.INI).profile(profile).scripts(ScriptMode.DENY)
                .tryLoad(XiniSource.text(NAME, input));
        if (ini.hasErrors()) {
            return new Refused(XiniCliCodes.NOT_INI, ini.diagnostics(), "");
        }
        final XiniParse parse = XiniLanguage.ini(XiniParseOptions.defaults().withProfile(profile))
                .parse(SourceMap.create().addRoot(source), cancellation);
        if (parse.hasErrors()) {
            return new Refused(XiniCliCodes.NOT_INI, ini.diagnostics(), "");
        }
        final Model expected = Model.of(ini.config(), cancellation);
        final Rewrite rewrite = new Rewrite(source, profile, new FileView(parse.tree().root()), ini.config(),
                cancellation);
        String result = rewrite.text(Set.of());
        Difference difference = check(result, expected, cancellation);
        if (difference != null && !difference.quotable().isEmpty()) {
            result = rewrite.text(difference.quotable());
            difference = check(result, expected, cancellation);
        }
        if (difference != null) {
            return new Refused(XiniCliCodes.MIGRATION_MISMATCH, List.of(), difference.path());
        }
        return new Text(result);
    }

    /**
     * Checks a migrated text against the model of its input.
     *
     * @param text         the migrated text
     * @param expected     the model of the input
     * @param cancellation the cooperative cancellation signal
     * @return the first difference, or {@code null} when the text keeps the model
     */
    @Nullable
    private static Difference check(@NotNull final String text,
                                    @NotNull final Model expected,
                                    @NotNull final Cancellation cancellation) {
        final XiniLoadResult loaded = Xini.loader().scripts(ScriptMode.DENY).tryLoad(XiniSource.text(NAME, text));
        for (final XiniDiagnostic diagnostic : loaded.diagnostics()) {
            if (diagnostic.severity() == XiniDiagnostic.Severity.ERROR
                    || diagnostic.severity() == XiniDiagnostic.Severity.BUG) {
                return new Difference("line " + diagnostic.line(), Set.of());
            }
        }
        final String directive = directive(text, cancellation);
        if (directive != null) {
            return new Difference(directive, Set.of());
        }
        final Model actual = Model.of(loaded.config(), cancellation);
        for (final String section : expected.sections()) {
            if (!actual.sections().contains(section)) {
                return new Difference(section, Set.of());
            }
        }
        for (final String section : actual.sections()) {
            if (!expected.sections().contains(section)) {
                return new Difference(section, Set.of());
            }
        }
        final Set<String> quotable = new LinkedHashSet<>();
        String first = null;
        for (final Map.Entry<String, String> entry : expected.entries().entrySet()) {
            cancellation.checkCancelled();
            if (!actual.entries().containsKey(entry.getKey())) {
                return new Difference(entry.getKey(), Set.of());
            }
            if (!Objects.equals(actual.entries().get(entry.getKey()), entry.getValue())) {
                quotable.add(entry.getKey());
                first = first == null ? entry.getKey() : first;
            }
        }
        for (final String path : actual.entries().keySet()) {
            if (!expected.entries().containsKey(path)) {
                return new Difference(path, Set.of());
            }
        }
        return first == null ? null : new Difference(first, quotable);
    }

    /**
     * Finds a construct other than the marker that would make the migrated text run or include something.
     *
     * @param text         the migrated text
     * @param cancellation the cooperative cancellation signal
     * @return a description of the first such construct, or {@code null} when there is none
     */
    @Nullable
    private static String directive(@NotNull final String text, @NotNull final Cancellation cancellation) {
        final XiniParse parse = XiniLanguage.xini(XiniParseOptions.defaults())
                .parse(SourceMap.create().addRoot(SourceText.of(NAME, text)), cancellation);
        final FileView file = new FileView(parse.tree().root());
        for (final DirectiveView directive : file.header().directives()) {
            if (!(directive instanceof XiniDirectiveView)) {
                return "a directive";
            }
        }
        if (!file.header().conditionalGroups().isEmpty()) {
            return "a directive";
        }
        final List<SectionView> sections = new ArrayList<>(file.sections());
        final SectionView root = file.rootSection();
        if (root != null) {
            sections.add(root);
        }
        for (final SectionView section : sections) {
            cancellation.checkCancelled();
            if (!section.directives().isEmpty() || !section.conditionalGroups().isEmpty()
                    || !section.scriptBlocks().isEmpty() || !section.functions().isEmpty()
                    || !section.checks().isEmpty() || !section.unitDeclarations().isEmpty()) {
                return "a directive";
            }
        }
        return null;
    }

    /**
     * Where a migrated text differs from its input.
     *
     * @param path     the first differing path, or a description of the defect
     * @param quotable entry paths whose values read back differently and may be quoted
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Difference(@NotNull String path, @NotNull Set<String> quotable) {
    }

    /**
     * The section paths and entry string views of a loaded configuration.
     *
     * @param sections section paths in first-appearance order
     * @param entries  entry paths with their string views, in listing order; a computed entry maps to {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Model(@NotNull Set<String> sections, @NotNull Map<String, String> entries) {

        /**
         * Collects the model of a configuration.
         *
         * @param root         the configuration
         * @param cancellation the cooperative cancellation signal
         * @return its section paths and entry string views
         */
        @NotNull
        static Model of(@NotNull final XiniSection root, @NotNull final Cancellation cancellation) {
            final Set<String> sections = new LinkedHashSet<>();
            final Deque<XiniSection> pending = new ArrayDeque<>(root.sections());
            while (!pending.isEmpty()) {
                cancellation.checkCancelled();
                final XiniSection section = pending.removeFirst();
                sections.add(section.path().toString());
                pending.addAll(section.sections());
            }
            final Map<String, String> entries = new LinkedHashMap<>();
            for (final XiniEntry entry : root.entries()) {
                cancellation.checkCancelled();
                String value;
                try {
                    value = entry.isComputed() ? null : entry.value().text();
                } catch (final XiniException _) {
                    value = null;
                }
                entries.put(entry.path().toString(), value);
            }
            return new Model(sections, entries);
        }
    }

    /**
     * The line-by-line rewrite of one input.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Rewrite {

        /**
         * Line holds nothing the tree knows: a comment, a blank line or the continuation of nothing.
         */
        private static final byte OTHER = 0;

        /**
         * Line holds a section header.
         */
        private static final byte HEADER = 1;

        /**
         * Line starts an entry.
         */
        private static final byte ENTRY = 2;

        /**
         * Line continues the entry started on an earlier line.
         */
        private static final byte CONTINUED = 3;

        /**
         * The input text.
         */
        @NotNull
        private final SourceText source;

        /**
         * The line structure of the input.
         */
        @NotNull
        private final LineMap lines;

        /**
         * The profile the input was read under.
         */
        @NotNull
        private final XiniProfile profile;

        /**
         * What each line holds.
         */
        private final byte @NotNull [] kinds;

        /**
         * The section header per header line.
         */
        @NotNull
        private final Map<Integer, SectionView> headers = new HashMap<>();

        /**
         * The last line per entry start line.
         */
        @NotNull
        private final Map<Integer, Integer> ends = new HashMap<>();

        /**
         * The winning model entry per one-based line of its origin.
         */
        @NotNull
        private final Map<Integer, XiniEntry> winners = new HashMap<>();

        /**
         * The model's section name per section identity of the profile.
         */
        @NotNull
        private final Map<String, String> sectionNames = new HashMap<>();

        /**
         * The dominant line ending of the input.
         */
        @NotNull
        private final String ending;

        /**
         * The cooperative cancellation signal.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Classifies the lines of an input.
         *
         * @param source       the input text
         * @param profile      the profile it was read under
         * @param file         its INI-level syntax tree
         * @param model        its INI-level model
         * @param cancellation the cooperative cancellation signal
         */
        Rewrite(@NotNull final SourceText source,
                @NotNull final XiniProfile profile,
                @NotNull final FileView file,
                @NotNull final XiniSection model,
                @NotNull final Cancellation cancellation) {
            this.source = source;
            this.lines = source.lines();
            this.profile = profile;
            this.cancellation = cancellation;
            this.kinds = new byte[this.lines.lineCount()];
            this.ending = dominantEnding(this.lines, source);
            final SectionView root = file.rootSection();
            if (root != null) {
                this.entries(root);
            }
            for (final SectionView section : file.sections()) {
                cancellation.checkCancelled();
                final int line = this.lines.lineOf(section.syntax().range().start());
                this.kinds[line] = HEADER;
                this.headers.put(line, section);
                this.entries(section);
            }
            for (final XiniEntry entry : model.entries()) {
                cancellation.checkCancelled();
                this.winners.put(entry.origin().line(), entry);
            }
            final Deque<XiniSection> pending = new ArrayDeque<>(model.sections());
            while (!pending.isEmpty()) {
                cancellation.checkCancelled();
                final XiniSection section = pending.removeFirst();
                this.sectionNames.putIfAbsent(profile.sectionIdentity(section.name()), section.name());
                pending.addAll(section.sections());
            }
        }

        /**
         * Marks the lines of a section's entries.
         *
         * @param section the section
         */
        private void entries(@NotNull final SectionView section) {
            for (final EntryView entry : section.entries()) {
                this.cancellation.checkCancelled();
                final TextRange range = entry.syntax().range();
                final int first = this.lines.lineOf(range.start());
                final int last = this.lines.lineOf(Math.max(range.start(), range.end() - 1));
                this.kinds[first] = ENTRY;
                for (int line = first + 1; line <= last; line++) {
                    this.kinds[line] = CONTINUED;
                }
                this.ends.put(first, last);
            }
        }

        /**
         * Writes the migrated text.
         *
         * @param quoted entry paths whose values are always quoted
         * @return the migrated text
         */
        @NotNull
        String text(@NotNull final Set<String> quoted) {
            final StringBuilder head = new StringBuilder();
            final StringBuilder root = new StringBuilder();
            final StringBuilder moved = new StringBuilder();
            final StringBuilder rest = new StringBuilder();
            int line = 0;
            if (this.kinds[0] == OTHER && this.content(0).startsWith("#!")
                    && !this.content(0).startsWith("#![")) {
                head.append(Values.commentText(this.content(0)))
                        .append(this.terminator(0).isEmpty() ? this.ending : this.terminator(0));
                line = 1;
            }
            head.append(MARKER).append(this.ending);
            boolean sections = false;
            boolean reentered = false;
            while (line < this.kinds.length) {
                this.cancellation.checkCancelled();
                final StringBuilder target = sections ? rest : root;
                switch (this.kinds[line]) {
                    case HEADER -> {
                        sections = true;
                        final SectionView header = this.headers.get(line);
                        final String name = header == null ? null : header.name();
                        reentered = name == null || name.isEmpty();
                        if (reentered) {
                            rest.append(';').append(Values.commentText(this.content(line)))
                                    .append(this.terminator(line));
                        } else {
                            final String known = this.sectionNames.get(this.profile.sectionIdentity(name));
                            rest.append('[').append(PathSegment.of(known == null ? name : known))
                                    .append(']').append(this.terminator(line));
                        }
                        line++;
                    }
                    case ENTRY -> {
                        final int last = this.ends.getOrDefault(line, line);
                        final XiniEntry winner = this.winners.get(line + 1);
                        if (winner == null) {
                            for (int commented = line; commented <= last; commented++) {
                                target.append(';').append(Values.commentText(this.content(commented)))
                                        .append(this.terminator(commented));
                            }
                        } else {
                            final StringBuilder entryTarget = reentered ? moved : target;
                            final String value = winner.value().text();
                            entryTarget.append(PathSegment.of(winner.key())).append(" =");
                            if (!value.isEmpty()) {
                                entryTarget.append(' ').append(Values.spell(value,
                                        quoted.contains(winner.path().toString())));
                            }
                            entryTarget.append(reentered ? this.ending : this.terminator(line));
                            for (int inner = line + 1; inner <= last; inner++) {
                                if (this.isComment(inner)) {
                                    target.append(this.comment(inner)).append(this.terminator(inner));
                                }
                            }
                        }
                        line = last + 1;
                    }
                    default -> {
                        target.append(this.comment(line)).append(this.terminator(line));
                        line++;
                    }
                }
            }
            return head.append(root).append(moved).append(rest).toString();
        }

        /**
         * Tells whether a line inside an entry is a whole-line comment of the profile.
         *
         * @param line the zero-based line
         * @return whether the line, without its leading blanks, starts with a comment character
         */
        private boolean isComment(final int line) {
            final String stripped = stripLeading(this.content(line));
            return !stripped.isEmpty()
                    && this.profile.lexicalRules().commentStarters().indexOf(stripped.charAt(0)) >= 0;
        }

        /**
         * Returns a line that is kept, with the characters a XINI comment does not allow escaped.
         *
         * <p>A blank line, a {@code ;} comment and a {@code #} comment followed by a blank stay as written. Every other
         * line - a {@code #} followed by text, which XINI reads as a directive, or a line the profile ignores, such as
         * an end-of-file mark - gets {@code ;} in front.
         *
         * @param line the zero-based line
         * @return the line content as written
         */
        @NotNull
        private String comment(final int line) {
            final String content = Values.commentText(this.content(line));
            final String stripped = stripLeading(content);
            if (stripped.isEmpty() || stripped.charAt(0) == ';') {
                return content;
            }
            if (stripped.charAt(0) == '#' && (stripped.length() == 1 || stripped.charAt(1) == ' '
                    || stripped.charAt(1) == '\t')) {
                return content;
            }
            return ";" + content;
        }

        /**
         * Returns the content of a line without its terminator.
         *
         * @param line the zero-based line
         * @return the content
         */
        @NotNull
        private String content(final int line) {
            return this.source.slice(this.lines.lineStart(line), this.lines.lineContentEnd(line));
        }

        /**
         * Returns the terminator of a line.
         *
         * @param line the zero-based line
         * @return LF, CRLF, CR or the empty string for the final line
         */
        @NotNull
        private String terminator(final int line) {
            return this.source.slice(this.lines.lineContentEnd(line), this.lines.lineEnd(line));
        }

        /**
         * Removes leading spaces and tabs.
         *
         * @param text the text
         * @return the text without its leading blanks
         */
        @NotNull
        private static String stripLeading(@NotNull final String text) {
            int start = 0;
            while (start < text.length() && (text.charAt(start) == ' ' || text.charAt(start) == '\t')) {
                start++;
            }
            return text.substring(start);
        }

        /**
         * Finds the most frequent line terminator.
         *
         * @param lines  the line structure
         * @param source the text
         * @return LF, CRLF or CR; LF on a tie with LF and when the text has no terminator
         */
        @NotNull
        private static String dominantEnding(@NotNull final LineMap lines, @NotNull final SourceText source) {
            int lf = 0;
            int crlf = 0;
            int cr = 0;
            for (int line = 0; line < lines.lineCount(); line++) {
                final int length = lines.terminatorLength(line);
                if (length == 2) {
                    crlf++;
                } else if (length == 1) {
                    if (source.charAt(lines.lineContentEnd(line)) == '\n') {
                        lf++;
                    } else {
                        cr++;
                    }
                }
            }
            if (crlf > lf && crlf >= cr) {
                return "\r\n";
            }
            return cr > lf && cr > crlf ? "\r" : "\n";
        }
    }
}
