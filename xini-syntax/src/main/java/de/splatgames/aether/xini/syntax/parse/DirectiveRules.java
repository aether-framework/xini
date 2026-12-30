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

package de.splatgames.aether.xini.syntax.parse;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDirectiveCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPreprocessSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.internal.FeatureNames;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lifecycle.FeatureTable;
import de.splatgames.aether.xini.syntax.lifecycle.XiniFeatureStage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Parses one recognized directive line and enforces file-local placement rules.
 *
 * <p>Argument validation is deliberately structural. Module names, include paths, symbols and definition bodies remain
 * direct tokens for semantic checking by higher layers. Every malformed line is retained below an error node.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DirectiveRules extends ParserBase<XiniKind> {

    /**
     * Message of the reserved-directive report for the lifecycle names, which are reserved for a later XINI version.
     */
    @NotNull
    private static final MessageTemplate LIFECYCLE_RESERVED =
            MessageTemplate.of("the directive {name} is reserved for a later XINI version");

    /**
     * Message of a reserved directive name that a later language version replaces by another spelling.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final MessageTemplate RESERVED_BEFORE_1_1 =
            MessageTemplate.of("{name} is reserved and has no function before language version 1.1");

    /**
     * Largest number of {@code #feature} lines one file may have.
     *
     * <p>Every {@code #feature} line of the header outside a conditional group counts, also a malformed line and a
     * line that repeats a name. A line in a group or behind the header is reported for its place and does not count.
     *
     * @since 0.2.0
     */
    private static final int MAX_FEATURE_LINES = 32;

    /**
     * Reason of a {@code #feature} line without a valid stage word.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final String FEATURE_STAGE = "expected `preview` or `experimental`";

    /**
     * Reason of a {@code #feature} line without a valid feature name.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final String FEATURE_NAME = "expected a feature name such as `units.nautical`";

    /**
     * Reason of a {@code #feature} line without {@code for} and a release line.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final String FEATURE_FOR = "expected `for` and a release line such as `0.3`";

    /**
     * Reason of a {@code #feature} line that names a release instead of a release line.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final String FEATURE_RELEASE = "name the release line `0.3`, not the release `0.3.1`";

    /**
     * Reason of a {@code #feature} line with text after its release line.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final String FEATURE_TRAILING = "unexpected text after the release line";

    /**
     * Shared physical-line and diagnostic state.
     */
    @NotNull
    private final LineContext line;

    /**
     * Raw index of the first module directive, or {@code -1} before one is seen.
     */
    private int firstModule = -1;

    /**
     * Raw index of the first scripts directive, or {@code -1} before one is seen.
     */
    private int firstScripts = -1;

    /**
     * Condition-expression rules over the same parser.
     */
    @NotNull
    private final ExpressionRules expressions;

    /**
     * Number of conditional groups currently open around the line.
     */
    private int groupDepth;

    /**
     * Whether the most recently parsed line was a direct, valid {@code #scripts allow} request.
     */
    private boolean acceptedAllow;

    /**
     * Feature table the {@code #feature} lines are checked against.
     *
     * @since 0.2.0
     */
    @NotNull
    private final FeatureTable features;

    /**
     * Number of {@code #feature} lines in header position seen so far.
     *
     * @since 0.2.0
     */
    private int featureLines;

    /**
     * Raw keyword index of the first well-formed request of each feature name.
     *
     * @since 0.2.0
     */
    @NotNull
    private final Map<String, Integer> requested = new HashMap<>();

    /**
     * Creates directive rules over one event parser.
     *
     * @param parser parser to drive
     * @param line shared physical-line state
     * @param expressions condition-expression rules over the same parser
     * @param features table the {@code #feature} lines are checked against
     * @throws NullPointerException if an argument is {@code null}
     */
    DirectiveRules(@NotNull final Parser parser, @NotNull final LineContext line,
                   @NotNull final ExpressionRules expressions, @NotNull final FeatureTable features) {
        super(Objects.requireNonNull(parser, "parser"), XiniKind.KINDS);
        this.line = Objects.requireNonNull(line, "line");
        this.expressions = Objects.requireNonNull(expressions, "expressions");
        this.features = Objects.requireNonNull(features, "features");
    }

    /**
     * Records the number of groups surrounding the next ordinary directive line.
     *
     * @param depth non-negative number of open groups
     */
    void groupDepth(final int depth) {
        this.groupDepth = depth;
    }

    /**
     * Reports whether the most recently parsed line requested direct script allowance without recovery.
     *
     * @return whether that line was a valid, unquiet {@code #scripts allow} directive
     */
    boolean acceptedAllow() {
        return this.acceptedAllow;
    }

    /**
     * Parses one conditional directive line into its dedicated syntax node.
     *
     * @param quiet whether a structural or lexer diagnostic already owns the line
     * @param errorChild whether recovery requires a zero-width error child
     */
    void conditionalLine(final boolean quiet, final boolean errorChild) {
        this.line.beginLine();
        final Marker node = this.open();
        final int keywordIndex = this.line.index();
        final XiniKind keyword = this.line.kindAt(keywordIndex);
        final Span keywordSpan = this.line.span(keywordIndex);
        this.bump();
        if (errorChild) {
            this.complete(this.open(), XiniKind.ERROR);
        }
        final XiniKind nodeKind;
        switch (keyword) {
            case KW_IF, KW_ELIF -> {
                if (!this.line.onLine()) {
                    this.needs(keyword, keywordSpan, "condition", quiet);
                } else {
                    this.expressions.condition(quiet);
                }
                nodeKind = keyword == XiniKind.KW_IF ? XiniKind.IF_DIRECTIVE : XiniKind.ELIF_DIRECTIVE;
            }
            case KW_IFDEF, KW_IFNDEF, KW_ELIFDEF, KW_ELIFNDEF -> {
                if (!this.line.onLine()) {
                    this.needs(keyword, keywordSpan, "symbol name", quiet);
                } else if (this.plain()) {
                    this.bump();
                    this.rest(keyword, "unexpected text after the symbol name", quiet);
                } else {
                    this.rest(keyword, "expected a symbol name", quiet);
                }
                nodeKind = keyword == XiniKind.KW_IFDEF || keyword == XiniKind.KW_IFNDEF
                        ? XiniKind.IF_DIRECTIVE : XiniKind.ELIF_DIRECTIVE;
            }
            case KW_ELSE -> {
                this.rest(keyword, "`#else` takes no argument", quiet);
                nodeKind = XiniKind.ELSE_DIRECTIVE;
            }
            default -> {
                this.rest(keyword, "`#endif` takes no argument", quiet);
                nodeKind = XiniKind.ENDIF_DIRECTIVE;
            }
        }
        this.complete(node, nodeKind);
    }

    /**
     * Reports a missing conditional argument and retains a zero-width error child.
     *
     * @param keyword directive keyword
     * @param keywordSpan keyword source span
     * @param what required argument description
     * @param quiet whether another diagnostic suppresses this report
     */
    private void needs(@NotNull final XiniKind keyword, @NotNull final Span keywordSpan,
                       @NotNull final String what, final boolean quiet) {
        if (!quiet) {
            this.line.report(XiniPreprocessSyntaxCodes.MISSING_CONDITION,
                    XiniPreprocessSyntaxCodes.MISSING_CONDITION.message(
                            Arg.code("name", keyword.spec().fixedText()), Arg.text("what", what)), keywordSpan);
        }
        this.complete(this.open(), XiniKind.ERROR);
    }

    /**
     * Parses the recognized directive at the current cursor through its physical line end.
     *
     * @param boundary raw index of the first body token, or {@code -1} when no body token exists
     * @param markerIndex raw index at which a marker directive is allowed, or {@code -1}
     * @return kind of the completed directive node
     */
    @NotNull
    XiniKind line(final int boundary, final int markerIndex) {
        this.acceptedAllow = false;
        this.line.beginLine();
        final Marker node = this.open();
        final XiniKind keyword = this.line.kindAt(this.line.index());
        final int keywordIndex = this.line.index();
        final Span keywordSpan = this.line.span(keywordIndex);

        boolean quiet = false;
        if (keyword == XiniKind.KW_XINI && keywordIndex != markerIndex) {
            this.line.report(XiniSyntaxCodes.MISPLACED_MARKER,
                    XiniSyntaxCodes.MISPLACED_MARKER.message(), keywordSpan);
            quiet = true;
        } else if (this.isReserved(keyword)) {
            this.reserved(keyword, keywordSpan);
            quiet = true;
        } else if (boundary >= 0 && keywordIndex > boundary && isHeaderOnly(keyword)) {
            final Diagnostic diagnostic = Diagnostic.builder(XiniDirectiveCodes.MISPLACED_DIRECTIVE,
                            XiniDirectiveCodes.MISPLACED_DIRECTIVE.message(
                                    Arg.code("name", keyword.spec().fixedText())))
                    .label(Label.primary(keywordSpan))
                    .secondary(this.line.span(boundary), "the header ends here")
                    .build();
            this.line.report(diagnostic);
            quiet = true;
        } else if ((keyword == XiniKind.KW_MODULE || keyword == XiniKind.KW_SCRIPTS
                || keyword == XiniKind.KW_FEATURE) && this.groupDepth > 0) {
            this.line.report(XiniDirectiveCodes.DIRECTIVE_IN_GROUP, XiniDirectiveCodes.DIRECTIVE_IN_GROUP.message(
                    Arg.code("name", keyword.spec().fixedText())), keywordSpan);
            quiet = true;
        } else if (keyword == XiniKind.KW_MODULE && this.firstModule >= 0) {
            this.repeated(keyword, keywordSpan, this.firstModule);
            quiet = true;
        } else if (keyword == XiniKind.KW_SCRIPTS && this.firstScripts >= 0) {
            this.repeated(keyword, keywordSpan, this.firstScripts);
            quiet = true;
        } else if (keyword == XiniKind.KW_FEATURE && ++this.featureLines > MAX_FEATURE_LINES) {
            this.line.report(Diagnostic.builder(XiniDirectiveCodes.TOO_MANY_FEATURES,
                            XiniDirectiveCodes.TOO_MANY_FEATURES.message())
                    .label(Label.primary(keywordSpan))
                    .help("remove the lines of features this file does not use")
                    .build());
            quiet = true;
        }

        if (keyword == XiniKind.KW_MODULE && this.firstModule < 0) {
            this.firstModule = keywordIndex;
        } else if (keyword == XiniKind.KW_SCRIPTS && this.firstScripts < 0) {
            this.firstScripts = keywordIndex;
        }

        this.bump();
        final XiniKind nodeKind = switch (keyword) {
            case KW_XINI -> {
                if (keywordIndex == markerIndex && this.line.onLine() && this.plain()
                        && this.current() == XiniKind.DIRECTIVE_ARGUMENT) {
                    this.line.declaredVersion(this.line.text(this.line.index()));
                }
                this.consumePlain();
                this.rest(keyword,"unexpected text after the version", true);
                yield XiniKind.XINI_DIRECTIVE;
            }
            case KW_MODULE -> {
                this.oneAny(keyword, keywordSpan, "expected a module name", quiet);
                this.rest(keyword,"unexpected text after the module name", quiet);
                yield XiniKind.MODULE_DIRECTIVE;
            }
            case KW_INCLUDE, KW_INCLUDE_OPTIONAL -> {
                this.include(keyword, keywordSpan, quiet);
                yield XiniKind.INCLUDE_DIRECTIVE;
            }
            case KW_SCRIPTS -> {
                this.scripts(keyword, keywordSpan, quiet);
                yield XiniKind.SCRIPTS_DIRECTIVE;
            }
            case KW_FEATURE -> {
                this.feature(keyword, keywordIndex, keywordSpan, quiet);
                yield XiniKind.FEATURE_DIRECTIVE;
            }
            case KW_DEFINE -> {
                this.oneAny(keyword, keywordSpan, "expected a symbol name", quiet);
                this.consumePlain();
                this.rest(keyword,"unexpected text after the definition", quiet);
                yield XiniKind.DEFINE_DIRECTIVE;
            }
            case KW_UNDEF -> {
                this.oneAny(keyword, keywordSpan, "expected a symbol name", quiet);
                this.rest(keyword,"unexpected text after the symbol name", quiet);
                yield XiniKind.UNDEF_DIRECTIVE;
            }
            case KW_ERROR, KW_WARNING -> {
                this.oneString(keyword, keywordSpan, "expected a quoted message", quiet);
                this.rest(keyword,"unexpected text after the message", quiet);
                yield keyword == XiniKind.KW_ERROR ? XiniKind.ERROR_DIRECTIVE : XiniKind.WARNING_DIRECTIVE;
            }
            case KW_REGION, KW_ENDREGION -> {
                if (this.line.onLine() && this.plain() && this.current() == XiniKind.DIRECTIVE_ARGUMENT) {
                    this.bump();
                }
                this.rest(keyword,"unexpected text after the label", quiet);
                yield keyword == XiniKind.KW_REGION ? XiniKind.REGION_DIRECTIVE : XiniKind.ENDREGION_DIRECTIVE;
            }
            default -> {
                this.consumeErrorRest();
                yield XiniKind.RESERVED_DIRECTIVE;
            }
        };
        this.complete(node, nodeKind);
        return nodeKind;
    }

    /**
     * Parses the include path and retains semantic trailing arguments.
     *
     * @param keyword include keyword
     * @param keywordSpan keyword span
     * @param quiet whether a placement report already owns the line
     */
    private void include(@NotNull final XiniKind keyword, @NotNull final Span keywordSpan, final boolean quiet) {
        if (!this.line.onLine()) {
            this.missing(keyword, keywordSpan, "expected a quoted path", quiet);
            return;
        }
        if (!this.plain() || !isString(this.current())) {
            this.rest(keyword,"expected a quoted path", quiet);
            return;
        }
        this.bump();
        this.consumePlain();
        this.rest(keyword,"unexpected text after the include path", quiet);
    }

    /**
     * Parses one scripts-mode word.
     *
     * @param keyword scripts keyword
     * @param keywordSpan keyword span
     * @param quiet whether a placement report already owns the line
     */
    private void scripts(@NotNull final XiniKind keyword, @NotNull final Span keywordSpan, final boolean quiet) {
        if (!this.line.onLine()) {
            this.missing(keyword, keywordSpan, "expected `deny`, `text` or `allow`", quiet);
            return;
        }
        if (!this.plain() || this.current() != XiniKind.DIRECTIVE_ARGUMENT) {
            this.rest(keyword,"expected `deny`, `text` or `allow`", quiet);
            return;
        }
        final int index = this.line.index();
        final String word = this.line.text(index);
        if (!word.equals("deny") && !word.equals("text") && !word.equals("allow")) {
            final Marker error = this.open();
            if (!quiet) {
                this.line.report(XiniDirectiveCodes.UNKNOWN_SCRIPT_MODE,
                        XiniDirectiveCodes.UNKNOWN_SCRIPT_MODE.message(
                                Arg.code("word", this.line.excerpt(index, index))), this.line.span(index));
            }
            do {
                this.bump();
            } while (this.line.onLine());
            this.complete(error, XiniKind.ERROR);
            return;
        }
        this.bump();
        this.acceptedAllow = !quiet && word.equals("allow") && !this.line.onLine();
        this.rest(keyword,"unexpected text after the script mode", quiet);
    }

    /**
     * Chooses the reason for a fourth word that is not a release line.
     *
     * <p>A comment needs a blank before its {@code ;} or {@code #}, so a word such as {@code 0.3;why} is judged by the
     * part before that sign: a release line there is followed by unexpected text.
     *
     * @param word fourth word, or {@code null} when the token is no plain argument
     * @return the reason of the malformed line
     * @since 0.2.0
     */
    @NotNull
    private static String releaseReason(@Nullable final String word) {
        if (word == null) {
            return FEATURE_FOR;
        }
        int cut = 0;
        while (cut < word.length() && word.charAt(cut) != ';' && word.charAt(cut) != '#') {
            cut++;
        }
        final String head = word.substring(0, cut);
        if (FeatureNames.isRelease(head)) {
            return FEATURE_RELEASE;
        }
        return cut < word.length() && FeatureNames.isReleaseLine(head) ? FEATURE_TRAILING : FEATURE_FOR;
    }

    /**
     * Parses the four words of a feature request and checks the request against the feature table.
     *
     * <p>The grammar is {@code #feature <stage> <name> for <release line>}. The first word that does not fit ends the
     * line in an error child with one of five fixed reasons, so a malformed line requests nothing. A well-formed line
     * outside a placement report is checked for a repeated name and then against the table, of which only the first
     * failure is reported.
     *
     * @param keyword feature keyword
     * @param keywordIndex raw index of the keyword
     * @param keywordSpan keyword span
     * @param quiet whether a placement report already owns the line
     * @since 0.2.0
     */
    private void feature(@NotNull final XiniKind keyword, final int keywordIndex, @NotNull final Span keywordSpan,
                         final boolean quiet) {
        if (!this.line.onLine()) {
            this.missing(keyword, keywordSpan, FEATURE_STAGE, quiet);
            return;
        }
        final String stage = this.word();
        if (!"preview".equals(stage) && !"experimental".equals(stage)) {
            this.rest(keyword, FEATURE_STAGE, quiet);
            return;
        }
        this.bump();
        if (!this.line.onLine()) {
            this.missing(keyword, keywordSpan, FEATURE_NAME, quiet);
            return;
        }
        final String name = this.word();
        if (name == null || !FeatureNames.isName(name)) {
            this.rest(keyword, FEATURE_NAME, quiet);
            return;
        }
        this.bump();
        if (!this.line.onLine()) {
            this.missing(keyword, keywordSpan, FEATURE_FOR, quiet);
            return;
        }
        if (!"for".equals(this.word())) {
            this.rest(keyword, FEATURE_FOR, quiet);
            return;
        }
        this.bump();
        if (!this.line.onLine()) {
            this.missing(keyword, keywordSpan, FEATURE_FOR, quiet);
            return;
        }
        final String release = this.word();
        if (release == null || !FeatureNames.isReleaseLine(release)) {
            this.rest(keyword, releaseReason(release), quiet);
            return;
        }
        final Span span = keywordSpan.cover(this.line.span(this.line.index()));
        this.bump();
        if (this.line.onLine()) {
            this.rest(keyword, FEATURE_TRAILING, quiet);
            return;
        }
        if (quiet) {
            return;
        }
        final Integer first = this.requested.putIfAbsent(name, keywordIndex);
        if (first != null) {
            this.line.report(Diagnostic.builder(XiniDirectiveCodes.REPEATED_DIRECTIVE,
                            XiniDirectiveCodes.REPEATED_DIRECTIVE.message(Arg.code("name", name)))
                    .label(Label.primary(span))
                    .secondary(this.line.span(first), "first given here")
                    .build());
            return;
        }
        final XiniFeatureStage written = "preview".equals(stage)
                ? XiniFeatureStage.PREVIEW : XiniFeatureStage.EXPERIMENTAL;
        final Diagnostic failure = FeatureLines.check(this.features, written, name, release,
                this.line.declaredMajor(), this.line.declaredMinor(), span);
        if (failure != null) {
            this.line.report(failure);
        }
    }

    /**
     * Returns the text of the current token when it is a plain bare word.
     *
     * @return the word, or {@code null} for a string, a flagged token or another token kind
     * @since 0.2.0
     */
    @Nullable
    private String word() {
        if (!this.plain() || this.current() != XiniKind.DIRECTIVE_ARGUMENT) {
            return null;
        }
        return this.line.text(this.line.index());
    }

    /**
     * Consumes one plain argument of any accepted argument kind.
     *
     * @param keyword directive keyword
     * @param keywordSpan keyword span
     * @param reason missing-argument reason
     * @param quiet whether a placement report already owns the line
     */
    private void oneAny(@NotNull final XiniKind keyword, @NotNull final Span keywordSpan,
                        @NotNull final String reason, final boolean quiet) {
        if (!this.line.onLine()) {
            this.missing(keyword, keywordSpan, reason, quiet);
        } else if (this.plain()) {
            this.bump();
        } else {
            this.rest(keyword,reason, quiet);
        }
    }

    /**
     * Consumes one plain quoted-string argument.
     *
     * @param keyword directive keyword
     * @param keywordSpan keyword span
     * @param reason missing-argument reason
     * @param quiet whether a placement report already owns the line
     */
    private void oneString(@NotNull final XiniKind keyword, @NotNull final Span keywordSpan,
                           @NotNull final String reason, final boolean quiet) {
        if (!this.line.onLine()) {
            this.missing(keyword, keywordSpan, reason, quiet);
        } else if (this.plain() && isString(this.current())) {
            this.bump();
        } else {
            this.rest(keyword,reason, quiet);
        }
    }

    /**
     * Consumes all consecutive plain arguments.
     */
    private void consumePlain() {
        while (this.line.onLine() && this.plain()) {
            this.bump();
        }
    }

    /**
     * Wraps remaining input in an error node and reports its first token.
     *
     * @param keyword directive keyword
     * @param reason fixed malformed reason
     * @param quiet whether a prior diagnostic suppresses this report
     */
    private void rest(@NotNull final XiniKind keyword, @NotNull final String reason, final boolean quiet) {
        if (!this.line.onLine()) {
            return;
        }
        final Marker error = this.open();
        if (!quiet && !this.line.flagged()) {
            this.malformed(keyword, this.line.span(this.line.index()), reason);
        }
        do {
            this.bump();
        } while (this.line.onLine());
        this.complete(error, XiniKind.ERROR);
    }

    /**
     * Reports a missing argument and creates a zero-width error node.
     *
     * @param keyword directive keyword
     * @param keywordSpan keyword source span
     * @param reason fixed malformed reason
     * @param quiet whether a prior diagnostic suppresses this report
     */
    private void missing(@NotNull final XiniKind keyword, @NotNull final Span keywordSpan,
                         @NotNull final String reason, final boolean quiet) {
        if (!quiet) {
            this.malformed(keyword, keywordSpan, reason);
        }
        this.complete(this.open(), XiniKind.ERROR);
    }

    /**
     * Reports one malformed-directive diagnostic with standard comment help.
     *
     * @param keyword directive keyword
     * @param span primary source span
     * @param reason fixed reason text
     */
    private void malformed(@NotNull final XiniKind keyword, @NotNull final Span span,
                           @NotNull final String reason) {
        final Diagnostic diagnostic = Diagnostic.builder(XiniDirectiveCodes.MALFORMED_DIRECTIVE,
                        XiniDirectiveCodes.MALFORMED_DIRECTIVE.message(
                                Arg.code("name", keyword.spec().fixedText()), Arg.text("reason", reason)))
                .label(Label.primary(span))
                .help("to keep this line as a comment, write `# ...` or `; ...`")
                .build();
        this.line.report(diagnostic);
    }

    /**
     * Reports one duplicate directive with the first occurrence as support.
     *
     * @param keyword directive keyword
     * @param span repeated keyword span
     * @param first raw index of the first keyword
     */
    private void repeated(@NotNull final XiniKind keyword, @NotNull final Span span, final int first) {
        final Diagnostic diagnostic = Diagnostic.builder(XiniDirectiveCodes.REPEATED_DIRECTIVE,
                        XiniDirectiveCodes.REPEATED_DIRECTIVE.message(
                                Arg.code("name", keyword.spec().fixedText())))
                .label(Label.primary(span))
                .secondary(this.line.span(first), "first given here")
                .build();
        this.line.report(diagnostic);
    }

    /**
     * Reports a reserved directive with its name-specific help.
     *
     * <p>{@code #pragma} and {@code #once} are reported as directives that XINI does not have, because no language
     * version gives them a function; the other names are reserved for a later version.
     *
     * @param keyword reserved keyword
     * @param span keyword span
     */
    private void reserved(@NotNull final XiniKind keyword, @NotNull final Span span) {
        final boolean lifecycle = keyword == XiniKind.KW_PREVIEW || keyword == XiniKind.KW_UNSAFE;
        final String help = switch (keyword) {
            case KW_PREVIEW -> "write `#feature preview <name> for <release line>`";
            case KW_UNSAFE -> "remove the line; this XINI version does not support it";
            case KW_ELIFDEF -> "write `#elif defined(NAME)`" + this.orDeclareVersion();
            case KW_ELIFNDEF -> "write `#elif !defined(NAME)`" + this.orDeclareVersion();
            case KW_OPEN -> "there is no file-level grant in language version 1; put `open` before a section header";
            case KW_PRAGMA, KW_ONCE -> "every file is loaded once per load graph; no guard is needed";
            default -> "reserved for a later language version";
        };
        if (keyword == XiniKind.KW_PRAGMA || keyword == XiniKind.KW_ONCE) {
            this.line.report(Diagnostic.builder(XiniDirectiveCodes.NOT_A_XINI_DIRECTIVE,
                            XiniDirectiveCodes.NOT_A_XINI_DIRECTIVE.message(
                                    Arg.code("name", keyword.spec().fixedText())))
                    .label(Label.primary(span))
                    .help(help)
                    .build());
            return;
        }
        final Arg name = Arg.code("name", keyword.spec().fixedText());
        final Message message;
        if (lifecycle) {
            message = Message.format(LIFECYCLE_RESERVED, name);
        } else if (keyword == XiniKind.KW_ELIFDEF || keyword == XiniKind.KW_ELIFNDEF) {
            message = Message.format(RESERVED_BEFORE_1_1, name);
        } else {
            message = XiniDirectiveCodes.RESERVED_DIRECTIVE.message(name);
        }
        final Diagnostic diagnostic = Diagnostic.builder(XiniDirectiveCodes.RESERVED_DIRECTIVE, message)
                .label(Label.primary(span))
                .help(help)
                .build();
        this.line.report(diagnostic);
    }

    /**
     * Returns the second half of the help for a directive of version 1.1, which a file of a newer version does not
     * get, because its unsupported version is reported already.
     *
     * @return the text behind the first half of the help, possibly empty
     * @since 0.2.0
     */
    @NotNull
    private String orDeclareVersion() {
        return this.line.declaresNewerVersion() ? "" : " or declare `#xini 1.1`";
    }

    /**
     * Consumes the rest of a line into one error child, including an empty child.
     */
    private void consumeErrorRest() {
        final Marker error = this.open();
        while (this.line.onLine()) {
            this.bump();
        }
        this.complete(error, XiniKind.ERROR);
    }

    /**
     * Reports whether the current token is a direct, unflagged argument token.
     *
     * @return whether the current token is structurally plain
     */
    private boolean plain() {
        if (this.line.flagged()) {
            return false;
        }
        final XiniKind kind = this.current();
        return kind == XiniKind.DIRECTIVE_ARGUMENT || kind == XiniKind.STRING || kind == XiniKind.RAW_STRING;
    }

    /**
     * Tests the two single-line string token kinds.
     *
     * @param kind kind to test
     * @return whether the kind is a directive string argument
     */
    private static boolean isString(@NotNull final XiniKind kind) {
        return kind == XiniKind.STRING || kind == XiniKind.RAW_STRING;
    }

    /**
     * Tests directives restricted to the syntactic header.
     *
     * @param kind keyword kind
     * @return whether the keyword is header-only
     */
    private static boolean isHeaderOnly(@NotNull final XiniKind kind) {
        return switch (kind) {
            case KW_MODULE, KW_SCRIPTS, KW_FEATURE, KW_INCLUDE, KW_INCLUDE_OPTIONAL, KW_DEFINE, KW_UNDEF -> true;
            default -> false;
        };
    }

    /**
     * Tests names reserved without a function in the language version of the source.
     *
     * <p>{@code #elifdef} and {@code #elifndef} have one from version 1.1 on; the item rules then parse them as
     * branches and they never arrive here.
     *
     * @param kind keyword kind
     * @return whether the keyword has no function
     */
    private boolean isReserved(@NotNull final XiniKind kind) {
        return switch (kind) {
            case KW_ELIFDEF, KW_ELIFNDEF -> !this.line.versionOneOne();
            case KW_OPEN, KW_PRAGMA, KW_ONCE, KW_REQUIRE, KW_SCHEMA, KW_STRICT, KW_PREVIEW, KW_UNSAFE -> true;
            default -> false;
        };
    }
}
