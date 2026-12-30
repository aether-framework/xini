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
import de.splatgames.aether.nodes.diagnostic.EditDistance;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.diagnostic.ModifierHelp;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniModifierSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPathSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPreprocessSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lifecycle.FeatureTable;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.BitSet;
import java.util.Objects;
import java.util.Set;

/**
 * Implements the line-oriented XINI configuration-item grammar.
 *
 * <p>Contextual modifiers are remapped while entries, section headers and unit declarations retain paths, annotations
 * and structured values. Recovery consumes through the current physical line, except that composite values and unit
 * lists own their lexically bracketed region. Every continuing loop proves progress through the event parser.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("EnumOrdinal")
final class ItemRules extends ParserBase<XiniKind> {

    /**
     * Keeps every script body opaque.
     */
    static final int SCRIPTS_OPAQUE = 0;

    /**
     * Structures every script body.
     */
    static final int SCRIPTS_STRUCTURED = 1;

    /**
     * Structures script bodies only after a direct, valid {@code #scripts allow} header request.
     */
    static final int SCRIPTS_WHEN_HEADER_ALLOWS = 2;

    /**
     * Structures every script body and accepts the declaration forms of library files.
     *
     * @since 0.2.0
     */
    static final int SCRIPTS_LIBRARY = 3;

    /**
     * Words that begin a script item, which a line without a key is more likely to be than a value without {@code =}.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final Set<String> SCRIPT_WORDS = Set.of("check", "const", "enum", "fn", "let", "pub", "script",
            "struct", "type", "unit", "use");

    /**
     * Shared physical-line and diagnostic state.
     */
    @NotNull
    private final LineContext line;

    /**
     * Type-annotation rules over the same parser.
     */
    @NotNull
    private final TypeRules types;

    /**
     * Opaque script-form rules over the same parser.
     */
    @NotNull
    private final ScriptFormRules scripts;

    /**
     * Value rules over the same parser.
     */
    @NotNull
    private final ValueRules values;

    /**
     * Directive-line rules over the same parser.
     */
    @NotNull
    private final DirectiveRules directives;

    /**
     * Structured expression and item rules retained until a conditional script mode is decided.
     */
    @NotNull
    private final ExpressionRules expressions;

    /**
     * Script-structure mode selected by the grammar factory.
     */
    private final int scriptMode;

    /**
     * Whether the conditional script mode has crossed the header boundary.
     */
    private boolean scriptModeDecided;

    /**
     * Whether the first decisive header event accepted {@code #scripts allow}.
     */
    private boolean headerAllowsScripts;

    /**
     * Whether a header event has already prevented a later directive from granting structure.
     */
    private boolean headerRequestDecided;

    /**
     * Leading-header rules and the resulting body boundary.
     */
    @NotNull
    private final HeaderRules header;

    /**
     * Unit-declaration rules over the same parser.
     */
    @NotNull
    private final UnitRules units;

    /**
     * Raw index of the first significant token of the first section line, or {@code -1} before it.
     */
    private int firstSection = -1;

    /**
     * Bit mask of known modifier kinds already seen on the current line.
     */
    private int seenModifiers;

    /**
     * Whether a modifier argument on the current line already has an unterminated lexer diagnostic.
     */
    private boolean modifierUnterminated;

    /**
     * Maximum number of open conditional groups.
     */
    private final int maxConditionalNesting;

    /**
     * Number of accepted groups currently open.
     */
    private int depth;

    /**
     * Number of refused over-limit groups not yet closed.
     */
    private int skipped;

    /**
     * Group-end indexes for which the undetermined-section diagnostic was reported.
     */
    @NotNull
    private final BitSet reportedFor = new BitSet();

    /**
     * Opener index of the outermost currently open group.
     */
    private int outermost = -1;

    /**
     * Creates XINI item rules over one event parser.
     *
     * @param parser parser to drive
     * @param maxConditionalNesting maximum number of open conditional groups
     * @param maxConditionNesting maximum parenthesis and prefix nesting in a condition
     * @param scriptMode one of the package script-mode constants
     * @param minor minor language version whose additions the source may use
     * @param features table the {@code #feature} lines are checked against
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code scriptMode} is not a declared mode
     */
    ItemRules(@NotNull final Parser parser, final int maxConditionalNesting, final int maxConditionNesting,
              final int scriptMode, final int minor, @NotNull final FeatureTable features) {
        super(Objects.requireNonNull(parser, "parser"), XiniKind.KINDS);
        if (scriptMode < SCRIPTS_OPAQUE || scriptMode > SCRIPTS_LIBRARY) {
            throw new IllegalArgumentException("unknown script mode: " + scriptMode);
        }
        this.maxConditionalNesting = maxConditionalNesting;
        this.scriptMode = scriptMode;
        this.line = new LineContext(parser, scriptMode == SCRIPTS_LIBRARY, minor);
        this.types = new TypeRules(parser, this.line);
        this.scripts = new ScriptFormRules(parser, this.line);
        this.values = new ValueRules(parser, this.line, this.scripts);
        this.expressions = new ExpressionRules(parser, this.line, maxConditionNesting,
                scriptMode == SCRIPTS_LIBRARY);
        this.directives = new DirectiveRules(parser, this.line, this.expressions, features);
        if (scriptMode == SCRIPTS_STRUCTURED || scriptMode == SCRIPTS_LIBRARY) {
            this.scripts.structure(this.expressions);
            this.scriptModeDecided = true;
        } else if (scriptMode == SCRIPTS_OPAQUE) {
            this.scriptModeDecided = true;
        }
        this.header = new HeaderRules(parser);
        this.units = new UnitRules(parser, this.line, this.types, this.scripts);
    }

    /**
     * Parses every file line into its header, root section, named sections and conditional containers.
     */
    void file() {
        if (!this.atEof() && this.header.headerEnd() > this.line.index()
                && XiniKindSets.DIRECTIVE_KEYWORDS.contains(this.line.kindAt(this.line.index()).kind())) {
            this.push(HEADER, this.open());
        }
        while (!this.atEof()) {
            final int before = this.parser().position();
            final int index = this.line.index();
            final XiniKind kind = this.line.kindAt(index);
            if (this.top >= 0 && this.kinds[this.top] == HEADER && index >= this.header.headerEnd()) {
                this.complete(this.markers[this.top], XiniKind.HEADER);
                this.top--;
            }
            this.decideScriptMode(index);
            if (isOpener(kind)) {
                if (this.inHeader()) {
                    this.rejectHeaderRequest();
                }
                this.opener(index);
            } else if (this.isCloser(kind)) {
                if (this.depth > 0 && this.skipped == 0) {
                    this.closer(index, kind);
                } else {
                    if (this.inHeader()) {
                        this.rejectHeaderRequest();
                    }
                    this.strayCloser(kind);
                }
            } else if (XiniKindSets.DIRECTIVE_KEYWORDS.contains(kind.kind())) {
                this.ensureContainer();
                final boolean directHeader = this.inHeader();
                final XiniKind directive = this.directives.line(
                        this.header.boundary(), this.header.markerIndex());
                this.observeHeaderDirective(directHeader, directive);
            } else if (this.line.sectionLine()) {
                if (this.top >= 0 && this.kinds[this.top] == SECTION) {
                    this.complete(this.markers[this.top], this.root[this.top] ? XiniKind.ROOT_SECTION
                            : XiniKind.SECTION);
                    this.top--;
                }
                if (this.top >= 0 && this.kinds[this.top] == BRANCH) {
                    this.sections[this.top - 1] = true;
                }
                final Marker section = this.open();
                this.sectionHeaderLine();
                this.push(SECTION, section);
            } else {
                this.ensureContainer();
                if (this.undetermined[this.top] && this.reportUndetermined(this.undeterminedAt[this.top])) {
                    this.line.beginLine();
                    this.line.report(Diagnostic.builder(XiniPreprocessSyntaxCodes.UNDETERMINED_SECTION,
                                    XiniPreprocessSyntaxCodes.UNDETERMINED_SECTION.message())
                            .label(Label.primary(this.line.span(index)))
                            .secondary(this.line.span(this.undeterminedAt[this.top]),
                                    "the section is undetermined after this group")
                            .help("repeat the section header after `#endif`")
                            .build());
                }
                this.entryLine();
            }
            this.parser().requireAdvanced(before);
        }
        this.decideScriptMode(this.parser().tokens().size());
        boolean unclosed = false;
        while (this.top >= 0) {
            final int kind = this.kinds[this.top];
            if (kind == GROUP && !unclosed && !this.line.truncated()) {
                unclosed = true;
                final int opener = this.openers[this.top];
                this.line.beginLine();
                final Diagnostic.Builder builder = Diagnostic.builder(XiniPreprocessSyntaxCodes.UNCLOSED_GROUP,
                                XiniPreprocessSyntaxCodes.UNCLOSED_GROUP.message(
                                        Arg.code("name", this.line.kindAt(opener).spec().fixedText())))
                        .label(Label.primary(this.line.span(opener)));
                this.line.report(this.outermost != opener
                        ? builder.secondary(this.line.span(this.outermost), "the outermost open group starts here")
                        .build() : builder.build());
            }
            this.complete(this.markers[this.top], kind == HEADER ? XiniKind.HEADER
                    : kind == GROUP ? XiniKind.CONDITIONAL_GROUP
                    : kind == BRANCH ? this.branchKinds[this.top]
                    : this.root[this.top] ? XiniKind.ROOT_SECTION : XiniKind.SECTION);
            this.top--;
        }
    }

    /**
     * Finalizes conditional script structure when parsing reaches the content boundary.
     *
     * @param index current raw significant-token index
     */
    private void decideScriptMode(final int index) {
        if (this.scriptMode != SCRIPTS_WHEN_HEADER_ALLOWS || this.scriptModeDecided
                || index < this.header.headerEnd()) {
            return;
        }
        this.scriptModeDecided = true;
        if (this.headerAllowsScripts) {
            this.scripts.structure(this.expressions);
        }
    }

    /**
     * Prevents a later header directive from granting structured scripts.
     */
    private void rejectHeaderRequest() {
        if (this.scriptMode == SCRIPTS_WHEN_HEADER_ALLOWS && !this.headerRequestDecided) {
            this.headerRequestDecided = true;
            this.headerAllowsScripts = false;
        }
    }

    /**
     * Records a decisive direct header directive for conditional script structure.
     *
     * @param directHeader whether the directive is a direct child of the leading header
     * @param directive completed directive kind or {@link XiniKind#ERROR}
     */
    private void observeHeaderDirective(final boolean directHeader, @NotNull final XiniKind directive) {
        if (this.scriptMode != SCRIPTS_WHEN_HEADER_ALLOWS || this.headerRequestDecided || !directHeader) {
            return;
        }
        if (directive == XiniKind.SCRIPTS_DIRECTIVE) {
            this.headerRequestDecided = true;
            this.headerAllowsScripts = this.directives.acceptedAllow();
        } else if (directive == XiniKind.ERROR) {
            this.rejectHeaderRequest();
        }
    }

    /**
     * Reports whether the active container is the direct leading header.
     *
     * @return whether the stack top is the header container
     */
    private boolean inHeader() {
        return this.top >= 0 && this.kinds[this.top] == HEADER;
    }

    /**

     * Container tag for the leading directive header.

     */
    private static final int HEADER = 0;
    /**
     * Container tag for root and named sections.
     */
    private static final int SECTION = 1;
    /**
     * Container tag for a complete conditional group.
     */
    private static final int GROUP = 2;
    /**
     * Container tag for one conditional branch.
     */
    private static final int BRANCH = 3;

    /**

     * Index of the top container stack entry, or {@code -1} when empty.

     */
    private int top = -1;
    /**
     * Container tags by stack index.
     */
    @NotNull
    private int[] kinds = new int[8];
    /**
     * Open event markers by stack index.
     */
    @NotNull
    private Marker[] markers = new Marker[8];
    /**
     * Whether a section stack entry represents the root section.
     */
    @NotNull
    private boolean[] root = new boolean[8];
    /**
     * Whether entries in a container currently have no determined section.
     */
    @NotNull
    private boolean[] undetermined = new boolean[8];
    /**
     * Group-end indexes that caused undetermined section state.
     */
    @NotNull
    private int[] undeterminedAt = new int[8];
    /**
     * Opener token indexes for group stack entries.
     */
    @NotNull
    private int[] openers = new int[8];
    /**
     * Whether a group contains a section header in any branch.
     */
    @NotNull
    private boolean[] sections = new boolean[8];
    /**
     * Whether a group already contains an else branch.
     */
    @NotNull
    private boolean[] elseSeen = new boolean[8];
    /**
     * Concrete node kinds for branch stack entries.
     */
    @NotNull
    private XiniKind[] branchKinds = new XiniKind[8];

    /**
     * Pushes and initializes one container, growing the parallel arrays when required.
     *
     * @param kind internal container tag
     * @param marker open event marker
     */
    private void push(final int kind, @NotNull final Marker marker) {
        this.top++;
        if (this.top == this.kinds.length) {
            final int size = this.top * 2;
            this.kinds = java.util.Arrays.copyOf(this.kinds, size);
            this.markers = java.util.Arrays.copyOf(this.markers, size);
            this.root = java.util.Arrays.copyOf(this.root, size);
            this.undetermined = java.util.Arrays.copyOf(this.undetermined, size);
            this.undeterminedAt = java.util.Arrays.copyOf(this.undeterminedAt, size);
            this.openers = java.util.Arrays.copyOf(this.openers, size);
            this.sections = java.util.Arrays.copyOf(this.sections, size);
            this.elseSeen = java.util.Arrays.copyOf(this.elseSeen, size);
            this.branchKinds = java.util.Arrays.copyOf(this.branchKinds, size);
        }
        this.kinds[this.top] = kind;
        this.markers[this.top] = marker;
        this.root[this.top] = false;
        this.undetermined[this.top] = false;
        this.undeterminedAt[this.top] = -1;
        this.sections[this.top] = false;
        this.elseSeen[this.top] = false;
    }

    /**
     * Opens a root-section container when no structural container exists.
     */
    private void ensureContainer() {
        if (this.top < 0) {
            this.push(SECTION, this.open());
            this.root[this.top] = true;
        }
    }

    /**
     * Remembers one group end and reports whether it has not already caused a diagnostic.
     *
     * @param groupEnd raw index of the group closing directive
     * @return whether the caller must report the undetermined section
     */
    private boolean reportUndetermined(final int groupEnd) {
        if (this.reportedFor.get(groupEnd)) {
            return false;
        }
        this.reportedFor.set(groupEnd);
        return true;
    }

    /**
     * Opens an accepted group and first branch, or retains an over-limit opener as recovery syntax.
     *
     * @param index raw index of the opener keyword
     */
    private void opener(final int index) {
        this.ensureContainer();
        if (this.skipped > 0 || this.depth == this.maxConditionalNesting) {
            if (this.skipped == 0) {
                this.line.beginLine();
                this.line.report(XiniPreprocessSyntaxCodes.GROUPS_TOO_DEEP,
                        XiniPreprocessSyntaxCodes.GROUPS_TOO_DEEP.message(
                                Arg.number("limit", this.maxConditionalNesting)), this.line.span(index));
            }
            this.skipped++;
            this.directives.conditionalLine(true, true);
            return;
        }
        final boolean inherited = this.undetermined[this.top];
        final int inheritedAt = this.undeterminedAt[this.top];
        if (this.depth == 0) {
            this.outermost = index;
        }
        this.depth++;
        this.directives.groupDepth(this.depth);
        this.push(GROUP, this.open());
        this.openers[this.top] = index;
        this.undetermined[this.top] = inherited;
        this.undeterminedAt[this.top] = inheritedAt;
        this.push(BRANCH, this.open());
        this.branchKinds[this.top] = XiniKind.IF_BRANCH;
        this.undetermined[this.top] = inherited;
        this.undeterminedAt[this.top] = inheritedAt;
        this.directives.conditionalLine(false, false);
    }

    /**
     * Closes the active branch or group and propagates section uncertainty.
     *
     * @param index raw index of the branch or closer keyword
     * @param kind keyword kind
     */
    private void closer(final int index, @NotNull final XiniKind kind) {
        if (this.kinds[this.top] == SECTION) {
            this.complete(this.markers[this.top], XiniKind.SECTION);
            this.top--;
        }
        this.complete(this.markers[this.top], this.branchKinds[this.top]);
        this.top--;
        final int group = this.top;
        if (kind == XiniKind.KW_ENDIF) {
            this.directives.conditionalLine(false, false);
            this.complete(this.markers[group], XiniKind.CONDITIONAL_GROUP);
            this.top--;
            this.depth--;
            this.directives.groupDepth(this.depth);
            if (this.sections[group]) {
                this.undetermined[this.top] = true;
                this.undeterminedAt[this.top] = index;
                if (this.kinds[this.top] == BRANCH) {
                    this.sections[this.top - 1] = true;
                }
            }
            return;
        }
        final boolean late = this.elseSeen[group];
        if (late) {
            this.line.beginLine();
            this.line.report(XiniPreprocessSyntaxCodes.BRANCH_AFTER_ELSE,
                    XiniPreprocessSyntaxCodes.BRANCH_AFTER_ELSE.message(
                            Arg.code("name", kind.spec().fixedText())), this.line.span(index));
        }
        if (kind == XiniKind.KW_ELSE) {
            this.elseSeen[group] = true;
        }
        this.push(BRANCH, this.open());
        this.branchKinds[this.top] = kind == XiniKind.KW_ELSE ? XiniKind.ELSE_BRANCH : XiniKind.ELIF_BRANCH;
        this.undetermined[this.top] = this.undetermined[group];
        this.undeterminedAt[this.top] = this.undeterminedAt[group];
        this.directives.conditionalLine(late, false);
    }

    /**
     * Parses one section header line and leaves following entries to the file loop.
     */
    private void sectionHeaderLine() {
        final Marker header = this.open();
        this.line.beginLine();
        if (this.firstSection < 0) {
            this.firstSection = this.line.index();
        }
        this.seenModifiers = 0;
        this.modifierUnterminated = false;
        final Marker modifiers = this.open();
        final int modifierStart = this.parser().position();
        while (this.line.onLine() && this.here() != XiniKind.L_BRACKET) {
            final int before = this.parser().position();
            if (this.here() == XiniKind.KEY_TEXT) {
                this.modifier(Integer.MAX_VALUE);
            } else {
                final Marker error = this.open();
                if (this.parser().position() == modifierStart
                        && this.line.text(this.line.index()).startsWith("@")) {
                    this.line.report(XiniSyntaxCodes.RESERVED_ANNOTATION,
                            XiniSyntaxCodes.RESERVED_ANNOTATION.message(), this.line.span(this.line.index()));
                } else {
                    this.line.reportStray("a modifier or opening bracket");
                }
                this.bump();
                this.complete(error, XiniKind.ERROR);
            }
            this.parser().requireAdvanced(before);
        }
        if (this.parser().position() == modifierStart) {
            modifiers.abandon();
        } else {
            this.complete(modifiers, XiniKind.MODIFIER_LIST);
        }
        if (this.line.onLine() && this.here() == XiniKind.L_BRACKET) {
            this.header();
        }
        this.restOfLine();
        this.complete(header, XiniKind.SECTION_HEADER);
    }

    /**
     * Parses one bracketed section path and its reserved forms.
     */
    private void header() {
        final int open = this.line.index();
        this.bump();
        if (this.line.onLine() && this.here() == XiniKind.L_BRACKET) {
            this.line.report(XiniPathSyntaxCodes.SECTION_ARRAY,
                    XiniPathSyntaxCodes.SECTION_ARRAY.message(), this.line.span(open, this.line.index()));
            this.errorToLineEnd();
            return;
        }
        final Marker path = this.open();
        final int pathStart = this.parser().position();
        PathResult result;
        if (this.line.onLine() && this.here() == XiniKind.DOT) {
            this.line.report(XiniPathSyntaxCodes.RELATIVE_SECTION,
                    XiniPathSyntaxCodes.RELATIVE_SECTION.message(), this.line.span(this.line.index()));
            final Marker error = this.open();
            boolean unterminated = false;
            while (this.line.onLine() && this.here() != XiniKind.R_BRACKET) {
                unterminated |= (this.line.flags() & TokenFlags.UNTERMINATED) != 0;
                this.bump();
            }
            this.complete(error, XiniKind.ERROR);
            result = new PathResult(-1, -1, 0, unterminated);
        } else {
            result = this.pathLoop(true);
            if (this.line.onLine() && this.here() != XiniKind.R_BRACKET) {
                final XiniKind unexpected = this.here();
                if (result.segments() == 1
                        && result.first() >= 0
                        && this.line.kindAt(result.first()) == XiniKind.SECTION_TEXT
                        && (unexpected == XiniKind.STRING || unexpected == XiniKind.RAW_STRING)
                        && this.line.nextKindOnLine() == XiniKind.R_BRACKET) {
                    final String form = '[' + this.line.excerpt(result.first(), result.first()) + "."
                            + this.line.excerpt(this.line.index(), this.line.index()) + ']';
                    this.line.report(XiniPathSyntaxCodes.QUALIFIED_SECTION,
                            XiniPathSyntaxCodes.QUALIFIED_SECTION.message(Arg.code("form", form)),
                            this.line.span(this.line.index()));
                } else if (isSegment(unexpected, true)) {
                    this.line.reportExpected("`.` or `]`");
                } else {
                    this.line.reportStray("`]`");
                }
                final Marker error = this.open();
                boolean unterminated = false;
                while (this.line.onLine() && this.here() != XiniKind.R_BRACKET) {
                    unterminated |= (this.line.flags() & TokenFlags.UNTERMINATED) != 0;
                    this.bump();
                }
                this.complete(error, XiniKind.ERROR);
                result = new PathResult(result.first(), result.last(), result.segments(),
                        result.unterminated() || unterminated);
            }
        }
        if (this.parser().position() == pathStart) {
            path.abandon();
        } else {
            this.complete(path, XiniKind.SECTION_PATH);
        }
        if (this.line.onLine() && this.here() == XiniKind.R_BRACKET) {
            if (result.segments() == 0 && this.parser().position() == pathStart) {
                this.line.report(XiniPathSyntaxCodes.EMPTY_PATH_SEGMENT,
                        XiniPathSyntaxCodes.EMPTY_PATH_SEGMENT.message(),
                        this.line.span(open, this.line.index()));
            }
            this.bump();
            if (this.line.onLine() && this.here() == XiniKind.STRAY_TEXT) {
                final Marker error = this.open();
                if (!this.line.flagged()) {
                    final boolean block = this.line.text(this.line.index()).startsWith("{");
                    this.line.report(block ? XiniPathSyntaxCodes.SECTION_BLOCK
                                    : XiniSyntaxCodes.TEXT_AFTER_SECTION_HEADER,
                            block ? XiniPathSyntaxCodes.SECTION_BLOCK.message()
                                    : XiniSyntaxCodes.TEXT_AFTER_SECTION_HEADER.message(),
                            this.line.span(this.line.index()));
                }
                this.bump();
                this.complete(error, XiniKind.ERROR);
            }
        } else if (!result.unterminated()
                && !(this.line.onLine() && this.line.flagged()) && !this.line.truncatedHere()) {
            this.line.report(XiniSyntaxCodes.UNCLOSED_SECTION_HEADER,
                    XiniSyntaxCodes.UNCLOSED_SECTION_HEADER.message(), this.line.span(open));
        }
    }

    /**
     * Parses a closer without an accepted open group as recovery syntax.
     *
     * @param kind closer keyword kind
     */
    private void strayCloser(@NotNull final XiniKind kind) {
        this.ensureContainer();
        if (this.skipped > 0) {
            if (kind == XiniKind.KW_ENDIF) {
                this.skipped--;
            }
        } else {
            this.line.beginLine();
            this.line.report(XiniPreprocessSyntaxCodes.BRANCH_WITHOUT_OPENER,
                    XiniPreprocessSyntaxCodes.BRANCH_WITHOUT_OPENER.message(
                            Arg.code("name", kind.spec().fixedText())), this.line.span(this.line.index()));
        }
        this.directives.conditionalLine(true, true);
    }

    /**
     * Tests conditional group opener keywords.
     *
     * @param kind token kind
     * @return whether the token opens a group
     */
    private static boolean isOpener(@NotNull final XiniKind kind) {
        return kind == XiniKind.KW_IF || kind == XiniKind.KW_IFDEF || kind == XiniKind.KW_IFNDEF;
    }

    /**
     * Tests conditional branch and closer keywords.
     *
     * <p>{@code #elifdef} and {@code #elifndef} continue a group from language version 1.1 on; below it they are
     * reserved directives.
     *
     * @param kind token kind
     * @return whether the token continues or closes a group
     */
    private boolean isCloser(@NotNull final XiniKind kind) {
        return kind == XiniKind.KW_ELIF || kind == XiniKind.KW_ELSE || kind == XiniKind.KW_ENDIF
                || (kind == XiniKind.KW_ELIFDEF || kind == XiniKind.KW_ELIFNDEF) && this.line.versionOneOne();
    }

    /**
     * Parses one entry line with contextual modifiers, path, annotation and value.
     */
    private void entryLine() {
        this.line.beginLine();
        this.seenModifiers = 0;
        this.modifierUnterminated = false;
        final int keyword = this.scripts.itemKeywordOnLine();
        if (keyword >= 0) {
            this.scriptItem(keyword);
            return;
        }
        final int unit = this.units.keywordOnLine();
        if (unit >= 0) {
            this.unitItem(unit);
            return;
        }
        if (this.units.incompletePublicDeclarationOnLine()) {
            this.errorToLineEnd();
            return;
        }
        final Marker entry = this.open();
        final Marker modifiers = this.open();
        final int modifierStart = this.parser().position();
        while (this.line.onLine() && this.here() == XiniKind.KEY_TEXT) {
            final XiniKind next = this.line.nextKindOnLine();
            if (next != XiniKind.KEY_TEXT && next != XiniKind.STRING && next != XiniKind.RAW_STRING
                    && next != XiniKind.L_PAREN) {
                break;
            }
            final int before = this.parser().position();
            this.modifier(Integer.MAX_VALUE);
            this.parser().requireAdvanced(before);
        }
        final boolean hadModifiers = this.parser().position() != modifierStart;
        if (hadModifiers) {
            this.complete(modifiers, XiniKind.MODIFIER_LIST);
        } else {
            modifiers.abandon();
        }
        final boolean stray = this.line.onLine() && this.here() == XiniKind.STRAY_TEXT;
        // the lexer has reported a malformed token, which says nothing about the line
        final boolean explained = stray && !this.line.flagged();
        if (stray) {
            if (!hadModifiers && !this.line.flagged() && this.line.text(this.line.index()).startsWith("@")) {
                this.line.report(XiniSyntaxCodes.RESERVED_ANNOTATION,
                        XiniSyntaxCodes.RESERVED_ANNOTATION.message(), this.line.span(this.line.index()));
                while (this.line.onLine() && this.here() != XiniKind.EQUALS) {
                    this.bump();
                }
                if (this.line.onLine() && this.here() == XiniKind.EQUALS) {
                    this.bump();
                    this.values.value();
                }
                this.restOfLine();
                this.complete(entry, XiniKind.ERROR);
                return;
            }
            final Marker error = this.open();
            if (!hadModifiers && !this.line.flagged() && this.line.text(this.line.index()).startsWith("//")) {
                final Diagnostic diagnostic = Diagnostic.builder(XiniSyntaxCodes.INVALID_NAME_CHARACTER,
                                XiniSyntaxCodes.INVALID_NAME_CHARACTER.message(Arg.code("char", "/")))
                        .payload(this.line.strayLine())
                        .label(Label.primary(this.line.span(this.line.index())))
                        .help("comments outside scripts start with `#` or `;`")
                        .build();
                this.line.report(this.line.startsDocLine()
                        ? diagnostic.toBuilder().help("documentation comments need `#xini 1.1`").build() : diagnostic);
            } else {
                this.line.reportStray("a key", this.line.strayLine());
            }
            do {
                this.bump();
            } while (this.line.onLine() && this.here() == XiniKind.STRAY_TEXT);
            this.complete(error, XiniKind.ERROR);
        }
        PathResult path = PathResult.NONE;
        boolean key = false;
        if (this.line.onLine()) {
            final XiniKind kind = this.here();
            if (isSegment(kind, false) || kind == XiniKind.DOT) {
                final Marker keyPath = this.open();
                path = this.pathLoop(false);
                this.complete(keyPath, XiniKind.KEY_PATH);
                key = true;
            } else if (kind == XiniKind.EQUALS || kind == XiniKind.COLON) {
                final String delimiter = kind == XiniKind.EQUALS ? "=" : ":";
                this.line.report(XiniSyntaxCodes.EMPTY_KEY,
                        XiniSyntaxCodes.EMPTY_KEY.message(Arg.code("delimiter", delimiter)),
                        this.line.span(this.line.index()));
            } else {
                this.line.reportExpected(hadModifiers ? "a key" : "a section, an entry or a comment");
            }
        } else if (!this.modifierUnterminated && !explained) {
            // text that cannot stand here is one mistake, and that nothing follows it is no second one
            this.line.reportExpected(hadModifiers ? "a key" : "a section, an entry or a comment");
        }
        boolean junk = false;
        if (this.line.onLine() && this.here() != XiniKind.COLON && this.here() != XiniKind.EQUALS) {
            junk = true;
            this.line.reportStray("`:` or `=`");
            final Marker error = this.open();
            while (this.line.onLine() && this.here() != XiniKind.COLON && this.here() != XiniKind.EQUALS) {
                this.bump();
            }
            this.complete(error, XiniKind.ERROR);
        }
        boolean delimiter = false;
        if (this.line.onLine() && this.here() == XiniKind.COLON) {
            this.types.annotation();
            delimiter = true;
        }
        if (this.line.onLine() && this.here() == XiniKind.EQUALS) {
            this.bump();
            this.values.value();
            delimiter = true;
        }
        if (key && !path.unterminated() && !delimiter && !junk && !this.hasModifier(XiniKind.REQUIRED)) {
            this.line.report(XiniSyntaxCodes.MISSING_DELIMITER,
                    XiniSyntaxCodes.MISSING_DELIMITER.message(
                            Arg.code("key", this.line.excerpt(path.first(), path.last()))),
                    this.line.span(path.first(), path.last()));
        }
        this.restOfLine();
        this.complete(entry, key || delimiter ? XiniKind.ENTRY : XiniKind.ERROR);
    }

    /**
     * Parses one lexer-delimited function, check or script-block item.
     *
     * @param keyword raw token index of the contextual item keyword
     */
    private void scriptItem(final int keyword) {
        final Marker item = this.open();
        final Marker modifiers = this.open();
        final int modifierStart = this.parser().position();
        while (this.line.onLine() && this.line.index() < keyword && this.here() == XiniKind.KEY_TEXT
                && modifierKind(this.line.text(this.line.index())) != null) {
            final int before = this.parser().position();
            this.modifier(keyword);
            this.parser().requireAdvanced(before);
        }
        if (this.parser().position() == modifierStart) {
            modifiers.abandon();
        } else {
            this.complete(modifiers, XiniKind.MODIFIER_LIST);
        }
        if (this.line.onLine() && this.line.index() < keyword
                && this.here() == XiniKind.KEY_TEXT
                && this.line.text(this.line.index()).equals("mut")
                && this.line.nextOnLine(this.line.index()) == keyword
                && this.line.kindAt(keyword) == XiniKind.KW_FN) {
            this.parser().bumpRemap(XiniKind.KW_MUT.kind());
        }
        if (this.line.onLine() && this.line.index() < keyword) {
            final Marker error = this.open();
            this.line.reportStray("`fn`, `check` or `script`");
            do {
                this.bump();
            } while (this.line.onLine() && this.line.index() < keyword);
            this.complete(error, XiniKind.ERROR);
        }
        final XiniKind keywordKind = this.line.kindAt(keyword);
        this.scripts.item(item, keyword);
        this.restOfLine();
        final XiniKind node = switch (keywordKind) {
            case KW_FN -> XiniKind.FN_ITEM;
            case KW_CHECK -> XiniKind.CHECK_ITEM;
            case KW_SCRIPT -> XiniKind.SCRIPT_BLOCK;
            default -> XiniKind.ERROR;
        };
        this.complete(item, node);
    }

    /**
     * Parses one lexer-committed unit declaration and its preceding known modifiers.
     *
     * @param keyword raw token index of the unit keyword
     */
    private void unitItem(final int keyword) {
        final Marker item = this.open();
        final Marker modifiers = this.open();
        final int modifierStart = this.parser().position();
        final int modifierLimit = this.unitModifierLimit(keyword);
        while (this.line.onLine() && this.line.index() < modifierLimit && this.here() == XiniKind.KEY_TEXT
                && modifierKind(this.line.text(this.line.index())) != null) {
            final int before = this.parser().position();
            this.modifier(modifierLimit);
            this.parser().requireAdvanced(before);
        }
        if (this.parser().position() == modifierStart) {
            modifiers.abandon();
        } else {
            this.complete(modifiers, XiniKind.MODIFIER_LIST);
        }
        this.units.item(keyword, this.firstSection);
        this.restOfLine();
        this.complete(item, XiniKind.UNIT_DECLARATION);
    }

    /**
     * Finds the recovery boundary that preserves a public declaration keyword.
     *
     * <p>A directly preceding {@code KW_PUB} belongs to the declaration rather than malformed modifier arguments.
     * Recovery must therefore stop before it so {@link UnitRules} can retain the public form and its placement span.
     *
     * @param keyword raw index of the unit keyword
     * @return raw index at which modifier recovery must stop
     */
    private int unitModifierLimit(final int keyword) {
        for (int index = keyword - 1; index >= this.line.index(); index--) {
            if (!this.parser().tokens().kind(index).isTrivia()) {
                return this.line.kindAt(index) == XiniKind.KW_PUB ? index : keyword;
            }
        }
        return keyword;
    }

    /**
     * Returns the help for a word before a key or section that is no modifier.
     *
     * <p>The question for a near modifier is asked only when the line loads with that modifier in place of the word:
     * the word is the only one before one key, the arguments fit, and the value is there or missing as the modifier
     * wants it. Otherwise the help is the shape of a line. The line is read once, up to its first {@code =}.
     *
     * <p>The question for {@code secret} is asked only together with the change to it. A shortened report never repeats
     * that question.
     *
     * @param word word as written
     * @param change modifier that the change of the diagnostic writes, or {@code null} for none
     * @param wordIndex raw token index of the word
     * @param arguments whether an argument list follows directly
     * @return text of the help
     * @since 0.2.0
     */
    @NotNull
    private String modifierHelp(@NotNull final String word, @Nullable final String change, final int wordIndex,
                                final boolean arguments) {
        final String near = "secret".equals(change) ? change : ModifierHelp.nearest(word);
        final String modifier = this.seenModifiers == 0 ? near : null;
        if (modifier == null || (arguments ? !modifier.equals("deprecated") && !modifier.equals("open")
                : modifier.equals("deprecated"))) {
            return ModifierHelp.LINE_SHAPE;
        }
        int index = this.line.nextOnLine(wordIndex);
        if (arguments) {
            final int closing = this.argumentsEnd(index, modifier.equals("open"));
            if (closing < 0) {
                return ModifierHelp.LINE_SHAPE;
            }
            index = this.line.nextOnLine(closing);
        }
        final boolean valueless = modifier.equals("required");
        if (index >= 0 && "[".equals(this.line.text(index))) {
            return valueless ? ModifierHelp.LINE_SHAPE : ModifierHelp.question(modifier);
        }
        boolean name = false;
        boolean typed = false;
        for (; index >= 0; index = this.line.nextOnLine(index)) {
            final XiniKind kind = this.line.kindAt(index);
            if (kind == XiniKind.EQUALS) {
                return valueless || !(name || typed) ? ModifierHelp.LINE_SHAPE : ModifierHelp.question(modifier);
            }
            if (typed) {
                continue;
            }
            typed = name && kind == XiniKind.COLON;
            final boolean segment = kind == XiniKind.KEY_TEXT || kind == XiniKind.STRING || kind == XiniKind.RAW_STRING;
            if (name && segment) {
                return ModifierHelp.LINE_SHAPE;
            }
            name = segment;
        }
        return valueless && typed ? ModifierHelp.question(modifier) : ModifierHelp.LINE_SHAPE;
    }

    /**
     * Finds the end of an argument list that a modifier accepts.
     *
     * <p>{@code deprecated} takes one quoted message. {@code open} takes module names and quoted file names with commas
     * between them. The rules are those of {@link #modifier(int)}; a quoted text must also have content, and one with
     * an escape is left alone, because its content is checked after parsing.
     *
     * @param opening raw token index of the opening parenthesis
     * @param targets whether the list is one of {@code open}
     * @return raw token index of the closing parenthesis, or {@code -1} when the modifier refuses the list
     * @since 0.2.0
     */
    private int argumentsEnd(final int opening, final boolean targets) {
        int index = opening;
        do {
            index = this.line.nextOnLine(index);
            final XiniKind kind = index < 0 ? null : this.line.kindAt(index);
            if (kind == XiniKind.STRING || kind == XiniKind.RAW_STRING) {
                final String text = this.line.text(index);
                if (text.length() <= 2 || kind == XiniKind.STRING && text.indexOf('\\') >= 0) {
                    return -1;
                }
            } else if (kind != XiniKind.KEY_TEXT || !targets) {
                return -1;
            }
            index = this.line.nextOnLine(index);
            while (kind == XiniKind.KEY_TEXT && index >= 0 && this.line.kindAt(index) == XiniKind.DOT) {
                final int part = this.line.nextOnLine(index);
                if (part < 0 || this.line.kindAt(part) != XiniKind.KEY_TEXT) {
                    return -1;
                }
                index = this.line.nextOnLine(part);
            }
        } while (targets && index >= 0 && this.line.kindAt(index) == XiniKind.COMMA);
        return index >= 0 && this.line.kindAt(index) == XiniKind.R_PAREN ? index : -1;
    }

    /**
     * Parses and remaps one contextual modifier with its optional argument list.
     *
     * <p>Recovery may consume malformed arguments only before {@code recoveryLimit}. Script-item recognition has
     * already found its keyword in the raw token stream, so retaining that token lets the opaque item rule own it.
     *
     * @param recoveryLimit exclusive raw index that modifier recovery must not consume
     */
    private void modifier(final int recoveryLimit) {
        final Marker modifier = this.open();
        final int wordIndex = this.line.index();
        final String word = this.line.text(wordIndex);
        final XiniKind keyword = modifierKind(word);
        final boolean arguments = (this.line.flags() & TokenFlags.JOINT_WITH_NEXT) != 0
                && wordIndex + 1 < this.parser().tokens().size()
                && this.line.kindAt(wordIndex + 1) == XiniKind.L_PAREN;
        boolean malformed = false;
        boolean malformedReported = false;
        boolean errorBuilt = false;
        if (keyword == null) {
            if (this.line.reportUnknownModifierOnce()) {
                final String excerpt = this.line.excerpt(wordIndex, wordIndex);
                final String suggestion = EditDistance.bestMatch(word, ModifierHelp.MODIFIERS);
                final Diagnostic.Builder builder = Diagnostic.builder(XiniModifierSyntaxCodes.UNKNOWN_MODIFIER,
                                XiniModifierSyntaxCodes.UNKNOWN_MODIFIER.message(Arg.code("word", excerpt)))
                        .label(Label.primary(this.line.span(wordIndex)));
                final Diagnostic.Builder suggested = suggestion == null ? builder
                        : builder.suggestReplace(this.line.span(wordIndex), suggestion,
                                "a modifier with a similar name exists");
                final int next = this.line.nextOnLine(wordIndex);
                if (suggestion == null && this.isKeyBeforeValue(word, next)) {
                    final Span name = this.line.span(wordIndex);
                    final Diagnostic.Builder _ = suggested.suggest(TextFixes.likely("Write `=` between key and value",
                            TextEdit.replace(Span.of(name.unit(), name.end(), this.line.span(next).start()), " = ")));
                }
                final boolean unit = word.equals("unit") || (word.equals("pub") && next >= 0
                        && this.line.kindAt(next) == XiniKind.KEY_TEXT && this.line.text(next).equals("unit"));
                final Diagnostic.Builder completed = word.equals("fn")
                        ? suggested.help("a function needs a parameter list: `fn name() = ...`")
                        : unit ? suggested.help("a unit declaration needs a body: `unit Ticks { t = 1 }`")
                        : suggested.help(this.modifierHelp(word, suggestion, wordIndex, arguments));
                this.line.report(completed.build());
            }
            this.bump();
        } else {
            final int mask = 1 << (keyword.ordinal() - XiniKind.READ_ONLY.ordinal());
            if ((this.seenModifiers & mask) != 0) {
                this.repeatedModifier(word, wordIndex, arguments);
            }
            this.seenModifiers |= mask;
            if (keyword == XiniKind.DEPRECATED && !arguments) {
                this.modifierError(word, "a quoted message in parentheses", this.line.span(wordIndex));
                malformed = true;
                malformedReported = true;
            }
            this.parser().bumpRemap(keyword.kind());
        }
        if (arguments) {
            final int opening = this.line.index();
            this.bump();
            if (keyword != null && keyword != XiniKind.OPEN && keyword != XiniKind.DEPRECATED) {
                if (!malformedReported) {
                    this.modifierError(word, "no argument", this.line.span(opening));
                    malformedReported = true;
                }
                malformed = true;
            }
            int count = 0;
            boolean comma = false;
            boolean unterminated = false;
            while (this.line.onLine()) {
                final XiniKind kind = this.here();
                if (kind == XiniKind.R_PAREN) {
                    break;
                }
                if (kind != XiniKind.STRING && kind != XiniKind.RAW_STRING && kind != XiniKind.KEY_TEXT) {
                    break;
                }
                final Marker argument = this.open();
                if (keyword == XiniKind.DEPRECATED && kind == XiniKind.KEY_TEXT && !malformedReported) {
                    this.modifierError(word, "one quoted message", this.line.span(this.line.index()));
                    malformed = true;
                    malformedReported = true;
                }
                unterminated |= (this.line.flags() & TokenFlags.UNTERMINATED) != 0;
                this.bump();
                if (kind == XiniKind.KEY_TEXT) {
                    while (this.line.onLine() && this.here() == XiniKind.DOT
                            && this.line.nextKindOnLine() == XiniKind.KEY_TEXT) {
                        this.bump();
                        this.bump();
                    }
                }
                this.complete(argument, XiniKind.MODIFIER_ARGUMENT);
                count++;
                comma = false;
                if (this.line.onLine() && this.here() == XiniKind.COMMA) {
                    if (keyword == XiniKind.DEPRECATED && !malformedReported) {
                        this.modifierError(word, "one quoted message", this.line.span(this.line.index()));
                        malformed = true;
                        malformedReported = true;
                    }
                    this.bump();
                    comma = true;
                    if (this.line.onLine() && this.here() == XiniKind.R_PAREN) {
                        if (!malformedReported && keyword != null) {
                            this.modifierError(word, "a module name or a quoted file name",
                                    this.line.span(this.line.index()));
                            malformedReported = true;
                        }
                        malformed = true;
                        break;
                    }
                    continue;
                }
                break;
            }
            if (this.line.onLine() && this.here() == XiniKind.R_PAREN && !comma) {
                if (count == 0 && (keyword == XiniKind.OPEN || keyword == XiniKind.DEPRECATED)) {
                    if (!malformedReported) {
                        this.modifierError(word, keyword == XiniKind.OPEN
                                        ? "a module name or a quoted file name" : "one quoted message",
                                this.line.span(this.line.index()));
                        malformedReported = true;
                    }
                    malformed = true;
                }
                this.bump();
            } else {
                if (!malformedReported && keyword != null && !unterminated) {
                    this.modifierError(word, this.line.onLine() ? "`,` or `)`" : "`)`",
                            this.line.onLine() ? this.line.span(this.line.index()) : this.parser().insertionSpan());
                    malformedReported = true;
                }
                malformed = true;
                if (this.line.onLine()) {
                    final Marker error = this.open();
                    while (this.line.onLine() && this.line.index() < recoveryLimit
                            && this.here() != XiniKind.COLON && this.here() != XiniKind.EQUALS
                            && this.here() != XiniKind.L_BRACKET) {
                        final XiniKind current = this.here();
                        this.bump();
                        if (current == XiniKind.R_PAREN) {
                            break;
                        }
                    }
                    this.complete(error, XiniKind.ERROR);
                    errorBuilt = true;
                }
            }
            this.modifierUnterminated |= unterminated;
        }
        if (malformed && !errorBuilt) {
            this.complete(this.open(), XiniKind.ERROR);
        }
        this.complete(modifier, XiniKind.MODIFIER);
    }

    /**
     * Parses direct path tokens and reports empty segments.
     *
     * @param section whether section token kinds are accepted
     * @return source indexes and structural facts for the parsed path
     */
    @NotNull
    private PathResult pathLoop(final boolean section) {
        int first = -1;
        int last = -1;
        int segments = 0;
        boolean expect = true;
        boolean firstToken = true;
        boolean unterminated = false;
        while (this.line.onLine()) {
            final XiniKind kind = this.here();
            if (isSegment(kind, section) && expect) {
                final int index = this.line.index();
                if ((kind == XiniKind.STRING || kind == XiniKind.RAW_STRING)
                        && this.line.text(index).length() == 2 && !this.line.flagged()) {
                    this.line.report(XiniPathSyntaxCodes.EMPTY_PATH_SEGMENT,
                            XiniPathSyntaxCodes.EMPTY_PATH_SEGMENT.message(), this.line.span(index));
                }
                unterminated |= (this.line.flags() & TokenFlags.UNTERMINATED) != 0;
                if (first < 0) {
                    first = index;
                }
                last = index;
                segments++;
                this.bump();
                expect = false;
            } else if (kind == XiniKind.DOT) {
                final int index = this.line.index();
                final XiniKind next = this.line.nextKindOnLine();
                if (firstToken || !isSegment(next, section)) {
                    this.line.report(XiniPathSyntaxCodes.EMPTY_PATH_SEGMENT,
                            XiniPathSyntaxCodes.EMPTY_PATH_SEGMENT.message(), this.line.span(index));
                }
                if (first < 0) {
                    first = index;
                }
                last = index;
                this.bump();
                expect = true;
            } else {
                break;
            }
            firstToken = false;
        }
        return new PathResult(first, last, segments, unterminated);
    }

    /**
     * Consumes the rest of the tracked line in one error node.
     */
    private void restOfLine() {
        if (!this.line.onLine()) {
            return;
        }
        final Marker error = this.open();
        this.line.reportExpected("the end of the line");
        do {
            this.bump();
        } while (this.line.onLine());
        this.complete(error, XiniKind.ERROR);
    }

    /**
     * Wraps every remaining token of the current line in one error node.
     */
    private void errorToLineEnd() {
        if (!this.line.onLine()) {
            return;
        }
        final Marker error = this.open();
        do {
            this.bump();
        } while (this.line.onLine());
        this.complete(error, XiniKind.ERROR);
    }

    /**
     * Reports whether a line looks like a key and its value with nothing between them.
     *
     * @param word the first word that is no modifier
     * @param next token index of what follows on the line, or a negative number
     * @return {@code true} if one value follows, and neither {@code =} nor {@code :} is on the line
     * @since 0.2.0
     */
    private boolean isKeyBeforeValue(@NotNull final String word, final int next) {
        if (next < 0 || SCRIPT_WORDS.contains(word)) {
            return false;
        }
        final char first = this.line.text(next).charAt(0);
        final boolean closed = first == '"' || first == '\'' || first == '[' || first == '{';
        int end = -1;
        for (int index = next; index >= 0; index = this.line.nextOnLine(index)) {
            final XiniKind kind = this.line.kindAt(index);
            if (kind == XiniKind.EQUALS || kind == XiniKind.COLON) {
                return false;
            }
            // a second word could as well be the key, as in `int port 80`
            if (!closed && (end >= 0 && this.line.span(index).start() != end
                    || this.line.text(index).strip().chars().anyMatch(Character::isWhitespace))) {
                return false;
            }
            end = this.line.span(index).end();
        }
        return true;
    }

    /**
     * Reports a modifier that the line already has.
     *
     * @param word modifier spelling
     * @param index token index of the word
     * @param arguments whether an argument follows, which can differ from the first one
     * @since 0.2.0
     */
    @SuppressWarnings("CheckReturnValue")
    private void repeatedModifier(@NotNull final String word, final int index, final boolean arguments) {
        final Span span = this.line.span(index);
        final Diagnostic.Builder builder = Diagnostic.builder(XiniModifierSyntaxCodes.REPEATED_MODIFIER,
                XiniModifierSyntaxCodes.REPEATED_MODIFIER.message(Arg.code("name", word))).primary(span, null);
        final int next = this.line.nextOnLine(index);
        if (!arguments && next >= 0) {
            builder.suggest(TextFixes.certain("Remove repeated modifier", TextEdit.delete(
                    Span.of(span.unit(), span.range().start(), this.line.span(next).range().start()))));
        }
        this.line.report(builder.build());
    }

    /**
     * Reports one malformed modifier argument.
     *
     * @param name modifier spelling
     * @param expected expected argument form
     * @param span diagnostic source span
     */
    private void modifierError(@NotNull final String name,
                               @NotNull final String expected,
                               @NotNull final de.splatgames.aether.nodes.source.Span span) {
        this.line.report(XiniModifierSyntaxCodes.MALFORMED_MODIFIER_ARGUMENT,
                XiniModifierSyntaxCodes.MALFORMED_MODIFIER_ARGUMENT.message(
                        Arg.code("name", name), Arg.text("expected", expected)), span);
    }

    /**
     * Tests whether the current line has already seen a particular known modifier.
     *
     * @param kind known modifier kind
     * @return {@code true} when the modifier bit is present
     */
    private boolean hasModifier(@NotNull final XiniKind kind) {
        final int mask = 1 << (kind.ordinal() - XiniKind.READ_ONLY.ordinal());
        return (this.seenModifiers & mask) != 0;
    }

    /**
     * Reads the current declaration kind once when it belongs to the tracked line.
     *
     * @return the current kind, or {@code null} at the physical line end
     */
    @Nullable
    private XiniKind here() {
        return this.line.onLine() ? this.current() : null;
    }

    /**
     * Maps a contextual spelling to its modifier token kind.
     *
     * @param word complete bare word
     * @return modifier kind, or {@code null} for an unknown word
     */
    @Nullable
    private static XiniKind modifierKind(@NotNull final String word) {
        return switch (word) {
            case "read-only" -> XiniKind.READ_ONLY;
            case "volatile" -> XiniKind.VOLATILE;
            case "secret" -> XiniKind.SECRET;
            case "final" -> XiniKind.FINAL;
            case "open" -> XiniKind.OPEN;
            case "override" -> XiniKind.OVERRIDE;
            case "deprecated" -> XiniKind.DEPRECATED;
            case "required" -> XiniKind.REQUIRED;
            case "local" -> XiniKind.LOCAL;
            default -> null;
        };
    }

    /**
     * Tests a key or section segment token kind.
     *
     * @param kind kind to test, or {@code null}
     * @param section whether section text rather than key text is accepted
     * @return {@code true} for a segment token of the requested path form
     */
    private static boolean isSegment(@Nullable final XiniKind kind, final boolean section) {
        return kind == XiniKind.STRING || kind == XiniKind.RAW_STRING
                || (section ? kind == XiniKind.SECTION_TEXT : kind == XiniKind.KEY_TEXT);
    }

    /**
     * Holds the raw-token range and shape of one parsed path.
     *
     * @param first first path token index, or {@code -1}
     * @param last last path token index, or {@code -1}
     * @param segments number of segment tokens
     * @param unterminated whether a segment carried the unterminated flag
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PathResult(int first, int last, int segments, boolean unterminated) {

        /**
         * Shared empty path result.
         */
        private static final PathResult NONE = new PathResult(-1, -1, 0, false);
    }
}
