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

package de.splatgames.aether.xini.lsp;

import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.xini.lsp.analysis.XiniCodeActions;
import de.splatgames.aether.xini.lsp.analysis.XiniDiagnostics;
import de.splatgames.aether.xini.lsp.analysis.XiniQuickFixes;
import de.splatgames.aether.xini.lsp.completion.XiniCompletion;
import de.splatgames.aether.xini.lsp.completion.XiniSignatureHelp;
import de.splatgames.aether.xini.lsp.hint.XiniInlayHints;
import de.splatgames.aether.xini.lsp.internal.XiniFolding;
import de.splatgames.aether.xini.lsp.internal.XiniSyntaxProvider;
import de.splatgames.aether.xini.lsp.navigation.ClosedIncludingTexts;
import de.splatgames.aether.xini.lsp.navigation.XiniDefinition;
import de.splatgames.aether.xini.lsp.navigation.XiniDocumentHighlights;
import de.splatgames.aether.xini.lsp.navigation.XiniFormatting;
import de.splatgames.aether.xini.lsp.navigation.XiniHover;
import de.splatgames.aether.xini.lsp.navigation.XiniInactiveOutline;
import de.splatgames.aether.xini.lsp.navigation.XiniLinks;
import de.splatgames.aether.xini.lsp.navigation.XiniReferences;
import de.splatgames.aether.xini.lsp.navigation.XiniSemanticTokens;
import de.splatgames.aether.xini.lsp.rename.XiniRename;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.Set;

/**
 * Registers the editor features shared by XINI and INI editor documents.
 *
 * <p>The registration recognizes {@code ini} and {@code xini} extensions, parses the current file at its detected
 * language level, registers a restartable lexer for host-controlled incremental-tokenization verification, classifies
 * syntax tokens, computes folding ranges, supplies a document outline and publishes diagnostics. Selection ranges are
 * provided by the analysis host for every registered language.
 *
 * <h2>Navigation</h2>
 * Hover describes the key, section or include path under the caret in plain text: a key's type, its value as written,
 * its modifiers, where it is declared and which occurrences it overrides. Definition goes from a key to the occurrence
 * it overrides, from a section to its other headers and from an include path to the file. References list the
 * declarations of a key or section in the document's load and in the loads of other open documents that read it, and
 * for a symbol of a {@code #define} the places of the document that read it.
 * Document highlight marks the occurrences of the name under the caret in the open document alone, declarations and
 * assignments as writes and every other use as a read.
 * Quantity types and their units are navigable in their declaration, in factors, in key annotations and literals and
 * in scripts. Every include the model entered is a link to its file, and whole-document formatting runs the XINI
 * formatter. Semantic tokens mark units with the custom kind {@code unit}, which clients without it show as an enum
 * member, and quantity types, key reads and script items by what they are.
 *
 * <h2>Rename</h2>
 * The names that a script declares or imports, its locals, quantity types, units, keys, sections and the functions of a
 * section are renamed in every open and closed file that reads them. The changed files are loaded and compared before
 * anything is written: a rename that would change what a file means is refused, and the refusal names the place that is
 * in the way. An application that reads a key by its name is not found; the answer reminds of it. The symbol of a
 * {@code #define} is renamed in its own file, the only one that can read it.
 *
 * <h2>Completion</h2>
 * Completion suggests what may stand at the caret, also while the line does not parse: directives and their fixed
 * arguments, the symbols of conditions, modifiers, types and the constants of {@code bool}. A comment and a string get
 * no suggestions, except the path of an include. An item replaces the word at the caret.
 *
 * <h2>Signature help</h2>
 * Between the parentheses of a call in a script, the signature of the called function is shown with the parameter at
 * the caret marked. It has the parameter types of this call where the checker knows them, and the documentation of the
 * function and its parameters.
 *
 * <h2>Inlay hints</h2>
 * A literal argument shows the name of its parameter when the called function is one of the user and has two or more. A
 * {@code let} shows its type unless the type is written or plain from the value. A literal of a declared quantity type
 * can show its amount in base units, which is off by default. The settings {@code xini.inlayHints.parameterNames}
 * ({@code literals}, {@code all} or {@code off}), {@code xini.inlayHints.types} and {@code xini.inlayHints.units}
 * switch the kinds. A call or a {@code let} with a syntax error shows none, and neither does a file whose scripts do
 * not run, except for the amounts of its keys.
 *
 * <h2>Diagnostics</h2>
 * Diagnostics come from the XINI model, the same checks a library load runs, over the editor's view of the files: an
 * included file is read from its unsaved buffer when it has one and from disk otherwise. A diagnostic anchored in an
 * included file is published on that file. The host's parse reports nothing of its own, so a syntax error is
 * published once, and one in an inactive conditional branch only as the model's demoted warning. Scripts are never
 * run.
 *
 * <h2>Quick fixes</h2>
 * A diagnostic that knows how the text should read offers it as a quick fix. A fix is preferred, and part of the
 * action that applies all safe fixes of a file, only when its result is certain. A similar name is offered
 * and never preferred, and {@code #scripts allow} is written only when the user picks exactly that fix. A fix whose
 * place cannot be found in the current text of a file is not offered.
 *
 * <h2>Level selection</h2>
 * An explicit {@code #xini} marker wins first. Otherwise a document URI ending in {@code .xini} selects XINI and one
 * ending in {@code .ini} selects INI, with ASCII case ignored. Every other URI selects INI. The complete URI spelling
 * is examined, so a suffix followed by query text does not count as an extension.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=xiniLanguageFeatures :
 * return XiniLanguageFeatures.create().fileExtensions();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Secrets</h2>
 * The file is open in the editor, so the features answer beside {@code secret} as everywhere else: nothing is hidden or
 * shortened. No script is evaluated while providing features.
 *
 * <h2>Thread safety</h2>
 * Created feature sets and their providers are immutable and thread-safe. {@link #builder(XiniParseOptions)} returns a
 * fresh thread-confined builder that a caller may extend before building.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.xini.syntax.XiniLanguage
 */
public final class XiniLanguageFeatures {

    /**
     * Stable language identifier used by the server and editor clients.
     */
    public static final String LANGUAGE_ID = "xini";

    /**
     * Shared immutable feature set with default bounded parse options.
     */
    @NotNull
    private static final LanguageFeatures DEFAULT = builder(XiniParseOptions.defaults()).build();

    /**
     * Prevents construction of the registration namespace.
     *
     * @throws AssertionError always
     */
    private XiniLanguageFeatures() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the shared registration with default bounded parse options.
     *
     * @return shared immutable feature set
     */
    @NotNull
    @Contract(pure = true)
    public static LanguageFeatures create() {
        return DEFAULT;
    }

    /**
     * Builds an immutable registration with explicit bounded parse options.
     *
     * @param options profile, script structure and syntax limits used by document parsing
     * @return a new immutable feature set
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static LanguageFeatures create(@NotNull final XiniParseOptions options) {
        return builder(options).build();
    }

    /**
     * Starts a fresh registration builder with all editor features installed.
     *
     * <p>Callers may append or replace registrations before building. The incremental lexer always uses XINI lexical
     * rules because one framework registration has one lexer; parsing and all user-visible features still use the
     * per-document detected language level.
     *
     * @param options profile, script structure and syntax limits used by document parsing
     * @return a new mutable language-features builder
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static LanguageFeatures.Builder builder(@NotNull final XiniParseOptions options) {
        return builder(options, XiniDiagnostics.INSTANCE);
    }

    /**
     * Starts a fresh registration builder with all editor features installed and a given check of the documents.
     *
     * @param options profile, script structure and syntax limits used by document parsing
     * @param check finds the mistakes of a document
     * @return a new mutable language-features builder
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Contract("_, _ -> new")
    static LanguageFeatures.Builder builder(@NotNull final XiniParseOptions options,
                                            @NotNull final XiniDiagnostics check) {
        Objects.requireNonNull(check, "check");
        final XiniParseOptions checked = Objects.requireNonNull(options, "options");
        final ClosedIncludingTexts including = new ClosedIncludingTexts();
        return LanguageFeatures.builder(LANGUAGE_ID)
                .fileExtensions("ini", "xini")
                .syntax(new XiniSyntaxProvider(checked, false))
                .diagnostics((context, diagnostics) -> {
                    including.observe(context);
                    check.diagnostics(context, diagnostics);
                })
                .restartableLexer(XiniLexer.xini().lexer(), XiniKind.VOCABULARY, relexOptions(checked))
                .folding(XiniFolding.INSTANCE)
                .symbols(XiniInactiveOutline.INSTANCE)
                .links(XiniLinks.INSTANCE)
                .hover(XiniHover.INSTANCE)
                .definition(XiniDefinition.INSTANCE)
                .references(XiniReferences.INSTANCE)
                .rename(XiniRename.INSTANCE)
                .inlayHints(XiniInlayHints.INSTANCE)
                .documentHighlights(XiniDocumentHighlights.INSTANCE)
                .semanticHighlighting(XiniSemanticTokens.INSTANCE)
                .customHighlightKinds(XiniSemanticTokens.KINDS)
                .formatting(XiniFormatting.INSTANCE)
                .quickFixes(XiniQuickFixes.INSTANCE)
                .codeActions(new XiniCodeActions(including, System::nanoTime, check),
                        Set.of(CodeActionKind.QUICK_FIX, CodeActionKind.REFACTOR_REWRITE,
                                CodeActionKind.REFACTOR_INLINE))
                .completion(XiniCompletion.INSTANCE, XiniCompletion.TRIGGERS)
                .signatureHelp(XiniSignatureHelp.INSTANCE, XiniSignatureHelp.TRIGGERS, XiniSignatureHelp.RETRIGGERS);
    }

    /**
     * Enables state and lookahead recording while retaining every configured lexer limit.
     *
     * @param options parse options whose syntax limits configure the base lexer
     * @return complete-unit restartable lexer options
     */
    @NotNull
    private static LexOptions relexOptions(@NotNull final XiniParseOptions options) {
        final LexOptions base = XiniLanguage.xini(options).language().lexOptions();
        return base.withStates(ModeTable.create(base.initialModes())).withLookahead(true);
    }
}
