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
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.CheckedScript;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.KeyFacts;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;

/**
 * Renders the {@code shared} kind of {@code core/shared-literals}: one literal per input line, read once by the value
 * classifier as a configuration value and once by the script checker as the body of a computed key.
 *
 * <p>Each line of the snapshot reads {@code literal | <kind> <type> <value> [codes] | <tokens> <type> <value> [codes]}.
 * The left side is the value classifier: the snapshot kind of {@link CoreSnapshots}, the value type and the typed
 * carrier of {@code v = literal}. The right side is the script: the token kinds of the region of
 * {@code v = ${ literal }}, the checked type of the key and the value the checker folded into the literal, or
 * {@code error} and the codes when the script rejects it. Codes are those of warnings and errors, distinct and sorted.
 *
 * <p>The snapshot is also the differential check. A literal that the value classifier reads as text must be rejected
 * by the script; any other literal must be accepted with the same type, the same value and the same codes. A
 * disagreement throws, so it can never be committed as an expectation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SharedLiterals {

    /**
     * Name of the snapshot kind in a corpus file name.
     */
    static final String SHARED = "shared";

    /**
     * Upper bound of input lines read from one case.
     */
    private static final int MAX_LINES = 10_000;

    /**
     * Key that holds the literal in both loads.
     */
    private static final XiniPath KEY = XiniPath.parse("v");

    /**
     * Prevents instantiation of the snapshot utility.
     */
    private SharedLiterals() {
    }

    /**
     * Renders both readings of every literal of the input and checks that they agree.
     *
     * @param input one literal per line; blank lines are skipped
     * @return one snapshot line per literal
     * @throws NullPointerException if {@code input} is {@code null}
     * @throws AssertionError if the two layers disagree on a literal
     * @throws IllegalArgumentException if the input has more than 10,000 lines
     */
    @NotNull
    static String snapshot(@NotNull final String input) {
        final StringBuilder result = new StringBuilder();
        for (final String literal : literals(input)) {
            final Side config = config(literal);
            final Side script = script(literal);
            agree(literal, config, script);
            result.append(literal).append(" | ").append(config.render()).append(" | ")
                    .append(script.render()).append('\n');
        }
        return result.toString();
    }

    /**
     * Reports whether the script rejects any literal of the input; that is the error mark of a shared case.
     *
     * @param input one literal per line
     * @return whether a script reading has an error
     * @throws NullPointerException if {@code input} is {@code null}
     * @throws IllegalArgumentException if the input has more than 10,000 lines
     */
    static boolean hasErrors(@NotNull final String input) {
        for (final String literal : literals(input)) {
            if (script(literal).rejected()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Splits the input into its non-blank lines, without the line terminators.
     *
     * @param input case input
     * @return the literals in input order
     * @throws IllegalArgumentException if the input has more than 10,000 lines
     */
    @NotNull
    private static List<String> literals(@NotNull final String input) {
        final String[] lines = Objects.requireNonNull(input, "input").split("\r\n|\r|\n", -1);
        if (lines.length > MAX_LINES) {
            throw new IllegalArgumentException("a shared case holds at most " + MAX_LINES + " lines");
        }
        final List<String> result = new ArrayList<>();
        for (final String line : lines) {
            if (!line.isBlank()) {
                result.add(line.strip());
            }
        }
        return result;
    }

    /**
     * Reads a literal as the value of an undeclared configuration key.
     *
     * @param literal literal text
     * @return the reading of the value classifier
     * @throws AssertionError if the key has no value
     */
    @NotNull
    private static Side config(@NotNull final String literal) {
        final XiniLoad load = XiniModel.load("#xini 1\nv = " + literal + "\n");
        final ResolvedEntry entry = load.snapshot().entries().getFirst();
        final XiniValue value = entry.value();
        if (value == null) {
            throw new AssertionError(literal + ": the configuration key has no value");
        }
        final TreeSet<String> codes = codes(load.diagnostics().all());
        return new Side(CoreSnapshots.snapshotKind(value), value.type().name(), carrier(value), codes,
                hasError(load.diagnostics().all()));
    }

    /**
     * Reads a literal as the body of a computed key in a file that allows scripts.
     *
     * @param literal literal text
     * @return the reading of the script checker
     */
    @NotNull
    private static Side script(@NotNull final String literal) {
        final String text = "#xini 1\n#scripts allow\nv = ${ " + literal + " }\n";
        final ScriptLoad load = ScriptLoad.single(text);
        final List<Diagnostic> diagnostics = load.diagnostics();
        final KeyFacts facts = load.evaluator().get(XiniScriptQueries.KEY_TYPE, new KeyRef(load.key(), KEY));
        final CheckedScript checked = load.evaluator().get(XiniScriptQueries.CHECKED_KEY,
                new KeyDefinition(new FileKey(load.key(), facts.file()), KEY));
        final HirExpr tail = checked.body().body().tail();
        final String value = tail instanceof final HirExpr.Literal folded ? carrier(folded.value()) : "-";
        return new Side(tokens(text), typeName(facts.type()), value, codes(diagnostics), hasError(diagnostics));
    }

    /**
     * Names a checked type by the key type it stands for, so that both layers are compared by type identity. A script
     * writes the truth type {@code bool} where the key type is {@code boolean}.
     *
     * @param type checked type of the script
     * @return name of the equal key type, or the script spelling for a type that no key type expresses
     */
    @NotNull
    private static String typeName(@NotNull final CheckType type) {
        final XiniType key = type.toKeyType();
        return key == null ? type.name() : key.name();
    }

    /**
     * Lists the kinds of the tokens between the region delimiters, trivia left out.
     *
     * @param text script input with one region
     * @return the token kinds joined by spaces
     */
    @NotNull
    private static String tokens(@NotNull final String text) {
        final XiniLexer lexer = XiniLexer.xini();
        final TokenBuffer tokens = Tokenizer.tokenize(
                SourceUnit.standalone(SourceText.of(ScriptLoad.CORPUS_FILE, text)),
                XiniKind.VOCABULARY,
                lexer.lexer(),
                LexOptions.defaults().withInitialModes(lexer.initialModes()));
        final List<String> kinds = new ArrayList<>();
        boolean inside = false;
        for (int index = 0; index < tokens.size(); index++) {
            final String kind = tokens.kind(index).name();
            if (kind.equals("SCRIPT_OPEN")) {
                inside = true;
            } else if (kind.equals("SCRIPT_CLOSE")) {
                inside = false;
            } else if (inside && !kind.equals("WHITESPACE")) {
                kinds.add(kind);
            }
        }
        return kinds.isEmpty() ? "-" : String.join(" ", kinds);
    }

    /**
     * Renders the carrier of a value; text is quoted so that two strings compare by content.
     *
     * @param value value of either layer
     * @return carrier spelling
     */
    @NotNull
    private static String carrier(@NotNull final XiniValue value) {
        if (value instanceof XiniValue.Text) {
            return '"' + CoreSnapshots.escape(value.text()) + '"';
        }
        return CoreSnapshots.typed(value);
    }

    /**
     * Collects the codes of the warnings and errors.
     *
     * @param diagnostics diagnostics of one load
     * @return distinct sorted codes
     */
    @NotNull
    private static TreeSet<String> codes(@NotNull final List<Diagnostic> diagnostics) {
        final TreeSet<String> result = new TreeSet<>();
        for (final Diagnostic diagnostic : diagnostics) {
            if (diagnostic.severity().isAtLeast(Severity.WARNING)) {
                result.add(diagnostic.code() == null ? "internal" : diagnostic.code().id());
            }
        }
        return result;
    }

    /**
     * Reports whether a list holds an error.
     *
     * @param diagnostics diagnostics of one load
     * @return whether one has the severity error
     */
    private static boolean hasError(@NotNull final List<Diagnostic> diagnostics) {
        return diagnostics.stream().anyMatch(diagnostic -> diagnostic.severity() == Severity.ERROR);
    }

    /**
     * Fails where the two readings of a literal disagree.
     *
     * @param literal literal text
     * @param config reading of the value classifier
     * @param script reading of the script checker
     * @throws AssertionError if they disagree
     */
    private static void agree(@NotNull final String literal, @NotNull final Side config, @NotNull final Side script) {
        final boolean literalForm = !config.kind().equals("text") && !config.rejected();
        if (!literalForm) {
            if (!script.rejected()) {
                throw new AssertionError(literal + ": the value classifier reads text and the script accepts it as "
                        + script.type());
            }
            return;
        }
        if (script.rejected()) {
            throw new AssertionError(literal + ": the value classifier reads a " + config.kind()
                    + " and the script rejects it with " + script.codes());
        }
        if (!config.type().equals(script.type()) || !config.value().equals(script.value())
                || !config.codes().equals(script.codes())) {
            throw new AssertionError(literal + ": the layers disagree: " + config.render() + " against "
                    + script.render());
        }
    }

    /**
     * One reading of a literal.
     *
     * @param kind snapshot kind of the value classifier, or the token kinds of the script
     * @param type type name
     * @param value carrier of the value, or {@code -}
     * @param codes distinct sorted codes of warnings and errors
     * @param rejected whether the reading has an error
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Side(@NotNull String kind,
                        @NotNull String type,
                        @NotNull String value,
                        @NotNull TreeSet<String> codes,
                        boolean rejected) {

        /**
         * Renders the reading; a rejected reading shows its codes in place of type and value.
         *
         * @return the snapshot text of the side
         */
        @NotNull
        String render() {
            final StringBuilder result = new StringBuilder(this.kind).append(' ');
            if (this.rejected) {
                result.append("error");
            } else {
                result.append(this.type).append(' ').append(this.value);
            }
            for (final String code : this.codes) {
                result.append(' ').append(code);
            }
            return result.toString();
        }
    }
}
