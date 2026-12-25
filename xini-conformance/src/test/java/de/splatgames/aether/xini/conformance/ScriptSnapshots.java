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
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.type.KeyFacts;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Produces the four snapshot kinds of the static script groups: {@code tokens}, {@code tree}, {@code diagnostics}
 * and {@code types}.
 *
 * <p>No snapshot prints a value. {@code types} names the type and the form of each key, {@code diagnostics} the
 * severity, code and position of each row, and {@code tokens} and {@code tree} print source text only, which is the
 * input of the case itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptSnapshots {

    /**
     * Snapshot kind of the token stream.
     */
    static final String TOKENS = "tokens";

    /**
     * Snapshot kind of the lossless tree with its parse diagnostics.
     */
    static final String TREE = "tree";

    /**
     * Snapshot kind of the model and script diagnostics.
     */
    static final String DIAGNOSTICS = "diagnostics";

    /**
     * Snapshot kind of the static key types.
     */
    static final String TYPES = "types";

    /**
     * Name of the source unit that token and tree snapshots read.
     */
    private static final String UNIT_NAME = "input.xini";

    /**
     * The truth type as a script message writes it, as a whole word.
     */
    private static final Pattern SCRIPT_TRUTH = Pattern.compile("\\bbool\\b");

    /**
     * Prevents instantiation of the snapshot utility.
     */
    private ScriptSnapshots() {
    }

    /**
     * Returns the XINI-level parse options with structured script regions.
     *
     * @param profile INI loader profile
     * @return parse options
     */
    @NotNull
    static XiniParseOptions structured(@NotNull final XiniProfile profile) {
        return XiniParseOptions.defaults().withProfile(profile).withScriptStructure(ScriptStructure.STRUCTURED);
    }

    /**
     * Lists the XINI-level tokens of one input.
     *
     * @param input complete file text
     * @return one line per token
     * @throws NullPointerException if {@code input} is {@code null}
     */
    @NotNull
    static String tokens(@NotNull final String input) {
        return tokens(XiniLevel.XINI, XiniProfile.INI_1, input);
    }

    /**
     * Lists the tokens of one input as the lexer of a level produces them.
     *
     * <p>Each line holds the token kind, the one-based {@code line:column} of its start in code points, and its
     * escaped text in double quotes. Trivia is listed as well, so the lines spell the complete input. Lexing knows no
     * unit declarations and no includes.
     *
     * @param level language level whose lexer runs
     * @param profile INI loader profile, used at INI level
     * @param input complete file text
     * @return one line per token
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static String tokens(@NotNull final XiniLevel level,
                         @NotNull final XiniProfile profile,
                         @NotNull final String input) {
        Objects.requireNonNull(profile, "profile");
        final XiniLexer lexer = Objects.requireNonNull(level, "level") == XiniLevel.XINI
                ? XiniLexer.xini() : XiniLexer.ini(profile);
        final TokenBuffer tokens = Tokenizer.tokenize(
                SourceUnit.standalone(SourceText.of(UNIT_NAME, Objects.requireNonNull(input, "input"))),
                XiniKind.VOCABULARY,
                lexer.lexer(),
                LexOptions.defaults().withInitialModes(lexer.initialModes()));
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < tokens.size(); index++) {
            final int start = tokens.start(index);
            result.append(tokens.kind(index).name()).append(' ')
                    .append(tokens.source().lines().lineOf(start) + 1).append(':')
                    .append(tokens.source().lines().column(start, ColumnUnit.CODE_POINT) + 1)
                    .append(" \"").append(CoreSnapshots.escape(tokens.text(index))).append("\"\n");
        }
        return result.toString();
    }

    /**
     * Dumps the XINI-level tree of one input with structured script regions.
     *
     * @param input complete file text
     * @return lossless tree followed by its parse diagnostics
     * @throws NullPointerException if {@code input} is {@code null}
     */
    @NotNull
    static String tree(@NotNull final String input) {
        return tree(XiniLevel.XINI, XiniProfile.INI_1, input);
    }

    /**
     * Dumps the tree of one input at a level, with structured script regions at XINI level.
     *
     * @param level language level whose parser runs
     * @param profile INI loader profile
     * @param input complete file text
     * @return lossless tree followed by its parse diagnostics
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static String tree(@NotNull final XiniLevel level,
                       @NotNull final XiniProfile profile,
                       @NotNull final String input) {
        final XiniParseOptions options = structured(profile);
        return Objects.requireNonNull(level, "level") == XiniLevel.XINI
                ? XiniSyntax.tree(options, input) : IniSyntax.tree(options, input);
    }

    /**
     * Renders the diagnostics of a load as the human renderer prints them, or as summaries for a secret.
     *
     * <p>The diagnostics are those of {@link #diagnostics(ScriptLoad)}, the model check's and the script check's, in
     * query order; the snapshot proves message text and labels, such as the type spelling a message prints.
     *
     * @param load completed load
     * @return rendered diagnostics
     * @throws NullPointerException if {@code load} is {@code null}
     */
    @NotNull
    static String rendered(@NotNull final ScriptLoad load) {
        return RenderedView.render(load.graph(), load.diagnostics());
    }

    /**
     * Lists the diagnostics of a load as sorted rows.
     *
     * <p>A row is {@code severity code line:column} for a load of one file and {@code severity code
     * file:line:column} for a load of several; columns count code points. A diagnostic without a position prints
     * {@code -}, and one without a code, an internal error of the implementation, prints {@code internal} as its code
     * instead of failing the snapshot. Rows are sorted by file, line, column, code and severity.
     *
     * @param load completed load
     * @return diagnostics snapshot
     * @throws NullPointerException if {@code load} is {@code null}
     */
    @NotNull
    static String diagnostics(@NotNull final ScriptLoad load) {
        final boolean named = load.graph().documents().size() > 1;
        final List<Row> rows = new ArrayList<>();
        for (final Diagnostic diagnostic : load.diagnostics()) {
            final Span span = diagnostic.anchorSpan();
            if (span == null) {
                rows.add(new Row("", -1, -1, codeOf(diagnostic), diagnostic.severity()));
            } else {
                final SourceText text = load.graph().sources().unit(span.unit()).text();
                rows.add(new Row(text.name(), text.lines().lineOf(span.start()) + 1,
                        text.lines().column(span.start(), ColumnUnit.CODE_POINT) + 1,
                        codeOf(diagnostic), diagnostic.severity()));
            }
        }
        rows.sort(Comparator.comparing(Row::name)
                .thenComparingInt(Row::line)
                .thenComparingInt(Row::column)
                .thenComparing(Row::code)
                .thenComparing(row -> row.severity().name()));
        final StringBuilder result = new StringBuilder();
        for (final Row row : rows) {
            result.append(row.severity().name().toLowerCase(Locale.ROOT)).append(' ').append(row.code()).append(' ');
            if (row.line() < 0) {
                result.append('-');
            } else {
                if (named) {
                    result.append(row.name()).append(':');
                }
                result.append(row.line()).append(':').append(row.column());
            }
            result.append('\n');
        }
        return result.toString();
    }

    /**
     * Returns the code identifier a diagnostics row prints.
     *
     * @param diagnostic reported diagnostic
     * @return code identifier, or {@code internal} for a diagnostic without a code
     */
    @NotNull
    static String codeOf(@NotNull final Diagnostic diagnostic) {
        return diagnostic.code() == null ? "internal" : diagnostic.code().id();
    }

    /**
     * Lists the static type of every key of the resolved snapshot in snapshot order.
     *
     * <p>A line is {@code path = type form} followed by {@code declared}, {@code secret} and {@code runs} where the
     * facts say so. The type is the spelling of key types, in which the truth type is {@code boolean} where a script
     * message writes {@code bool}, and the form one of {@code data}, {@code computed},
     * {@code function} and {@code mut-function}. {@code runs} is printed for a key with a script only, since plain
     * data always counts as running; a computed key without it belongs to a file whose scripts do not run. No value
     * is read into the snapshot.
     *
     * @param load completed load
     * @return types snapshot
     * @throws NullPointerException if {@code load} is {@code null}
     */
    @NotNull
    static String types(@NotNull final ScriptLoad load) {
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final StringBuilder result = new StringBuilder();
        for (final ResolvedEntry entry : snapshot.entries()) {
            final KeyFacts facts = load.evaluator().get(
                    XiniScriptQueries.KEY_TYPE, new KeyRef(load.key(), entry.path()));
            result.append(CoreSnapshots.escape(entry.path().toString())).append(" = ")
                    .append(SCRIPT_TRUTH.matcher(facts.type().name()).replaceAll("boolean")).append(' ')
                    .append(facts.form().name().toLowerCase(Locale.ROOT).replace('_', '-'));
            if (facts.declared()) {
                result.append(" declared");
            }
            if (facts.secret()) {
                result.append(" secret");
            }
            if (facts.runs() && facts.form() != KeyFacts.Form.DATA) {
                result.append(" runs");
            }
            result.append('\n');
        }
        return result.toString();
    }

    /**
     * Reports whether a load has an error diagnostic.
     *
     * @param load completed load
     * @return whether a model or script diagnostic is an error
     * @throws NullPointerException if {@code load} is {@code null}
     */
    static boolean hasErrors(@NotNull final ScriptLoad load) {
        return load.diagnostics().stream().anyMatch(diagnostic -> diagnostic.severity() == Severity.ERROR);
    }

    /**
     * Sortable facts of one diagnostic.
     *
     * @param name source name, or empty when locationless
     * @param line one-based line, or {@code -1}
     * @param column one-based column, or {@code -1}
     * @param code diagnostic identifier
     * @param severity diagnostic severity
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Row(@NotNull String name, int line, int column, @NotNull String code,
                       @NotNull Severity severity) {
    }
}
