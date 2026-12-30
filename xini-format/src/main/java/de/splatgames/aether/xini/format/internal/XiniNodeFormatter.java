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

package de.splatgames.aether.xini.format.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.comment.PlacedComment;
import de.splatgames.aether.nodes.format.cst.FormatContext;
import de.splatgames.aether.nodes.format.cst.NodeFormatter;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Builds canonical layout documents for XINI configuration nodes and structured script bodies.
 *
 * <p>The framework invokes the formatter in post-order. Child documents are therefore reused without recursive syntax
 * walks. Explicit loops poll the request cancellation token, and malformed or unrecognized shapes fall back to exact
 * source text rather than guessing a repair. Instances are immutable and thread-safe when the cancellation token is.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class XiniNodeFormatter implements NodeFormatter {

    /**
     * Whether items below conditional directives receive one indentation step.
     */
    private final boolean indentBranches;

    /**
     * Whether recognized modifiers are stably sorted into canonical groups.
     */
    private final boolean sortModifiers;

    /**
     * Whether eligible double-quoted include paths are rewritten as raw strings.
     */
    private final boolean quoteIncludePaths;

    /**
     * Language level represented by the input tree.
     */
    @NotNull
    private final XiniLevel level;

    /**
     * Token polled by proportional callback loops.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Complete source materialized once by the formatting request.
     */
    @NotNull
    private final String source;

    /**
     * Unit-entry padding measured once before post-order node formatting begins.
     */
    @NotNull
    private final UnitLayout unitLayout;

    /**
     * Request-local index that distinguishes structured scripts from shared condition kinds.
     */
    @NotNull
    private final ScriptRegions regions;

    /**
     * Structured-script layout operation for this request.
     */
    @NotNull
    private final ScriptFormatter scripts;

    /**
     * Creates a node formatter that reuses request source text in every directive and unit-list rule.
     *
     * @param root root of the tree represented by {@code source}
     * @param source complete source text already materialized for the request
     * @param level language level represented by the tree
     * @param indentBranches whether conditional branch items receive one indentation step
     * @param sortModifiers whether recognized modifiers are stably sorted
     * @param quoteIncludePaths whether eligible include paths use raw-string quotes
     * @param maxBlankLines maximum retained blank lines in scripts
     * @param cancellation token checked during setup and node-local scans
     * @throws NullPointerException if an argument is {@code null}
     */
    public XiniNodeFormatter(@NotNull final SyntaxNode root, @NotNull final String source,
                             @NotNull final XiniLevel level,
                             final boolean indentBranches,
                             final boolean sortModifiers,
                             final boolean quoteIncludePaths,
                             @Range(from = 0, to = 100) final int maxBlankLines,
                             @NotNull final Cancellation cancellation) {
        final SyntaxNode checkedRoot = Objects.requireNonNull(root, "root");
        this.source = Objects.requireNonNull(source, "source");
        this.level = Objects.requireNonNull(level, "level");
        this.indentBranches = indentBranches;
        this.sortModifiers = sortModifiers;
        this.quoteIncludePaths = quoteIncludePaths;
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        this.unitLayout = UnitLayout.measure(checkedRoot, this.source, this.cancellation);
        this.regions = ScriptRegions.of(checkedRoot, this.cancellation);
        this.scripts = new ScriptFormatter(this.regions, maxBlankLines, this.cancellation);
    }

    /**
     * Builds one node document from already formatted direct children.
     *
     * <p>Unknown node kinds and opaque script forms are kept verbatim. Structured script nodes use the request-local
     * script formatter. A recovered shape that does not satisfy a rule's structural checks is also kept verbatim.
     *
     * @param node current syntax node
     * @param context active formatter context
     * @return complete non-null layout for the node, excluding automatic owner comments
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    @Override
    public Doc format(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(context, "context");
        this.cancellation.checkCancelled();
        if (this.regions.isScriptNode(node)) {
            return this.scripts.format(node, context);
        }
        final XiniKind kind = XiniKind.KINDS.require(node.kind());
        return switch (kind) {
            case FILE -> this.file(node, context);
            case HEADER, ROOT_SECTION, SECTION, CONDITIONAL_GROUP -> this.container(node, context);
            case IF_BRANCH, ELIF_BRANCH, ELSE_BRANCH -> this.branch(node, context);
            case XINI_DIRECTIVE, MODULE_DIRECTIVE, INCLUDE_DIRECTIVE, SCRIPTS_DIRECTIVE,
                    DEFINE_DIRECTIVE, UNDEF_DIRECTIVE, ERROR_DIRECTIVE, WARNING_DIRECTIVE,
                    REGION_DIRECTIVE, ENDREGION_DIRECTIVE, RESERVED_DIRECTIVE, FEATURE_DIRECTIVE,
                    IF_DIRECTIVE, ELIF_DIRECTIVE, ELSE_DIRECTIVE, ENDIF_DIRECTIVE ->
                    this.directive(node, context, kind);
            case CONDITION -> this.condition(node, context);
            case BINARY_EXPR -> this.binary(node, context);
            case PREFIX_EXPR, PAREN_EXPR, DEFINED_EXPR, SYMBOL_REF, LITERAL_EXPR ->
                    this.concatElements(node, context);
            case SECTION_HEADER -> this.sectionHeader(node, context);
            case MODIFIER_LIST -> this.modifierList(node, context);
            case ENTRY -> this.entry(node, context);
            case TYPE_ANNOTATION -> this.typeAnnotation(node, context);
            case LIST_VALUE, MAP_VALUE, UNIT_LIST -> this.collection(node, context, kind);
            case MAP_ENTRY, UNIT_ENTRY -> this.pair(node, context, kind);
            case UNIT_DECLARATION -> this.unitDeclaration(node, context);
            default -> context.verbatim(node);
        };
    }

    /**
     * Builds the complete file, restoring retained marks that the framework does not treat as comments.
     *
     * @param node file root
     * @param context active formatter context
     * @return complete root document
     */
    @NotNull
    private Doc file(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        final List<SyntaxElement> elements = node.elements();
        for (int index = 0; index < elements.size(); index++) {
            this.cancellation.checkCancelled();
            final SyntaxElement element = elements.get(index);
            if (element instanceof final SyntaxToken token && XiniKind.of(token.kind()) != XiniKind.EOF) {
                return context.verbatim(node);
            }
        }

        final ArrayList<Doc> parts = new ArrayList<>();
        final SyntaxToken firstToken = node.firstToken();
        if (firstToken != null) {
            final String bom = triviaText(firstToken.leadingTrivia(), XiniKind.BYTE_ORDER_MARK);
            if (!bom.isEmpty()) {
                parts.add(Docs.text(bom));
            }
        }

        final List<SyntaxNode> children = node.children();
        final List<PlacedComment> trailing = context.comments().trailing(node);
        final boolean hasSameLineTrailingComment = !trailing.isEmpty() && !trailing.getFirst().lineBreakBefore();
        for (int index = 0; index < children.size(); index++) {
            this.cancellation.checkCancelled();
            final SyntaxNode child = children.get(index);
            if (index > 0) {
                parts.add(context.separatorBefore(child));
            }
            parts.add(this.line(child, hasSameLineTrailingComment && index + 1 == children.size(), context));
        }

        final boolean hasDangling = !context.comments().dangling(node).isEmpty();
        if (hasDangling) {
            if (!children.isEmpty()) {
                parts.add(Docs.hardLine());
            }
            parts.add(context.danglingComments(node));
        }
        if ((!children.isEmpty() || hasDangling)
                && FinalTerminator.allows(node.tree(), this.cancellation)) {
            parts.add(Docs.hardLine());
        }

        final String eof = descendantTriviaText(node, XiniKind.EOF_CHARACTER, this.cancellation);
        if (!eof.isEmpty()) {
            parts.add(Docs.text(eof));
        }
        return Docs.concat(parts);
    }

    /**
     * Joins a line-oriented container's direct child nodes with source-derived blank-line separators.
     *
     * @param node line-oriented container
     * @param context active formatter context
     * @return joined child layout or verbatim text for an unexpected direct token
     */
    @NotNull
    private Doc container(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        if (hasDirectToken(node)) {
            return context.verbatim(node);
        }
        final ArrayList<Doc> parts = new ArrayList<>();
        final List<SyntaxNode> children = node.children();
        final List<PlacedComment> trailing = context.comments().trailing(node);
        final boolean hasSameLineTrailingComment = !trailing.isEmpty() && !trailing.getFirst().lineBreakBefore();
        for (int index = 0; index < children.size(); index++) {
            this.cancellation.checkCancelled();
            final SyntaxNode child = children.get(index);
            if (index > 0) {
                parts.add(context.separatorBefore(child));
            }
            parts.add(this.line(child, hasSameLineTrailingComment && index + 1 == children.size(), context));
        }
        if (!context.comments().dangling(node).isEmpty()) {
            if (!children.isEmpty()) {
                parts.add(Docs.hardLine());
            }
            parts.add(context.danglingComments(node));
        }
        return Docs.concat(parts);
    }

    /**
     * Emits one branch directive followed by its items, optionally indented as one body.
     *
     * @param node conditional branch
     * @param context active formatter context
     * @return branch layout or verbatim text for a recovered shape
     */
    @NotNull
    private Doc branch(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        if (hasDirectToken(node)) {
            return context.verbatim(node);
        }
        final List<SyntaxNode> children = node.children();
        if (children.isEmpty() || !isConditionalDirective(children.getFirst())) {
            return context.verbatim(node);
        }
        final ArrayList<Doc> parts = new ArrayList<>();
        final List<PlacedComment> trailing = context.comments().trailing(node);
        final boolean hasSameLineTrailingComment = !trailing.isEmpty() && !trailing.getFirst().lineBreakBefore();
        parts.add(this.line(children.getFirst(), hasSameLineTrailingComment && children.size() == 1, context));
        if (children.size() > 1) {
            final ArrayList<Doc> body = new ArrayList<>();
            for (int index = 1; index < children.size(); index++) {
                this.cancellation.checkCancelled();
                final SyntaxNode child = children.get(index);
                body.add(context.separatorBefore(child));
                body.add(this.line(child, hasSameLineTrailingComment && index + 1 == children.size(), context));
            }
            final Doc bodyDoc = Docs.concat(body);
            parts.add(this.indentBranches ? Docs.indent(bodyDoc) : bodyDoc);
        }
        return Docs.concat(parts);
    }

    /**
     * Canonicalizes the directive head while retaining gaps inside opaque arguments.
     *
     * @param node directive node
     * @param context active formatter context
     * @param kind exact directive kind
     * @return directive layout or verbatim text when it spans physical lines
     */
    @NotNull
    private Doc directive(@NotNull final SyntaxNode node, @NotNull final FormatContext context,
                          @NotNull final XiniKind kind) {
        if (hasLineTerminator(node.text())) {
            return context.verbatim(node);
        }
        final List<SyntaxElement> elements = node.elements();
        if (elements.isEmpty()) {
            return context.verbatim(node);
        }
        final ArrayList<Doc> parts = new ArrayList<>();
        parts.add(this.directiveElement(elements.getFirst(), context, kind));
        for (int index = 1; index < elements.size(); index++) {
            this.cancellation.checkCancelled();
            final SyntaxElement previous = elements.get(index - 1);
            final SyntaxElement current = elements.get(index);
            parts.add(Docs.text(index == 1 ? " " : this.sourceGap(previous, current)));
            parts.add(this.directiveElement(current, context, kind));
        }
        return Docs.concat(parts);
    }

    /**
     * Formats one directive element, applying only verified token-spelling rewrites.
     *
     * @param element direct directive element
     * @param context active formatter context
     * @param kind exact directive kind
     * @return element document
     */
    @NotNull
    private Doc directiveElement(@NotNull final SyntaxElement element, @NotNull final FormatContext context,
                                 @NotNull final XiniKind kind) {
        if (element instanceof final SyntaxNode child) {
            return context.doc(child);
        }
        final SyntaxToken token = (SyntaxToken) element;
        final XiniKind tokenKind = XiniKind.of(token.kind());
        if (kind == XiniKind.XINI_DIRECTIVE && tokenKind == XiniKind.DIRECTIVE_ARGUMENT) {
            return Docs.text(MarkerVersion.canonicalArgument(token.text()));
        }
        if (kind == XiniKind.INCLUDE_DIRECTIVE && tokenKind == XiniKind.STRING
                && this.quoteIncludePaths
                && IncludeQuotes.canRequote(token.text(), this.cancellation)) {
            return Docs.text(IncludeQuotes.requote(token.text(), this.cancellation));
        }
        return context.token(token);
    }

    /**
     * Emits a condition wrapper only when it contains exactly one direct expression node.
     *
     * @param node condition wrapper
     * @param context active formatter context
     * @return expression document or verbatim text for a recovered shape
     */
    @NotNull
    private Doc condition(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        if (node.elementCount() == 1 && node.element(0) instanceof final SyntaxNode expression) {
            return context.doc(expression);
        }
        return context.verbatim(node);
    }

    /**
     * Places one blank around a well-shaped binary condition operator.
     *
     * @param node binary expression
     * @param context active formatter context
     * @return canonical binary layout or verbatim text
     */
    @NotNull
    private Doc binary(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        if (node.elementCount() != 3
                || !(node.element(0) instanceof final SyntaxNode left)
                || !(node.element(1) instanceof final SyntaxToken operator)
                || !(node.element(2) instanceof final SyntaxNode right)) {
            return context.verbatim(node);
        }
        return Docs.concat(context.doc(left), Docs.text(" "), context.token(operator), Docs.text(" "),
                context.doc(right));
    }

    /**
     * Concatenates direct nodes and tokens without generated blanks.
     *
     * @param node compact syntax node
     * @param context active formatter context
     * @return direct-element layout
     */
    @NotNull
    private Doc concatElements(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        final ArrayList<Doc> parts = new ArrayList<>();
        for (int index = 0; index < node.elementCount(); index++) {
            this.cancellation.checkCancelled();
            parts.add(elementDoc(node.element(index), context));
        }
        return Docs.concat(parts);
    }

    /**
     * Formats section modifiers, brackets and path without interior blanks.
     *
     * @param node section header
     * @param context active formatter context
     * @return canonical header layout or verbatim text for an unexpected element
     */
    @NotNull
    private Doc sectionHeader(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        final ArrayList<Doc> parts = new ArrayList<>();
        boolean sawBody = false;
        for (int index = 0; index < node.elementCount(); index++) {
            this.cancellation.checkCancelled();
            final SyntaxElement element = node.element(index);
            if (element instanceof final SyntaxNode child
                    && XiniKind.of(child.kind()) == XiniKind.MODIFIER_LIST && !sawBody) {
                parts.add(context.doc(child));
                parts.add(Docs.text(" "));
            } else if (isSectionHeaderElement(element)) {
                sawBody = true;
                parts.add(elementDoc(element, context));
            } else {
                return context.verbatim(node);
            }
        }
        return sawBody ? Docs.concat(parts) : context.verbatim(node);
    }

    /**
     * Stably orders recognized modifier nodes and joins them with one blank.
     *
     * @param node modifier list
     * @param context active formatter context
     * @return canonical modifier layout or verbatim text for a recovered shape
     */
    @NotNull
    private Doc modifierList(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        if (hasDirectToken(node)) {
            return context.verbatim(node);
        }
        final ArrayList<SyntaxNode> modifiers = new ArrayList<>(node.children());
        for (final SyntaxNode modifier : modifiers) {
            this.cancellation.checkCancelled();
            if (XiniKind.of(modifier.kind()) != XiniKind.MODIFIER || modifier.firstToken() == null) {
                return context.verbatim(node);
            }
        }
        if (this.sortModifiers) {
            modifiers.sort(Comparator.comparingInt(modifier -> ModifierOrder.rank(modifier.firstToken())));
        }
        final ArrayList<Doc> docs = new ArrayList<>();
        for (final SyntaxNode modifier : modifiers) {
            this.cancellation.checkCancelled();
            docs.add(context.doc(modifier));
        }
        return Docs.join(Docs.text(" "), docs);
    }

    /**
     * Formats a well-shaped key, optional type, delimiter and value without changing value text.
     *
     * @param node entry node
     * @param context active formatter context
     * @return canonical entry layout or verbatim text for a recovered or continued entry
     */
    @NotNull
    private Doc entry(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        if (hasContinuation(node)) {
            return context.verbatim(node);
        }
        if (node.elementCount() == 0 || !isEntryStart(node.element(0))) {
            return context.verbatim(node);
        }
        final ArrayList<Doc> parts = new ArrayList<>();
        boolean sawKey = false;
        boolean sawDelimiter = false;
        for (int index = 0; index < node.elementCount(); index++) {
            this.cancellation.checkCancelled();
            final SyntaxElement element = node.element(index);
            final XiniKind kind = XiniKind.of(element.kind());
            if (kind == XiniKind.MODIFIER_LIST && !sawKey && index == 0 && element instanceof final SyntaxNode child) {
                parts.add(context.doc(child));
                parts.add(Docs.text(" "));
            } else if ((kind == XiniKind.KEY_PATH && element instanceof SyntaxNode)
                    || (kind == XiniKind.KEY_TEXT && element instanceof SyntaxToken)) {
                if (sawKey || sawDelimiter) {
                    return context.verbatim(node);
                }
                sawKey = true;
                parts.add(elementDoc(element, context));
            } else if (kind == XiniKind.TYPE_ANNOTATION && sawKey && !sawDelimiter
                    && element instanceof final SyntaxNode child) {
                parts.add(context.doc(child));
            } else if (kind == XiniKind.EQUALS && sawKey && !sawDelimiter
                    && element instanceof final SyntaxToken token) {
                sawDelimiter = true;
                parts.add(Docs.text(" "));
                parts.add(context.token(token));
            } else if (kind == XiniKind.COLON && this.level == XiniLevel.INI && sawKey && !sawDelimiter
                    && element instanceof final SyntaxToken token) {
                sawDelimiter = true;
                parts.add(context.token(token));
            } else if (element instanceof final SyntaxNode child && sawKey && sawDelimiter
                    && isValueNode(kind)) {
                if (startsWithDelimiter(child)) {
                    return context.verbatim(node);
                }
                parts.add(Docs.text(" "));
                parts.add(context.doc(child));
            } else {
                return context.verbatim(node);
            }
        }
        return sawKey ? Docs.concat(parts) : context.verbatim(node);
    }

    /**
     * Places one blank after the colon of a well-shaped type annotation.
     *
     * @param node type annotation
     * @param context active formatter context
     * @return canonical annotation layout or verbatim text
     */
    @NotNull
    private Doc typeAnnotation(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        if (node.elementCount() == 2
                && node.element(0) instanceof final SyntaxToken colon
                && XiniKind.of(colon.kind()) == XiniKind.COLON
                && node.element(1) instanceof final SyntaxNode reference) {
            return Docs.concat(context.token(colon), Docs.text(" "), context.doc(reference));
        }
        return context.verbatim(node);
    }

    /**
     * Formats list, map and unit-list delimiters after validating comma alternation.
     *
     * @param node collection node
     * @param context active formatter context
     * @param kind collection kind
     * @return single-line or multi-line collection layout, or verbatim text
     */
    @NotNull
    private Doc collection(@NotNull final SyntaxNode node, @NotNull final FormatContext context,
                           @NotNull final XiniKind kind) {
        if (node.elementCount() < 2
                || !(node.element(0) instanceof final SyntaxToken open)
                || !(node.element(node.elementCount() - 1) instanceof final SyntaxToken close)
                || !XiniKindSets.CLOSE_BRACKETS.contains(close.kind())) {
            // without its closing bracket the form keeps its text
            return context.verbatim(node);
        }
        if (kind == XiniKind.UNIT_LIST && this.misplacedDoc(node)) {
            return context.verbatim(node);
        }
        final ArrayList<SyntaxNode> items = new ArrayList<>();
        final ArrayList<Boolean> commas = new ArrayList<>();
        boolean expectsItem = true;
        for (int index = 1; index < node.elementCount() - 1; index++) {
            this.cancellation.checkCancelled();
            final SyntaxElement element = node.element(index);
            if (expectsItem && element instanceof final SyntaxNode item) {
                items.add(item);
                commas.add(false);
                expectsItem = false;
            } else if (!expectsItem && element instanceof final SyntaxToken comma
                    && XiniKind.of(comma.kind()) == XiniKind.COMMA) {
                commas.set(commas.size() - 1, true);
                expectsItem = true;
            } else {
                return context.verbatim(node);
            }
        }
        if (!expectsItem && items.isEmpty()) {
            return context.verbatim(node);
        }

        final boolean dangling = !context.comments().dangling(node).isEmpty();
        final boolean multiline = hasLineTerminator(node.text()) || dangling;
        final String pad = kind == XiniKind.LIST_VALUE ? "" : " ";
        if (items.isEmpty() && !dangling) {
            return Docs.concat(context.token(open), context.token(close));
        }
        if (!multiline) {
            final ArrayList<Doc> parts = new ArrayList<>();
            parts.add(context.token(open));
            parts.add(Docs.text(pad));
            for (int index = 0; index < items.size(); index++) {
                this.cancellation.checkCancelled();
                if (index > 0) {
                    parts.add(Docs.text(" "));
                }
                parts.add(context.doc(items.get(index)));
                if (commas.get(index)) {
                    parts.add(Docs.text(","));
                }
            }
            parts.add(Docs.text(pad));
            parts.add(context.token(close));
            return Docs.concat(parts);
        }

        final ArrayList<Doc> body = new ArrayList<>();
        for (int index = 0; index < items.size(); index++) {
            this.cancellation.checkCancelled();
            final SyntaxNode item = items.get(index);
            body.add(index == 0 ? Docs.hardLine() : context.separatorBefore(item));
            body.add(context.doc(item));
            if (commas.get(index) || (kind == XiniKind.UNIT_LIST && index == items.size() - 1)) {
                body.add(Docs.text(","));
            }
        }
        if (dangling) {
            body.add(Docs.hardLine());
            body.add(context.danglingComments(node));
        }
        return Docs.concat(context.token(open), Docs.indent(Docs.concat(body)), Docs.hardLine(), context.token(close));
    }

    /**
     * Tells whether a unit list holds a doc comment that the parser reports as misplaced.
     *
     * <p>Such a list stays as the author wrote it: a layout of one unit on each line would silently remove the error
     * that the author has to repair. This is the case for a doc comment before a comma, and for a doc comment before a
     * unit that shares its line with the next one.
     *
     * @param list unit-list node
     * @return {@code true} when the list is kept verbatim
     * @since 0.2.0
     */
    private boolean misplacedDoc(@NotNull final SyntaxNode list) {
        SyntaxNode previous = null;
        for (final SyntaxElement element : list.elements()) {
            this.cancellation.checkCancelled();
            if (element instanceof final SyntaxToken token) {
                if (XiniKind.of(token.kind()) == XiniKind.COMMA && hasDocLine(token)) {
                    return true;
                }
            } else if (element instanceof final SyntaxNode item) {
                if (previous != null && hasDocLine(previous.firstToken())
                        && !hasLineTerminator(this.source.substring(
                                previous.firstToken().range().start(), item.firstToken().range().start()))) {
                    return true;
                }
                previous = item;
            }
        }
        return false;
    }

    /**
     * Tells whether the leading trivia of a token holds a doc comment line.
     *
     * @param token token or {@code null}
     * @return {@code true} when a documentation line leads the token
     * @since 0.2.0
     */
    private static boolean hasDocLine(@Nullable final SyntaxToken token) {
        if (token == null) {
            return false;
        }
        for (final SyntaxTrivia piece : token.leadingTrivia()) {
            if (XiniKind.of(piece.kind()) == XiniKind.DOC_LINE) {
                return true;
            }
        }
        return false;
    }

    /**
     * Places one blank around an equals sign and aligns multi-line unit entries.
     *
     * @param node map or unit entry
     * @param context active formatter context
     * @param kind exact entry kind
     * @return canonical pair layout or verbatim text
     */
    @NotNull
    private Doc pair(@NotNull final SyntaxNode node, @NotNull final FormatContext context,
                     @NotNull final XiniKind kind) {
        if (node.elementCount() != 3
                || !(node.element(1) instanceof final SyntaxToken equals)
                || XiniKind.of(equals.kind()) != XiniKind.EQUALS) {
            return context.verbatim(node);
        }
        final SyntaxElement key = node.element(0);
        final SyntaxElement value = node.element(2);
        final int alignment = kind == XiniKind.UNIT_ENTRY ? this.unitLayout.padding(node) : 0;
        return Docs.concat(elementDoc(key, context), Docs.text(" ".repeat(alignment)), Docs.text(" = "),
                elementDoc(value, context));
    }

    /**
     * Joins unit-declaration head elements with one blank except before the type annotation.
     *
     * @param node unit declaration
     * @param context active formatter context
     * @return canonical declaration layout
     */
    @NotNull
    private Doc unitDeclaration(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        final ArrayList<Doc> parts = new ArrayList<>();
        for (int index = 0; index < node.elementCount(); index++) {
            this.cancellation.checkCancelled();
            final SyntaxElement element = node.element(index);
            if (index > 0 && XiniKind.of(element.kind()) != XiniKind.TYPE_ANNOTATION) {
                parts.add(Docs.text(" "));
            }
            parts.add(elementDoc(element, context));
        }
        return Docs.concat(parts);
    }

    /**
     * Emits a child line with an extra blank before a same-line trailing comment only for directives.
     *
     * <p>The default comment rule attaches a terminal directive comment to its enclosing line container rather than the
     * directive itself. The owner case needs a literal blank at the end of the child document before the framework adds
     * its normal one-blank trailing-comment layout.
     *
     * @param child direct child node
     * @param endsOwnerWithSameLineComment whether {@code child} is the last owner child with a same-line comment
     * @param context active formatter context
     * @return child layout including directive-specific spacing
     */
    @NotNull
    private Doc line(@NotNull final SyntaxNode child, final boolean endsOwnerWithSameLineComment,
                     @NotNull final FormatContext context) {
        if (isDirective(child)) {
            final List<PlacedComment> childTrailing = context.comments().trailing(child);
            if (!childTrailing.isEmpty() && !childTrailing.getFirst().lineBreakBefore()) {
                return Docs.concat(context.leadingComments(child), context.docWithoutComments(child), Docs.text(" "),
                        context.trailingComments(child));
            }
        }
        if (endsOwnerWithSameLineComment && endsInDirective(child)) {
            return Docs.concat(context.doc(child), Docs.text(" "));
        }
        return context.doc(child);
    }

    /**
     * Reports whether a line-oriented subtree's final direct line is a directive.
     *
     * @param node candidate direct child of a line-oriented owner
     * @return {@code true} when the terminal line is a directive
     */
    private boolean endsInDirective(@NotNull final SyntaxNode node) {
        SyntaxNode current = node;
        while (true) {
            this.cancellation.checkCancelled();
            if (isDirective(current)) {
                return true;
            }
            final List<SyntaxNode> children = current.children();
            if (children.isEmpty()) {
                return false;
            }
            current = children.getLast();
        }
    }

    /**
     * Reports whether a node has any direct significant token.
     *
     * @param node node to inspect
     * @return {@code true} when a direct element is a token
     */
    private boolean hasDirectToken(@NotNull final SyntaxNode node) {
        for (int index = 0; index < node.elementCount(); index++) {
            this.cancellation.checkCancelled();
            if (node.element(index) instanceof SyntaxToken) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a descendant continuation makes INI indentation semantically significant.
     *
     * @param node entry node
     * @return {@code true} when a continuation occurs below the entry
     */
    private boolean hasContinuation(@NotNull final SyntaxNode node) {
        for (final SyntaxNode descendant : node.descendants()) {
            this.cancellation.checkCancelled();
            if (XiniKind.of(descendant.kind()) == XiniKind.VALUE_CONTINUATION) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a node is any ordinary or conditional directive.
     *
     * @param node node to classify
     * @return {@code true} for a directive line node
     */
    private static boolean isDirective(@NotNull final SyntaxNode node) {
        return XiniKindSets.DIRECTIVES.contains(node.kind())
                || XiniKindSets.CONDITIONAL_DIRECTIVES.contains(node.kind());
    }

    /**
     * Reports whether a node is one of the four conditional directive forms.
     *
     * @param node node to classify
     * @return {@code true} for an if, elif, else or endif directive
     */
    private static boolean isConditionalDirective(@NotNull final SyntaxNode node) {
        return XiniKindSets.CONDITIONAL_DIRECTIVES.contains(node.kind());
    }

    /**
     * Reports whether a direct element can occur after section modifiers.
     *
     * @param element element to classify
     * @return {@code true} for brackets and an INI or XINI section path
     */
    private static boolean isSectionHeaderElement(@NotNull final SyntaxElement element) {
        final XiniKind kind = XiniKind.of(element.kind());
        return kind == XiniKind.L_BRACKET || kind == XiniKind.R_BRACKET
                || kind == XiniKind.SECTION_PATH || kind == XiniKind.SECTION_TEXT;
    }

    /**
     * Reports whether an entry begins with modifiers or a key.
     *
     * @param element first direct element
     * @return {@code true} for an accepted entry start
     */
    private static boolean isEntryStart(@NotNull final SyntaxElement element) {
        final XiniKind kind = XiniKind.of(element.kind());
        return kind == XiniKind.MODIFIER_LIST || kind == XiniKind.KEY_PATH || kind == XiniKind.KEY_TEXT;
    }

    /**
     * Reports whether a value begins with an equals sign, as in {@code key == value}.
     *
     * <p>Inserting a blank between the delimiter and such a value would split the two signs and can change how the
     * line is read, for example when the key is a contextual script keyword, so the entry keeps its source layout.
     *
     * @param value value node behind the entry delimiter
     * @return {@code true} when the first token of the value starts with an equals sign
     */
    private static boolean startsWithDelimiter(@NotNull final SyntaxNode value) {
        final SyntaxToken first = value.firstToken();
        return first != null && first.text().startsWith("=");
    }

    /**
     * Reports whether a node kind is one of the configuration value wrappers.
     *
     * @param kind mapped kind, or {@code null}
     * @return {@code true} for a value accepted behind an entry delimiter
     */
    private static boolean isValueNode(@Nullable final XiniKind kind) {
        return kind == XiniKind.PLAIN_VALUE || kind == XiniKind.STRING_VALUE
                || kind == XiniKind.LIST_VALUE || kind == XiniKind.MAP_VALUE
                || kind == XiniKind.COMPUTED_VALUE;
    }

    /**
     * Converts a direct node or token to its active formatter document.
     *
     * @param element direct syntax element
     * @param context active formatter context
     * @return child or token document
     */
    @NotNull
    private static Doc elementDoc(@NotNull final SyntaxElement element, @NotNull final FormatContext context) {
        return element instanceof final SyntaxNode child ? context.doc(child) : context.token((SyntaxToken) element);
    }

    /**
     * Returns exact request-source text between two direct semantic ranges.
     *
     * <p>The request materializes one tree string before formatter callbacks begin. Reusing it here avoids copying the
     * complete tree once for every opaque directive-argument gap.
     *
     * @param previous preceding direct element
     * @param current following direct element
     * @return exact intervening source text
     */
    @NotNull
    private String sourceGap(@NotNull final SyntaxElement previous, @NotNull final SyntaxElement current) {
        return this.source.substring(previous.range().end(), current.range().start());
    }

    /**
     * Reports whether text contains CR or LF.
     *
     * @param text text to inspect
     * @return {@code true} for physical multi-line text
     */
    private boolean hasLineTerminator(@NotNull final String text) {
        for (int index = 0; index < text.length(); index++) {
            this.cancellation.checkCancelled();
            final char character = text.charAt(index);
            if (character == '\r' || character == '\n') {
                return true;
            }
        }
        return false;
    }

    /**
     * Collects requested trivia from every token in document order.
     *
     * @param node syntax subtree to scan
     * @param kind requested XINI trivia kind
     * @param cancellation token checked during token and trivia walks
     * @return matching text, possibly empty
     */
    @NotNull
    private static String descendantTriviaText(@NotNull final SyntaxNode node, @NotNull final XiniKind kind,
                                               @NotNull final Cancellation cancellation) {
        final StringBuilder result = new StringBuilder();
        for (final SyntaxToken token : node.descendantTokens()) {
            cancellation.checkCancelled();
            for (final SyntaxTrivia piece : token.leadingTrivia()) {
                cancellation.checkCancelled();
                if (XiniKind.of(piece.kind()) == kind) {
                    result.append(piece.text());
                }
            }
            for (final SyntaxTrivia piece : token.trailingTrivia()) {
                cancellation.checkCancelled();
                if (XiniKind.of(piece.kind()) == kind) {
                    result.append(piece.text());
                }
            }
        }
        return result.toString();
    }

    /**
     * Concatenates trivia text of one requested kind in list order.
     *
     * @param trivia positioned trivia list
     * @param kind requested XINI trivia kind
     * @return matching text, possibly empty
     */
    @NotNull
    private String triviaText(@NotNull final List<SyntaxTrivia> trivia, @NotNull final XiniKind kind) {
        final StringBuilder result = new StringBuilder();
        for (final SyntaxTrivia piece : trivia) {
            this.cancellation.checkCancelled();
            if (XiniKind.of(piece.kind()) == kind) {
                result.append(piece.text());
            }
        }
        return result.toString();
    }
}
