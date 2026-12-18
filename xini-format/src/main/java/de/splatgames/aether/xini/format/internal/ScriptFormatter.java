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
import de.splatgames.aether.nodes.format.cst.FormatContext;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Builds canonical documents for nodes inside structured script bodies.
 *
 * <p>The formatter keeps every source line break, adds structural breaks only inside already multi-line groups and
 * emits every significant token exactly once. It works on direct elements only; source-wide line facts come from the
 * immutable {@link ScriptRegions} index, so nested trees are never rescanned.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
final class ScriptFormatter {

    /**
     * Request-local source region and line-break index.
     */
    @NotNull
    private final ScriptRegions regions;

    /**
     * Maximum number of empty lines retained between script elements.
     */
    @Range(from = 0, to = 100)
    private final int maxBlankLines;

    /**
     * Token checked by every proportional direct-element and trivia loop.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Creates one request-local script layout operation.
     *
     * @param regions precomputed script-region index
     * @param maxBlankLines maximum retained blank lines in {@code [0, 100]}
     * @param cancellation token checked during formatting
     * @throws NullPointerException if a reference argument is {@code null}
     */
    ScriptFormatter(@NotNull final ScriptRegions regions,
                    @Range(from = 0, to = 100) final int maxBlankLines,
                    @NotNull final Cancellation cancellation) {
        this.regions = Objects.requireNonNull(regions, "regions");
        this.maxBlankLines = Math.max(0, Math.min(100, maxBlankLines));
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
    }

    /**
     * Builds a script document from already completed child documents.
     *
     * <p>A spaced whole-body symbol shape remains verbatim because dot jointness affects parser classification. A node
     * with dangling comments likewise remains verbatim unless a direct bracket group can place those comments safely.
     *
     * @param node current script node
     * @param context active formatter context
     * @return complete layout excluding comments owned by {@code node}
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    Doc format(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(context, "context");
        this.cancellation.checkCancelled();
        if (this.regions.isSymbolShaped(node) || this.regions.isTextBlockInterpolation(node)) {
            return context.verbatim(node);
        }

        final XiniKind kind = XiniKind.KINDS.require(node.kind());
        if ((kind == XiniKind.COMPUTED_VALUE || kind == XiniKind.FN_ITEM || kind == XiniKind.CHECK_ITEM
                || kind == XiniKind.SCRIPT_BLOCK) && this.regions.hasSplitBlockComment(node)) {
            return context.verbatim(node);
        }
        final List<SyntaxElement> elements = node.elements();
        final boolean dangling = !context.comments().dangling(node).isEmpty();
        if (hasDirectTokenComment(elements)) {
            return context.verbatim(node);
        }
        final Group group = this.findGroup(elements, kind);
        if (dangling && (group == null || !group.brace())) {
            return context.verbatim(node);
        }
        if (group != null) {
            return this.group(node, elements, group, dangling, context);
        }
        return this.join(kind, elements, context);
    }

    /**
     * Builds a direct bracket group and any head before its opener.
     *
     * @param node group-owning node
     * @param elements direct elements of {@code node}
     * @param group opener and closer positions
     * @param dangling whether the node owns dangling comments
     * @param context active formatter context
     * @return complete group layout
     */
    @NotNull
    private Doc group(@NotNull final SyntaxNode node, @NotNull final List<SyntaxElement> elements,
                      @NotNull final Group group, final boolean dangling,
                      @NotNull final FormatContext context) {
        final ArrayList<Doc> result = new ArrayList<>();
        if (group.openIndex() > 0) {
            final List<SyntaxElement> head = elements.subList(0, group.openIndex());
            result.add(this.join(XiniKind.KINDS.require(node.kind()), head, context));
            result.add(this.boundaryBeforeGroup(XiniKind.KINDS.require(node.kind()),
                    elements.get(group.openIndex() - 1), elements.get(group.openIndex()),
                    group.openIndex() - 1));
        }

        final SyntaxToken opener = (SyntaxToken) elements.get(group.openIndex());
        final SyntaxToken closer = (SyntaxToken) elements.get(group.closeIndex());
        final Inner inner = this.inner(elements, group);
        final boolean multiline = dangling || this.isMultiline(node, opener, closer, inner, group);
        if (!multiline) {
            result.add(this.singleLineGroup(opener, closer, inner, context));
        } else {
            final boolean inlineOpeningLineComment = !inner.elements().isEmpty()
                    && inner.elements().getFirst() instanceof SyntaxNode && hasLineComment(opener.trailingTrivia());
            result.add(this.multiLineGroup(opener, closer, inner, group.brace(), dangling, inlineOpeningLineComment,
                    node, context));
        }
        return Docs.concat(result);
    }

    /**
     * Returns a source-preserving boundary between a completed head and its group opener.
     *
     * <p>A kept break is wrapped in one closed continuation indentation. The group begins afterward, preserving token
     * order while preventing the continuation from capturing the group's structural body indentation.
     *
     * @param parent kind of the group-owning node
     * @param left final head element
     * @param right opener token
     * @param leftIndex index of the final head element
     * @return horizontal spacing or a closed kept-break continuation
     */
    @NotNull
    private Doc boundaryBeforeGroup(@NotNull final XiniKind parent, @NotNull final SyntaxElement left,
                                    @NotNull final SyntaxElement right, final int leftIndex) {
        if (this.regions.hasBreakBetween(left, right)) {
            return Docs.indent(this.keptBreak(left, right));
        }
        return Docs.text(ScriptSpacing.gap(parent, left, right, leftIndex));
    }

    /**
     * Resolves group contents, flattening the body wrapper used by computed values and script item blocks.
     *
     * @param elements direct owner elements
     * @param group opener and closer positions
     * @return inner elements and their spacing parent kind
     */
    @NotNull
    private Inner inner(@NotNull final List<SyntaxElement> elements, @NotNull final Group group) {
        final List<SyntaxElement> direct = elements.subList(group.openIndex() + 1, group.closeIndex());
        if (direct.size() == 1 && direct.getFirst() instanceof final SyntaxNode body
                && XiniKind.of(body.kind()) == XiniKind.SCRIPT_BODY) {
            return new Inner(XiniKind.SCRIPT_BODY, body.elements(), body);
        }
        return new Inner(group.parentKind(), direct, null);
    }

    /**
     * Selects whether a group retains or receives structural line breaks.
     *
     * @param node group-owning node
     * @param opener opening token
     * @param closer closing token
     * @param inner resolved direct inner elements
     * @param group group metadata
     * @return {@code true} for a multi-line group
     */
    private boolean isMultiline(@NotNull final SyntaxNode node, @NotNull final SyntaxToken opener,
                                @NotNull final SyntaxToken closer, @NotNull final Inner inner,
                                @NotNull final Group group) {
        if (this.regions.isInsideInterpolation(node)) {
            return false;
        }
        if (group.brace()) {
            return this.regions.hasBreakInside(node);
        }
        if (inner.elements().isEmpty()) {
            return this.regions.hasBreakBetween(opener, closer);
        }
        if (this.regions.hasBreakBetween(opener, inner.elements().getFirst())
                || this.regions.hasBreakBetween(inner.elements().getLast(), closer)) {
            return true;
        }
        for (int index = 1; index < inner.elements().size(); index++) {
            this.cancellation.checkCancelled();
            if (this.regions.hasBreakBetween(inner.elements().get(index - 1), inner.elements().get(index))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Builds a compact group with kind-specific interior padding.
     *
     * @param opener opening token
     * @param closer closing token
     * @param inner resolved inner elements
     * @param context active formatter context
     * @return one-line group layout
     */
    @NotNull
    private Doc singleLineGroup(@NotNull final SyntaxToken opener, @NotNull final SyntaxToken closer,
                                @NotNull final Inner inner, @NotNull final FormatContext context) {
        if (inner.elements().isEmpty()) {
            return Docs.concat(context.token(opener), context.token(closer));
        }
        final String padding = XiniKind.of(opener.kind()) == XiniKind.L_BRACE
                || XiniKind.of(opener.kind()) == XiniKind.SCRIPT_OPEN ? " " : "";
        final ArrayList<Doc> contents = new ArrayList<>();
        if (inner.body() != null) {
            contents.add(context.leadingComments(inner.body()));
        }
        contents.add(this.join(inner.parentKind(), inner.elements(), context));
        if (inner.body() != null) {
            contents.add(context.trailingComments(inner.body()));
        }
        return Docs.concat(context.token(opener), Docs.text(padding),
                Docs.concat(contents), Docs.text(padding), context.token(closer));
    }

    /**
     * Builds a broken group with one indentation level and structural inner separators.
     *
     * @param opener opening token
     * @param closer closing token
     * @param inner resolved inner elements
     * @param brace whether node-to-node boundaries receive structural breaks
     * @param dangling whether the owner has dangling comments
     * @param inlineOpeningLineComment whether a dangling line comment follows the opener with a body
     * @param owner comment owner for dangling comments
     * @param context active formatter context
     * @return multi-line group layout
     */
    @NotNull
    private Doc multiLineGroup(@NotNull final SyntaxToken opener, @NotNull final SyntaxToken closer,
                               @NotNull final Inner inner, final boolean brace, final boolean dangling,
                               final boolean inlineOpeningLineComment, @NotNull final SyntaxNode owner,
                               @NotNull final FormatContext context) {
        final ArrayList<Doc> body = new ArrayList<>();
        if (!inlineOpeningLineComment) {
            body.add(Docs.hardLine());
        }
        if (inner.body() != null) {
            body.add(context.leadingComments(inner.body()));
        }
        for (int index = 0; index < inner.elements().size(); index++) {
            this.cancellation.checkCancelled();
            final SyntaxElement current = inner.elements().get(index);
            if (index > 0) {
                final SyntaxElement previous = inner.elements().get(index - 1);
                body.add(this.innerSeparator(inner.parentKind(), previous, current, index - 1, brace));
            }
            body.add(index == 0 && inlineOpeningLineComment
                    ? elementWithoutLeadingComments(current, context) : element(current, context));
        }
        if (inner.body() != null) {
            body.add(context.trailingComments(inner.body()));
        }
        if (dangling && !inlineOpeningLineComment) {
            if (!inner.elements().isEmpty()) {
                body.add(Docs.hardLine());
            }
            body.add(context.danglingComments(owner));
        }
        final Doc openingComment = inlineOpeningLineComment
                ? Docs.concat(Docs.text(" "), context.leadingComments((SyntaxNode) inner.elements().getFirst()))
                : Docs.empty();
        return Docs.concat(context.token(opener), Docs.indent(Docs.concat(openingComment, Docs.concat(body))),
                Docs.hardLine(), context.token(closer));
    }

    /**
     * Selects a kept, structural or horizontal separator inside a multi-line group.
     *
     * @param parent spacing-parent kind
     * @param left preceding inner element
     * @param right following inner element
     * @param leftIndex index of {@code left} among inner elements
     * @param brace whether node-to-node boundaries receive structural breaks
     * @return separator document
     */
    @NotNull
    private Doc innerSeparator(@NotNull final XiniKind parent, @NotNull final SyntaxElement left,
                               @NotNull final SyntaxElement right, final int leftIndex, final boolean brace) {
        if (this.regions.hasBreakBetween(left, right)) {
            return this.keptBreak(left, right);
        }
        final SyntaxToken last = lastToken(left);
        if (last != null) {
            final XiniKind lastKind = XiniKind.of(last.kind());
            if (lastKind == XiniKind.COMMA || lastKind == XiniKind.SEMI) {
                return Docs.hardLine();
            }
        }
        if (brace && left instanceof SyntaxNode && right instanceof SyntaxNode) {
            return Docs.hardLine();
        }
        return Docs.text(ScriptSpacing.gap(parent, left, right, leftIndex));
    }

    /**
     * Joins direct elements, opening one continuation indentation at the first retained line break.
     *
     * @param parent direct parent kind used by the spacing table
     * @param elements ordered direct elements
     * @param context active formatter context
     * @return joined element layout
     */
    @NotNull
    private Doc join(@NotNull final XiniKind parent, @NotNull final List<SyntaxElement> elements,
                     @NotNull final FormatContext context) {
        if (elements.isEmpty()) {
            return Docs.empty();
        }
        final ArrayList<Doc> head = new ArrayList<>();
        final ArrayList<Doc> continuation = new ArrayList<>();
        boolean continuing = false;
        head.add(element(elements.getFirst(), context));
        for (int index = 1; index < elements.size(); index++) {
            this.cancellation.checkCancelled();
            final SyntaxElement previous = elements.get(index - 1);
            final SyntaxElement current = elements.get(index);
            final boolean kept = this.regions.hasBreakBetween(previous, current);
            if (kept && !continuing) {
                continuing = true;
                continuation.add(this.keptBreak(previous, current));
                continuation.add(element(current, context));
            } else if (continuing) {
                continuation.add(kept ? this.keptBreak(previous, current)
                        : Docs.text(ScriptSpacing.gap(parent, previous, current, index - 1)));
                continuation.add(element(current, context));
            } else {
                head.add(Docs.text(ScriptSpacing.gap(parent, previous, current, index - 1)));
                head.add(element(current, context));
            }
        }
        if (continuing) {
            head.add(Docs.indent(Docs.concat(continuation)));
        }
        return Docs.concat(head);
    }

    /**
     * Builds a hard-line separator with source blank lines retained up to the request cap.
     *
     * @param left preceding direct element
     * @param right following direct element
     * @return one or more hard-line documents
     */
    @NotNull
    private Doc keptBreak(@NotNull final SyntaxElement left, @NotNull final SyntaxElement right) {
        final int newlineCount = this.newlinesBeforeFirstComment(left, right);
        final int blankLines = Math.min(this.maxBlankLines, Math.max(0, newlineCount - 1));
        final ArrayList<Doc> lines = new ArrayList<>(blankLines + 1);
        for (int index = 0; index <= blankLines; index++) {
            lines.add(Docs.hardLine());
        }
        return Docs.concat(lines);
    }

    /**
     * Counts newline trivia in a semantic gap until its first own-line script comment.
     *
     * @param left preceding direct element
     * @param right following direct element
     * @return number of newline trivia pieces before the first comment
     */
    private int newlinesBeforeFirstComment(@NotNull final SyntaxElement left,
                                           @NotNull final SyntaxElement right) {
        final SyntaxToken leftToken = lastToken(left);
        final SyntaxToken rightToken = firstToken(right);
        if (leftToken == null || rightToken == null) {
            return 1;
        }
        int count = 0;
        for (final SyntaxTrivia trivia : leftToken.trailingTrivia()) {
            this.cancellation.checkCancelled();
            final XiniKind kind = XiniKind.of(trivia.kind());
            if (kind != null && XiniKindSets.SCRIPT_COMMENTS.contains(kind.kind()) && count > 0) {
                return count;
            }
            if (kind == XiniKind.NEWLINE) {
                count++;
            }
        }
        for (final SyntaxTrivia trivia : rightToken.leadingTrivia()) {
            this.cancellation.checkCancelled();
            final XiniKind kind = XiniKind.of(trivia.kind());
            if (kind != null && XiniKindSets.SCRIPT_COMMENTS.contains(kind.kind()) && count > 0) {
                return count;
            }
            if (kind == XiniKind.NEWLINE) {
                count++;
            }
        }
        return count;
    }

    /**
     * Reports whether direct comment attachment lacks a safe structured placement.
     *
     * <p>Block comments and line comments after words remain verbatim because moving them can change their attachment.
     * A line comment after script punctuation is emitted as a trailing suffix and remains on that line.
     *
     * @param elements direct elements of one node
     * @return {@code true} when the node must remain verbatim for comment preservation
     */
    private static boolean hasDirectTokenComment(@NotNull final List<SyntaxElement> elements) {
        for (final SyntaxElement element : elements) {
            if (!(element instanceof final SyntaxToken token)) {
                continue;
            }
            final List<SyntaxTrivia> trivia = token.trailingTrivia();
            if (hasBlockComment(trivia) || (hasLineComment(trivia) && !isSafeLineCommentAnchor(token))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether trivia includes a block comment.
     *
     * @param trivia ordered token trivia
     * @return {@code true} when one trivia piece is a block comment
     */
    private static boolean hasBlockComment(@NotNull final List<SyntaxTrivia> trivia) {
        for (final SyntaxTrivia piece : trivia) {
            if (XiniKind.of(piece.kind()) == XiniKind.BLOCK_COMMENT) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether trivia includes a line comment.
     *
     * @param trivia ordered token trivia
     * @return {@code true} when one trivia piece is a line comment
     */
    private static boolean hasLineComment(@NotNull final List<SyntaxTrivia> trivia) {
        for (final SyntaxTrivia piece : trivia) {
            if (XiniKind.of(piece.kind()) == XiniKind.LINE_COMMENT) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a token can retain a trailing line comment through structured layout.
     *
     * @param token direct token carrying the comment
     * @return {@code true} when the token is script punctuation or an operator
     */
    private static boolean isSafeLineCommentAnchor(@NotNull final SyntaxToken token) {
        return switch (XiniKind.KINDS.require(token.kind())) {
            case L_BRACE, COMMA, SEMI, EQUALS, LT, GT, QUESTION, ARROW, DOT_DOT, DOT_DOT_EQ, FAT_ARROW, EQ_EQ,
                    BANG_EQ, LT_EQ, PLUS, MINUS, STAR, SLASH, PERCENT, PLUS_PERCENT, MINUS_PERCENT, STAR_PERCENT,
                    PLUS_PIPE, MINUS_PIPE, STAR_PIPE, AMP, PIPE, CARET, BANG, SHL, AMP_AMP, PIPE_PIPE,
                    QUESTION_QUESTION, PLUS_EQ, MINUS_EQ, STAR_EQ, SLASH_EQ, PERCENT_EQ, AMP_EQ, PIPE_EQ, CARET_EQ,
                    SHL_EQ, GT_EQ, SHR, SHR_EQ -> true;
            default -> false;
        };
    }

    /**
     * Finds the first direct opener whose matching closer is the final direct element.
     *
     * @param elements direct node elements
     * @param parentKind kind of the node that owns the elements
     * @return group metadata, or {@code null} when the node has no complete direct group
     */
    @Nullable
    private Group findGroup(@NotNull final List<SyntaxElement> elements, @NotNull final XiniKind parentKind) {
        if (elements.size() < 2 || !(elements.getLast() instanceof final SyntaxToken closer)) {
            return null;
        }
        final XiniKind closeKind = XiniKind.of(closer.kind());
        for (int index = 0; index < elements.size() - 1; index++) {
            this.cancellation.checkCancelled();
            if (!(elements.get(index) instanceof final SyntaxToken opener)) {
                continue;
            }
            final XiniKind openKind = XiniKind.of(opener.kind());
            if (matchingCloser(openKind) == closeKind) {
                return new Group(index, elements.size() - 1, parentKind,
                        openKind == XiniKind.L_BRACE || openKind == XiniKind.SCRIPT_OPEN);
            }
        }
        return null;
    }

    /**
     * Returns the matching closer of a supported direct opener.
     *
     * @param opener candidate opening kind, possibly {@code null}
     * @return matching closer kind, or {@code null}
     */
    @Nullable
    private static XiniKind matchingCloser(@Nullable final XiniKind opener) {
        return switch (opener) {
            case L_BRACE -> XiniKind.R_BRACE;
            case L_PAREN -> XiniKind.R_PAREN;
            case L_BRACKET -> XiniKind.R_BRACKET;
            case SCRIPT_OPEN -> XiniKind.SCRIPT_CLOSE;
            case null, default -> null;
        };
    }

    /**
     * Converts one direct element to its already completed child or exact token document.
     *
     * @param element direct syntax element
     * @param context active formatter context
     * @return element document
     */
    @NotNull
    private static Doc element(@NotNull final SyntaxElement element, @NotNull final FormatContext context) {
        return element instanceof final SyntaxNode child ? context.doc(child) : context.token((SyntaxToken) element);
    }

    /**
     * Converts a node while its leading comments are emitted beside the enclosing opener.
     *
     * @param element first inner element with a comment already emitted by its group
     * @param context active formatter context
     * @return element document excluding already-emitted leading comments
     */
    @NotNull
    private static Doc elementWithoutLeadingComments(@NotNull final SyntaxElement element,
                                                     @NotNull final FormatContext context) {
        if (element instanceof final SyntaxNode child) {
            return Docs.concat(context.docWithoutComments(child), context.trailingComments(child));
        }
        return context.token((SyntaxToken) element);
    }

    /**
     * Returns the first token represented by an element.
     *
     * @param element token or node boundary
     * @return direct token or first descendant token, possibly {@code null}
     */
    @Nullable
    private static SyntaxToken firstToken(@NotNull final SyntaxElement element) {
        return element instanceof final SyntaxToken token ? token : ((SyntaxNode) element).firstToken();
    }

    /**
     * Returns the last token represented by an element.
     *
     * @param element token or node boundary
     * @return direct token or last descendant token, possibly {@code null}
     */
    @Nullable
    private static SyntaxToken lastToken(@NotNull final SyntaxElement element) {
        return element instanceof final SyntaxToken token ? token : ((SyntaxNode) element).lastToken();
    }

    /**
     * Describes one complete direct bracket group.
     *
     * @param openIndex direct opener index
     * @param closeIndex final closer index
     * @param parentKind owner kind used for default inner spacing
     * @param brace whether the group uses brace rules
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Group(int openIndex, int closeIndex, @NotNull XiniKind parentKind, boolean brace) {
    }

    /**
     * Describes resolved elements directly inside one group.
     *
     * @param parentKind spacing parent for the elements
     * @param elements ordered inner elements
     * @param body flattened body wrapper whose own comments remain to be emitted, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Inner(@NotNull XiniKind parentKind, @NotNull List<SyntaxElement> elements,
                         @Nullable SyntaxNode body) {
    }
}
