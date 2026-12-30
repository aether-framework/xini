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

package de.splatgames.aether.xini.syntax;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.TriviaPolicy;
import de.splatgames.aether.xini.syntax.diagnostic.MissingPieces;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDirectiveCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDocSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniModifierSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPathSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPreprocessSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniTypeSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniValueSyntaxCodes;
import de.splatgames.aether.xini.syntax.internal.DirectiveNames;
import de.splatgames.aether.xini.syntax.internal.LanguageVersion;
import de.splatgames.aether.xini.syntax.internal.MarkerScan;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import de.splatgames.aether.xini.syntax.parse.XiniGrammar;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Provides the INI-level XINI language and its lossless parser.
 *
 * <p>A file consists of an optional root section followed by section nodes. Each ordinary section contains a header and
 * its following entries. An entry retains its optional key, optional delimiter and optional plain-value node. Malformed
 * line content is retained in error nodes, so every parse tree reproduces the complete input text. Diagnostics from the
 * lexer, parser and misplaced-marker scan are returned as values; malformed source does not throw. XINI-level files may
 * contain iterative conditional groups whose structural and expression nesting obey the supplied syntax limits.
 *
 * <p>An unterminated header produces {@code XINI0020}, text after a completed header produces {@code XINI0021}, an
 * {@link XiniProfile#INI_1 INI-1} key without a delimiter produces {@code XINI0022}, and a
 * {@link XiniProfile#CONFIGPARSER configparser} key without one produces {@code XINI0023}. A delimiter without a key
 * produces {@code XINI0024}; a recovered line may produce {@code XINI0031}; an empty section header produces
 * {@code XINI1218}. The lexer can additionally report {@code XINI0012}. A marker-like hash comment that is not in
 * marker position produces {@code XINI0004}. The {@link XiniProfile#WINDOWS Windows} profile accepts a key without a
 * delimiter without a diagnostic. It ignores text after a completed header with {@code XINI1220}, every later section
 * of a name with {@code XINI1221} and the entries above the first section with {@code XINI1222}; their syntax stays in
 * the tree. None of these diagnostics makes the tree lossy.
 *
 * <h2>Parsing</h2>
 * The default entry point applies the frozen reference profile and default {@link SyntaxLimits}.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=parseIni :
 * final XiniParse parse = XiniLanguage.ini().parse(
 *         SourceUnit.standalone(SourceText.of("app.ini", "[server]\nport = \"8080\"\n")));
 * return parse.tree().root().kind().name() + " " + parse.hasErrors();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>XINI level</h2>
 * XINI-level entries retain contextual modifiers, hierarchical key and section paths, optional type annotations and
 * scalar, string, list or map values. Sections own their following entries. A list or map left open owns the rest of
 * the file and reports {@code XINI1010} once at its opener; nested type and collection forms are bounded by
 * {@link SyntaxLimits#maxNesting()}. Malformed forms remain lossless and can report entry syntax codes, value codes,
 * {@code XINI1101}, path codes and modifier codes.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=parseXini :
 * final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
 *         SourceText.of("app.xini", "secret [db]\nread-only port: int = 5432 ; default\n")));
 * return parse.tree().root().kind().name() + " " + parse.hasErrors();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Header and directives</h2>
 * At XINI level, recognized directive lines before the first section or key form one
 * {@link de.splatgames.aether.xini.syntax.view.HeaderView HEADER} node; later directives belong to their containing
 * section. Header placement, repeated directives, malformed argument shapes and reserved names use
 * {@link XiniDirectiveCodes}. The marker scan requires a version followed only by blanks and a line end, so a trailing
 * comment makes the marker malformed. A marker-like line rejected during level detection is reported by
 * {@link LevelDetection#diagnostics} as {@code XINI0002}; it is not a parse diagnostic.
 *
 * <h2>Documentation comments</h2>
 * With {@link XiniParseOptions#docComments()}, a line that starts with {@code ///} documents the declaration below it
 * and a line that starts with {@code //!} documents the file. Both are trivia of the tree. A documentation comment
 * that documents nothing reports {@code XINI0100}, a file documentation behind the header {@code XINI0101}, and a
 * documented unit that shares its line with another {@code XINI0102}. {@link XiniParseOptions#forVersion} selects the
 * setting that belongs to the version a file names.
 *
 * <h2>Level detection</h2>
 * An explicit level has priority over a marker, an ASCII-case-insensitive file extension and the INI default.
 * Detection reads at most two lines and reports no diagnostic until {@link LevelDetection#diagnostics} is called.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=detectLevel :
 * final SourceText text = SourceText.of("settings.ini", "#xini 1\n[server]\n");
 * final LevelDetection detection = XiniLanguage.detectLevel(text, null, "settings.ini");
 * return detection.level() + " " + detection.reason();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Limits and cancellation</h2>
 * Token count, mode depth, parser nesting, parser fuel, repeated errors and parser events use the configured
 * {@link SyntaxLimits} bounds. A reached framework limit is reported as {@code XINI0040}, naming the limit, its
 * configured value and its corresponding method; a fixed note identifies the framework condition. XINI-owned limits
 * retain their specific codes, including {@code XINI1713}, {@code XINI1725} and {@code XINI2118}. Framework contract
 * failures retain their framework codes. The returned fallback tree retains every input token, including the token that
 * reached the bound. Other framework lexical and syntactic conditions are safely re-reported as {@code XINI0030} or
 * {@code XINI0031} in configuration syntax and as {@code XINI2017} or {@code XINI2100} in structured scripts. Parsing
 * polls cancellation before starting and at bounded intervals while lexing, parsing, building the tree and scanning
 * marker comments; cancellation throws {@link de.splatgames.aether.nodes.control.CancelledException}.
 *
 * <h2>Thread safety and performance</h2>
 * Instances are immutable and thread-safe, and one instance may parse concurrently. Parsing takes linear time in source
 * length, tokens and syntax events, within the configured token bound. The default language instance for each profile
 * is shared.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
@SuppressWarnings("EnumOrdinal")
public final class XiniLanguage {

    /**
     * Framework language name.
     */
    public static final String NAME = "xini";

    /**
     * Newest supported marker major version.
     *
     * @deprecated use {@link #versionMajor()}; a caller compiled against 0.1.x has this value copied into its own class
     *             file and keeps seeing it on a newer library
     */
    @Deprecated(since = "0.2.0")
    public static final int VERSION_MAJOR = versionMajor();

    /**
     * Newest supported marker minor version.
     *
     * @deprecated use {@link #versionMinor()}; a caller compiled against 0.1.x has this value copied into its own class
     *             file and keeps seeing it on a newer library
     */
    @Deprecated(since = "0.2.0")
    public static final int VERSION_MINOR = versionMinor();

    /**
     * Number of errors, and separately of warnings, that one parse shows.
     *
     * @since 0.2.0
     */
    private static final int DIAGNOSTIC_LIMIT = 100_000;

    /**
     * Number of tokens between cancellation polls in the marker-comment pass.
     */
    private static final int MARKER_POLL_INTERVAL = 1_024;

    /**
     * Shared default-limit language for each loader profile by ordinal.
     */
    @NotNull
    private static final XiniLanguage[] DEFAULTS = createDefaults();

    /**
     * Shared XINI-level language with default options and limits.
     */
    @NotNull
    private static final XiniLanguage XINI_DEFAULT = new XiniLanguage(
            XiniLevel.XINI, XiniParseOptions.defaults(),
            buildXini(SyntaxLimits.defaults(), ScriptStructure.OPAQUE, false, 0));

    /**
     * Shared structured XINI-level language with default limits.
     */
    @NotNull
    private static final XiniLanguage XINI_STRUCTURED = new XiniLanguage(
            XiniLevel.XINI, XiniParseOptions.defaults().withScriptStructure(ScriptStructure.STRUCTURED),
            buildXini(SyntaxLimits.defaults(), ScriptStructure.STRUCTURED, false, 0));

    /**
     * Shared header-selected XINI-level language with default limits.
     */
    @NotNull
    private static final XiniLanguage XINI_WHEN_HEADER_ALLOWS = new XiniLanguage(
            XiniLevel.XINI, XiniParseOptions.defaults().withScriptStructure(ScriptStructure.WHEN_HEADER_ALLOWS),
            buildXini(SyntaxLimits.defaults(), ScriptStructure.WHEN_HEADER_ALLOWS, false, 0));

    /**
     * Shared default-limit XINI-level language of version 1.1, with documentation comments, for each script structure
     * by ordinal.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final XiniLanguage[] XINI_DOCS = createDocs();

    /**
     * Default-limit XINI-level languages in which documentation comments and the minor version do not go together,
     * built on first use, by their default-profile options.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final Map<XiniParseOptions, XiniLanguage> XINI_MIXED = new ConcurrentHashMap<>();

    /**
     * Shared XINI-level language for the files of the standard library.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final XiniLanguage XINI_LIBRARY = new XiniLanguage(
            XiniLevel.XINI,
            XiniParseOptions.defaults().withScriptStructure(ScriptStructure.STRUCTURED).withDocComments(true)
                    .withVersionMinor(1),
            buildLibrary(SyntaxLimits.defaults()));

    /**
     * Language level parsed by this instance.
     */
    @NotNull
    private final XiniLevel level;

    /**
     * Immutable parse options represented by the instance.
     */
    @NotNull
    private final XiniParseOptions options;

    /**
     * Configured framework language used for tokenization and tree parsing.
     */
    @NotNull
    private final Language language;

    /**
     * Stores one option set and configured framework language.
     *
     * @param level represented language level
     * @param options immutable parse options
     * @param language configured framework language
     */
    private XiniLanguage(@NotNull final XiniLevel level,
                         @NotNull final XiniParseOptions options,
                         @NotNull final Language language) {
        this.level = level;
        this.options = options;
        this.language = language;
    }

    /**
     * Returns the newest marker major version that this library supports.
     *
     * <p>The value belongs to the library that runs, unlike a constant, which a caller's compiler copies.
     *
     * @return the newest supported major version
     * @since 0.2.0
     */
    @Contract(pure = true)
    public static int versionMajor() {
        return LanguageVersion.MAJOR;
    }

    /**
     * Returns the newest marker minor version that this library supports.
     *
     * @return the newest supported minor version of {@link #versionMajor()}
     * @since 0.2.0
     */
    @Contract(pure = true)
    public static int versionMinor() {
        return LanguageVersion.MINOR;
    }

    /**
     * Returns the shared reference-profile INI language with default limits.
     *
     * @return the shared default INI language
     */
    @NotNull
    @Contract(pure = true)
    public static XiniLanguage ini() {
        return ini(XiniParseOptions.defaults());
    }

    /**
     * Returns an INI-level language configured by explicit options.
     *
     * <p>Default limits reuse one immutable language per profile. Other limits derive a new framework language whose
     * lexer and parser options carry those exact bounds.
     *
     * @param options profile and bounded resource limits
     * @return a configured immutable language
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static XiniLanguage ini(@NotNull final XiniParseOptions options) {
        final XiniParseOptions checked = Objects.requireNonNull(options, "options");
        final XiniLanguage shared = DEFAULTS[checked.profile().ordinal()];
        if (checked.limits().equals(SyntaxLimits.defaults())) {
            return shared;
        }
        final Language derived = shared.language.toBuilder()
                .lexOptions(lexOptions(XiniLexer.ini(checked.profile()), checked.limits()))
                .parseOptions(parseOptions(checked.limits()))
                .build();
        return new XiniLanguage(XiniLevel.INI, checked, derived);
    }

    /**
     * Returns the shared XINI-level language with default options and limits.
     *
     * @return the shared default XINI language
     */
    @NotNull
    @Contract(pure = true)
    public static XiniLanguage xini() {
        return xini(XiniParseOptions.defaults());
    }

    /**
     * Returns a XINI-level language configured by explicit options.
     *
     * <p>The loader profile is retained in {@link #options()} but does not change XINI-level syntax. Default options
     * reuse one shared instance. A non-default limit set derives a framework language with those exact bounds.
     *
     * @param options retained profile and bounded resource limits
     * @return a configured immutable XINI-level language
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static XiniLanguage xini(@NotNull final XiniParseOptions options) {
        final XiniParseOptions checked = Objects.requireNonNull(options, "options");
        if (checked.equals(XiniParseOptions.defaults())) {
            return XINI_DEFAULT;
        }
        if (checked.limits().equals(SyntaxLimits.defaults())) {
            final XiniLanguage shared = shared(checked);
            return checked.equals(shared.options) ? shared
                    : new XiniLanguage(XiniLevel.XINI, checked, shared.language);
        }
        return new XiniLanguage(XiniLevel.XINI, checked,
                buildXini(checked.limits(), checked.scriptStructure(), checked.docComments(), checked.versionMinor()));
    }

    /**
     * Returns the shared XINI-level language with default limits and the grammar that the options choose.
     *
     * @param options options with default limits
     * @return the shared language, whose options name the default profile
     * @since 0.2.0
     */
    @NotNull
    private static XiniLanguage shared(@NotNull final XiniParseOptions options) {
        final ScriptStructure structure = options.scriptStructure();
        if (options.docComments() != options.versionMinor() > 0) {
            final XiniParseOptions key = XiniParseOptions.defaults()
                    .withScriptStructure(structure)
                    .withDocComments(options.docComments())
                    .withVersionMinor(options.versionMinor());
            return XINI_MIXED.computeIfAbsent(key, mixed -> new XiniLanguage(XiniLevel.XINI, mixed,
                    buildXini(mixed.limits(), mixed.scriptStructure(), mixed.docComments(), mixed.versionMinor())));
        }
        if (options.docComments()) {
            return XINI_DOCS[structure.ordinal()];
        }
        return switch (structure) {
            case OPAQUE -> XINI_DEFAULT;
            case STRUCTURED -> XINI_STRUCTURED;
            case WHEN_HEADER_ALLOWS -> XINI_WHEN_HEADER_ALLOWS;
        };
    }

    /**
     * Returns the shared language for the files of the standard library.
     *
     * <p>It parses like {@link #xini(XiniParseOptions)} with default limits, structured scripts and documentation
     * comments, so that {@code ///} lines describe the units and keys of a library file as they do in a file with
     * {@code #xini 1.1}, and additionally
     * accepts the forms that only library files use: {@code #[name]} and {@code #[name(key = "text")]} before a
     * declaration, type parameters with bounds on functions, implementations, types and enumerations, a {@code where}
     * clause behind a function head, functions without a body, types without a right side, constants without a value,
     * constants and {@code mut self} in an implementation, {@code Self}, an implementation for any type, and
     * {@code //!} and {@code #![...]} lines before the first section or key. The declaration forms are accepted
     * inside {@code script { }} only; an attribute before an enumeration variant, a struct field or a parameter is an
     * error, and type parameters on {@code struct} stay reserved. A {@code #![...]} line is accepted only as one
     * complete attribute with nothing but blanks behind it. Every other language instance keeps rejecting them.
     * {@link #options()} does not tell the two apart.
     *
     * @return the shared library language
     * @since 0.2.0
     */
    @NotNull
    @Contract(pure = true)
    public static XiniLanguage library() {
        return XINI_LIBRARY;
    }

    /**
     * Returns a language for an explicit level and option set.
     *
     * @param level language level to parse
     * @param options retained profile and bounded resource limits
     * @return the configured immutable language
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static XiniLanguage of(@NotNull final XiniLevel level, @NotNull final XiniParseOptions options) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(options, "options");
        return switch (level) {
            case INI -> ini(options);
            case XINI -> xini(options);
        };
    }

    /**
     * Resolves the language level from an explicit choice, marker and optional file name.
     *
     * <p>A forced level wins. A well-formed marker selects XINI level, also when its version is not supported. A
     * malformed marker selects it when a digit follows {@code #xini} and its blanks, because such a line gives a
     * version, or when the file is named {@code .xini}; any other such line is the comment it is in an INI file.
     * Without a marker that selects it, the extension decides, and INI level is the default. The marker is
     * scanned even when a forced level wins, so the result can explain an ignored marker. Extension matching folds
     * ASCII {@code A}-{@code Z} only; locale-sensitive Unicode folds do not match.
     *
     * @param text decoded source text
     * @param forced explicit host level, or {@code null}
     * @param name file name or path used for extension detection, or {@code null}
     * @return the immutable resolution result
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static LevelDetection detectLevel(@NotNull final SourceText text,
                                             @Nullable final XiniLevel forced,
                                             @Nullable final String name) {
        Objects.requireNonNull(text, "text");
        final MarkerScan.Marker candidate = MarkerScan.find(text.asString(), text.bomLength() == 0);
        final LevelDetection.MarkerState state;
        final int major;
        final int minor;
        final int start;
        final int end;
        if (candidate == null) {
            state = LevelDetection.MarkerState.NONE;
            major = -1;
            minor = -1;
            start = -1;
            end = -1;
        } else {
            major = candidate.major();
            minor = candidate.minor();
            start = candidate.start();
            end = candidate.end();
            if (major < 0) {
                state = LevelDetection.MarkerState.MALFORMED;
            } else if (major > versionMajor() || (major == versionMajor() && minor > versionMinor())) {
                state = LevelDetection.MarkerState.UNSUPPORTED;
            } else {
                state = LevelDetection.MarkerState.VALID;
            }
        }
        final XiniLevel level;
        final LevelDetection.Reason reason;
        if (forced != null) {
            level = forced;
            reason = LevelDetection.Reason.FORCED;
        } else if (candidate != null
                && (state != LevelDetection.MarkerState.MALFORMED || hasExtension(name, ".xini")
                || MarkerScan.claimsVersion(text.asString(), candidate))) {
            level = XiniLevel.XINI;
            reason = LevelDetection.Reason.MARKER;
        } else if (hasExtension(name, ".xini")) {
            level = XiniLevel.XINI;
            reason = LevelDetection.Reason.EXTENSION;
        } else if (hasExtension(name, ".ini")) {
            level = XiniLevel.INI;
            reason = LevelDetection.Reason.EXTENSION;
        } else {
            level = XiniLevel.INI;
            reason = LevelDetection.Reason.DEFAULT;
        }
        return new LevelDetection(level, reason, state, major, minor, start, end,
                state == LevelDetection.MarkerState.MALFORMED
                        ? MarkerScan.fault(text.asString(), candidate) : null);
    }

    /**
     * Returns the language level parsed by the instance.
     *
     * @return the represented INI or XINI level
     */
    @NotNull
    @Contract(pure = true)
    public XiniLevel level() {
        return this.level;
    }

    /**
     * Returns the immutable profile and limits represented by the instance.
     *
     * @return the immutable option value represented by the instance
     */
    @NotNull
    @Contract(pure = true)
    public XiniParseOptions options() {
        return this.options;
    }

    /**
     * Returns the configured framework language for syntax-tool integrations.
     *
     * <p>Parsing through the returned object applies the same grammar, profile and limits, but it does not run the
     * marker-comment pass that reports {@code XINI0004}, check where documentation comments stand, re-report framework
     * diagnostic codes, or compute XINI's input status. XINI code performs no file reading through this object.
     *
     * @return the immutable framework language
     */
    @NotNull
    @Contract(pure = true)
    public Language language() {
        return this.language;
    }

    /**
     * Parses one caller-owned source unit without cancellation.
     *
     * @param unit source unit to parse
     * @return a lossless tree and sorted diagnostics
     * @throws NullPointerException if {@code unit} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    public XiniParse parse(@NotNull final SourceUnit unit) {
        return this.parse(unit, Cancellation.NONE);
    }

    /**
     * Parses one caller-owned source unit with explicit cancellation.
     *
     * <p>Malformed text returns a tree and diagnostics. Diagnostics are sorted by location with emission order retained
     * for ties. A parse shows at most 100000 errors and 100000 warnings, the first in that order; further ones are
     * replaced by one error {@code AN1101} or one warning {@code AN1102} at the end of the text. The result also
     * classifies complete, empty, open-ended and invalid input according to {@link XiniParse#status()}.
     *
     * @param unit source unit to parse
     * @param cancellation cancellation source checked throughout the operation
     * @return a lossless tree and sorted diagnostics
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    public XiniParse parse(@NotNull final SourceUnit unit, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final TokenBuffer tokens = this.language.tokenize(unit, cancellation);
        final Diagnostics raw = this.language.newDiagnostics();
        final SyntaxTree tree = this.language.parse(tokens, raw, cancellation);
        if (this.level == XiniLevel.INI) {
            this.reportMarkerComments(unit, tokens, raw, cancellation);
        } else {
            if (this.options.docComments()) {
                DocPlacement.check(tokens, tree, raw, cancellation);
            }
            reportFeatureAlias(unit, tokens, tree, raw, cancellation);
        }
        final DiagnosticList rawList = raw.finish();
        final InputStatus status = InputClassifier.classify(
                rawList, tokens, unit.text().length(), cancellation);
        final Diagnostics rewritten = this.language.newDiagnostics();
        FrontendConditions.rewrite(rawList, unit, tokens, tree, this.options.limits(),
                this.language.parseOptions().maxEvents(), rewritten, cancellation);
        final DiagnosticList diagnostics = RecoveryReports.settle(
                rewritten.finish().sortedByLocation(), unit, tokens, cancellation);
        final DiagnosticList placed = MissingPieces.placed(diagnostics, unit.text().asString(), cancellation);
        return new XiniParse(this, unit, tree, this.limited(placed, unit), status);
    }

    /**
     * Returns a bounded summary of the level and loader profile.
     *
     * @return a source-text-free language summary
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        if (this == XINI_LIBRARY) {
            return "XiniLanguage[xini, library]";
        }
        return this.level == XiniLevel.XINI
                ? "XiniLanguage[xini]"
                : "XiniLanguage[ini, profile=" + this.options.profile().id() + ']';
    }

    /**
     * Builds the three default-limit language instances in profile order.
     *
     * @return one language per profile ordinal
     */
    @NotNull
    private static XiniLanguage[] createDefaults() {
        final XiniProfile[] profiles = XiniProfile.values();
        final XiniLanguage[] result = new XiniLanguage[profiles.length];
        for (final XiniProfile profile : profiles) {
            final XiniParseOptions options = XiniParseOptions.defaults().withProfile(profile);
            result[profile.ordinal()] = new XiniLanguage(
                    XiniLevel.INI, options, buildIni(profile, SyntaxLimits.defaults()));
        }
        return result;
    }

    /**
     * Builds the default-limit languages with documentation comments in script-structure order.
     *
     * @return one language per script-structure ordinal
     * @since 0.2.0
     */
    @NotNull
    private static XiniLanguage[] createDocs() {
        final ScriptStructure[] structures = ScriptStructure.values();
        final XiniLanguage[] result = new XiniLanguage[structures.length];
        for (final ScriptStructure structure : structures) {
            result[structure.ordinal()] = new XiniLanguage(XiniLevel.XINI,
                    XiniParseOptions.defaults().withScriptStructure(structure).withDocComments(true)
                            .withVersionMinor(1),
                    buildXini(SyntaxLimits.defaults(), structure, true, 1));
        }
        return result;
    }

    /**
     * Builds one complete INI language from a profile and limits.
     *
     * @param profile loader profile
     * @param limits bounded frontend limits
     * @return the configured immutable framework language
     */
    @NotNull
    private static Language buildIni(@NotNull final XiniProfile profile, @NotNull final SyntaxLimits limits) {
        final XiniLexer lexer = XiniLexer.ini(profile);
        return Language.builder(NAME, XiniKind.VOCABULARY, lexer.lexer())
                .tree(XiniKind.FILE, XiniGrammar.ini(profile), XiniGrammar::file)
                .triviaPolicy(TriviaPolicy.sameLine())
                .codes(XiniSyntaxCodes.class)
                .codes(XiniPathSyntaxCodes.class)
                .lexOptions(lexOptions(lexer, limits))
                .parseOptions(parseOptions(limits))
                .build();
    }

    /**
     * Builds the XINI-level lexer, grammar and diagnostic catalogue.
     *
     * @param limits bounded frontend limits
     * @param structure script-body representation
     * @param docs whether documentation comments are recognized
     * @param minor minor language version whose additions the grammar accepts
     * @return the configured immutable framework language
     */
    @NotNull
    private static Language buildXini(@NotNull final SyntaxLimits limits,
                                      @NotNull final ScriptStructure structure,
                                      final boolean docs, final int minor) {
        final Function<Parser, XiniGrammar> grammar =
                switch (structure) {
                    case OPAQUE -> XiniGrammar.xini(
                            limits.maxConditionalNesting(), limits.maxConditionNesting(), minor);
                    case STRUCTURED -> XiniGrammar.xiniStructured(
                            limits.maxConditionalNesting(), limits.maxConditionNesting(), minor);
                    case WHEN_HEADER_ALLOWS -> XiniGrammar.xiniWhenHeaderAllows(
                            limits.maxConditionalNesting(), limits.maxConditionNesting(), minor);
                };
        return buildXini(limits, docs ? XiniLexer.xiniDocs() : XiniLexer.xini(), grammar);
    }

    /**
     * Builds the language for the files of the standard library.
     *
     * @param limits bounded frontend limits
     * @return the configured immutable framework language
     * @since 0.2.0
     */
    @NotNull
    private static Language buildLibrary(@NotNull final SyntaxLimits limits) {
        return buildXini(limits, XiniLexer.library(),
                XiniGrammar.xiniLibrary(limits.maxConditionalNesting(), limits.maxConditionNesting()));
    }

    /**
     * Combines one XINI-level lexer and grammar with the diagnostic catalogue.
     *
     * @param limits bounded frontend limits
     * @param lexer XINI-level lexer
     * @param grammar factory of the matching grammar
     * @return the configured immutable framework language
     * @since 0.2.0
     */
    @NotNull
    private static Language buildXini(@NotNull final SyntaxLimits limits,
                                      @NotNull final XiniLexer lexer,
                                      @NotNull final Function<Parser, XiniGrammar> grammar) {
        return Language.builder(NAME, XiniKind.VOCABULARY, lexer.lexer())
                .tree(XiniKind.FILE, grammar, XiniGrammar::file)
                .triviaPolicy(TriviaPolicy.sameLine())
                .codes(XiniSyntaxCodes.class)
                .codes(XiniValueSyntaxCodes.class)
                .codes(XiniTypeSyntaxCodes.class)
                .codes(XiniPathSyntaxCodes.class)
                .codes(XiniModifierSyntaxCodes.class)
                .codes(XiniDirectiveCodes.class)
                .codes(XiniScriptSyntaxCodes.class)
                .codes(XiniPreprocessSyntaxCodes.class)
                .codes(XiniDocSyntaxCodes.class)
                .lexOptions(lexOptions(lexer, limits))
                .parseOptions(parseOptions(limits))
                .build();
    }

    /**
     * Maps syntax limits to lexer settings for one configured lexer.
     *
     * @param lexer lexer supplying the initial modes
     * @param limits bounded frontend limits
     * @return immutable lexer settings
     */
    @NotNull
    private static LexOptions lexOptions(@NotNull final XiniLexer lexer, @NotNull final SyntaxLimits limits) {
        return LexOptions.defaults()
                .withInitialModes(lexer.initialModes())
                .withMaxTokens(limits.maxTokens())
                .withMaxModeDepth(limits.maxModeDepth());
    }

    /**
     * Maps syntax limits to parser settings.
     *
     * @param limits bounded frontend limits
     * @return immutable tree-parser settings
     */
    @NotNull
    private static ParseOptions parseOptions(@NotNull final SyntaxLimits limits) {
        return ParseOptions.tree()
                .withFuel(limits.maxParserFuel())
                .withMaxNesting(limits.maxNesting())
                .withRepeatedErrorThreshold(limits.maxRepeatedErrors());
    }

    /**
     * Warns on each {@code #experimental} line of a file whose marker names version 1.1 or later, the first versions
     * in which {@code #feature} exists.
     *
     * <p>The marker is read once per parse: it stands at the start of the text, and reading it again for every comment
     * would cost the length of the first line each time. A line counts when the comment is its first content and it
     * stands neither in a value nor in a script, the places where a directive can stand. The warning carries no fix,
     * because the request needs a feature name and a release line that only the author knows.
     *
     * @param unit parsed source unit
     * @param tokens complete token buffer
     * @param tree parsed tree of the unit
     * @param diagnostics open diagnostic collector
     * @param cancellation cancellation source
     * @since 0.2.0
     */
    private static void reportFeatureAlias(@NotNull final SourceUnit unit,
                                           @NotNull final TokenBuffer tokens,
                                           @NotNull final SyntaxTree tree,
                                           @NotNull final Diagnostics diagnostics,
                                           @NotNull final Cancellation cancellation) {
        final SourceText source = unit.text();
        final String text = source.asString();
        final MarkerScan.Marker marker = MarkerScan.find(text, source.bomLength() == 0);
        if (marker == null || marker.major() < 1 || marker.major() == 1 && marker.minor() < 1) {
            return;
        }
        final List<TextRange> enclosed = new ArrayList<>();
        int visited = 0;
        for (final SyntaxNode node : tree.root().descendants()) {
            if (visited++ % MARKER_POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final SyntaxKind kind = node.kind();
            if (XiniKind.of(kind) == XiniKind.ENTRY || XiniKind.of(kind) == XiniKind.SCRIPT_BLOCK) {
                enclosed.add(node.range());
            }
        }
        int range = 0;
        for (int index = 0; index < tokens.size(); index++) {
            if (index % MARKER_POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            if (XiniKind.of(tokens.kind(index)) != XiniKind.HASH_COMMENT) {
                continue;
            }
            final int start = tokens.start(index);
            final int wordEnd = DirectiveNames.featureAliasEnd(text, start, tokens.end(index));
            if (wordEnd < 0 || !startsLine(text, start)) {
                continue;
            }
            while (range < enclosed.size() && enclosed.get(range).end() <= start) {
                range++;
            }
            if (range < enclosed.size() && enclosed.get(range).start() < start) {
                continue;
            }
            diagnostics.emit(Diagnostic.builder(XiniDirectiveCodes.DIRECTIVE_NEAR_MISS,
                            XiniDirectiveCodes.DIRECTIVE_NEAR_MISS.message(Arg.code("name", "#feature")))
                    .primary(unit.span(start, wordEnd), null)
                    .help("write `#feature experimental <name> for <release line>`")
                    .build());
        }
    }

    /**
     * Tells whether only blanks stand between the start of the line and an offset.
     *
     * @param text decoded source text
     * @param offset offset inside the line
     * @return whether the offset is the first content of its line
     * @since 0.2.0
     */
    private static boolean startsLine(@NotNull final String text, final int offset) {
        int cursor = offset - 1;
        while (cursor >= 0 && (text.charAt(cursor) == ' ' || text.charAt(cursor) == '\t'
                || text.charAt(cursor) == 0xFEFF)) {
            cursor--;
        }
        return cursor < 0 || text.charAt(cursor) == '\n' || text.charAt(cursor) == '\r';
    }

    /**
     * Holds a diagnostic list to the number of errors and warnings that a parse shows.
     *
     * @param diagnostics complete list in the order in which it is shown
     * @param unit parsed source unit, at whose end the reports about the left out ones are placed
     * @return the list itself when it is within the bounds, otherwise its beginning and the reports of the framework
     *         about what is left out, behind everything that is kept
     * @since 0.2.0
     */
    @NotNull
    private DiagnosticList limited(@NotNull final DiagnosticList diagnostics,
                                   @NotNull final SourceUnit unit) {
        if (diagnostics.size() <= DIAGNOSTIC_LIMIT) {
            return diagnostics;
        }
        final Diagnostics bounded = Diagnostics.create(this.language.newDiagnostics().policy().toBuilder()
                .errorLimit(DIAGNOSTIC_LIMIT)
                .warningLimit(DIAGNOSTIC_LIMIT)
                .build());
        bounded.emitAll(diagnostics);
        // every diagnostic of a parse has a place, and the callers rely on it and on the order of the places; the
        // framework puts its report where the limit was passed, so it moves behind everything that is kept
        final int end = unit.text().length();
        final List<Diagnostic> kept = new ArrayList<>();
        final List<Diagnostic> leftOut = new ArrayList<>();
        for (final Diagnostic diagnostic : bounded.finish()) {
            if (diagnostic.anchorSpan() != null) {
                kept.add(diagnostic);
            } else {
                leftOut.add(diagnostic.withLabel(Label.primary(unit.span(end, end))));
            }
        }
        kept.addAll(leftOut);
        return DiagnosticList.of(kept);
    }

    /**
     * Reports marker-like hash comments outside the effective marker position.
     *
     * @param unit parsed source unit
     * @param tokens complete token buffer
     * @param diagnostics open diagnostic collector
     * @param cancellation cancellation source
     */
    private void reportMarkerComments(@NotNull final SourceUnit unit,
                                      @NotNull final TokenBuffer tokens,
                                      @NotNull final Diagnostics diagnostics,
                                      @NotNull final Cancellation cancellation) {
        final SourceText source = unit.text();
        final String text = source.asString();
        final int position = MarkerScan.position(text, source.bomLength() == 0);
        for (int index = 0; index < tokens.size(); index++) {
            if (index % MARKER_POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            if (XiniKind.of(tokens.kind(index)) == XiniKind.HASH_COMMENT
                    && tokens.start(index) != position
                    && MarkerScan.isMarkerLine(text, tokens.start(index), tokens.end(index))) {
                final int line = source.lines().lineOf(tokens.start(index)) + 1;
                final Diagnostic diagnostic = Diagnostic.builder(XiniSyntaxCodes.MARKER_IS_COMMENT,
                                XiniSyntaxCodes.MARKER_IS_COMMENT.message(Arg.number("line", line)))
                        .label(Label.primary(tokens.span(index))).build();
                diagnostics.emit(diagnostic);
            }
        }
    }

    /**
     * Tests a suffix using an ASCII-only case fold.
     *
     * @param name optional file name or path
     * @param suffix lower-case ASCII suffix
     * @return {@code true} when the complete name ends with the suffix under the ASCII fold
     */
    private static boolean hasExtension(@Nullable final String name, @NotNull final String suffix) {
        if (name == null || name.length() < suffix.length()) {
            return false;
        }
        final int offset = name.length() - suffix.length();
        for (int index = 0; index < suffix.length(); index++) {
            char actual = name.charAt(offset + index);
            if (actual >= 'A' && actual <= 'Z') {
                actual = (char) (actual + ('a' - 'A'));
            }
            if (actual != suffix.charAt(index)) {
                return false;
            }
        }
        return true;
    }
}
