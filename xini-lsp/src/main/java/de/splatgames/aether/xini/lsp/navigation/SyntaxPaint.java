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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightModifier;
import de.splatgames.aether.nodes.ide.highlight.HighlightSink;
import de.splatgames.aether.nodes.ide.highlight.TokenClassifier;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.TokenAtOffset;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import de.splatgames.aether.xini.model.type.AnnotationNames;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.ScriptModuleNames;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.view.entry.TypeReferenceView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Paints the syntactic highlight of a file and leaves every secret value out.
 *
 * <p>The language server paints syntax itself instead of handing a classifier to the host, because a classifier sees
 * token kinds and not secrets: a recovered or valid value of a {@code secret} entry has the kinds of any other value.
 * A piece that overlaps a masked range gets no token, and no value piece gets one when every value of the file is
 * opaque. The kinds are those of the shared classifier; pieces are emitted before the semantic tokens so that a
 * semantic token wins an equal range. An attribute such as {@code @deprecated} is one {@code decorator}, its
 * {@code @} and its name alike, except in an inactive branch, where it has no token; any other {@code @}, as in a
 * binding pattern, is an operator.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SyntaxPaint {

    /**
     * Pieces walked between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Prevents construction of the static helper.
     *
     * @throws AssertionError always
     */
    private SyntaxPaint() {
        throw new AssertionError("no instances");
    }

    /**
     * Emits the classified pieces of a tree that touch a range and show no secret.
     *
     * @param root the parsed syntax root
     * @param range the requested range, or {@code null} for the whole document
     * @param classifier the syntax classifier
     * @param secrets the masked ranges of the file
     * @param names the meanings that the file gives to the type names of its keys
     * @param inactive the inactive branches of the document, ascending, in the coordinates of its text
     * @param docs whether the version of the file reads documentation comments; otherwise one in a script is painted
     *             as any other comment
     * @param sink the emission sink
     * @param cancellation request cancellation
     * @throws NullPointerException if an argument other than {@code range} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    static void paint(@NotNull final SyntaxNode root, @Nullable final TextRange range,
                      @NotNull final TokenClassifier classifier, @NotNull final SecretView secrets,
                      @NotNull final AnnotationNames names, @NotNull final List<TextRange> inactive,
                      final boolean docs,
                      @NotNull final HighlightSink sink, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(classifier, "classifier");
        Objects.requireNonNull(secrets, "secrets");
        Objects.requireNonNull(names, "names");
        Objects.requireNonNull(inactive, "inactive");
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(cancellation, "cancellation");
        SyntaxToken token = firstToken(root, range);
        int steps = 0;
        while (token != null && (range == null || token.fullRange().start() < range.end())) {
            final GreenToken green = token.green();
            int position = token.fullRange().start();
            for (final GreenTrivia trivia : green.leadingTrivia()) {
                if (++steps % POLL_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                final int end = position + trivia.text().length();
                piece(position, end, trivia.kind(), range, classifier, secrets, docs, sink);
                position = end;
            }
            final int tokenEnd = position + green.tokenText().length();
            if (++steps % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            if (builtInType(token, names) != null) {
                builtIn(position, tokenEnd, range, secrets, sink);
            } else if (modulePart(token)) {
                semantic(position, tokenEnd, XiniSemanticTokens.MODULE, 0, range, secrets, sink);
            } else if (attributePart(token)) {
                if (!inside(inactive, position, tokenEnd)) {
                    semantic(position, tokenEnd, HighlightKind.DECORATOR, 0, range, secrets, sink);
                }
            } else if (token.kind().equals(XiniKind.AT.kind())) {
                semantic(position, tokenEnd, HighlightKind.OPERATOR, 0, range, secrets, sink);
            } else {
                piece(position, tokenEnd, token.kind(), range, classifier, secrets, docs, sink);
            }
            position = tokenEnd;
            for (final GreenTrivia trivia : green.trailingTrivia()) {
                if (++steps % POLL_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                final int end = position + trivia.text().length();
                piece(position, end, trivia.kind(), range, classifier, secrets, docs, sink);
                position = end;
            }
            token = token.nextToken();
        }
    }

    /**
     * Finds the first token whose full range can touch the request.
     *
     * @param root the parsed syntax root
     * @param range the request range, or {@code null}
     * @return the first candidate token, or {@code null} for a tree without tokens
     */
    @Nullable
    private static SyntaxToken firstToken(@NotNull final SyntaxNode root, @Nullable final TextRange range) {
        if (range == null) {
            return root.firstToken();
        }
        final TokenAtOffset at = root.tokenAtOffset(range.start());
        if (at.left() != null && at.left().fullRange().end() > range.start()) {
            return at.left();
        }
        if (at.right() != null) {
            return at.right();
        }
        return at.left();
    }

    /**
     * Finds the built-in type that a token names in a key's type annotation.
     *
     * <p>A name that the file declares or imports has that meaning, except for a primitive type, which no file can
     * take. A name behind the library module always is a built-in type, one behind another module never is. The names
     * in scripts get their tokens from the semantic sites, which read the script syntax.
     *
     * @param token a significant token
     * @param names the meanings that the file gives to the type names of its keys
     * @return the name of the type in the library, which differs from the token under an import with an alias, or
     *         {@code null} when the token names no built-in type
     */
    @Nullable
    static String builtInType(@NotNull final SyntaxToken token, @NotNull final AnnotationNames names) {
        if (!token.kind().equals(XiniKind.IDENT.kind())) {
            return null;
        }
        final SyntaxNode parent = token.parent();
        if (!parent.kind().equals(XiniKind.TYPE_REFERENCE.kind())) {
            return null;
        }
        final TypeReferenceView reference = new TypeReferenceView(parent);
        if (!token.equals(reference.nameToken())) {
            return null;
        }
        final String name = ScriptIdentifiers.normalize(token.text());
        if (!reference.qualifier().isEmpty()) {
            return CheckType.isBuiltInName(name) && ScriptModuleNames.isPrelude(String.join(".",
                    reference.qualifier().stream().map(SyntaxToken::text).toList())) ? name : null;
        }
        final AnnotationNames.Meaning meaning = CheckType.isPrimitiveName(name) ? null : names.find(name);
        if (meaning == null) {
            return CheckType.isBuiltInName(name) ? name : null;
        }
        return AnnotationNames.PRELUDE.equals(meaning.module()) && CheckType.isBuiltInName(meaning.name())
                ? meaning.name() : null;
    }

    /**
     * Emits a built-in type name as a {@code type} of the default library when it is requested and shows no secret.
     *
     * @param start the piece start
     * @param end the piece end
     * @param range the request range, or {@code null}
     * @param secrets the masked ranges of the file
     * @param sink the emission sink
     */
    private static void builtIn(final int start, final int end, @Nullable final TextRange range,
                                @NotNull final SecretView secrets, @NotNull final HighlightSink sink) {
        semantic(start, end, HighlightKind.TYPE, HighlightModifier.DEFAULT_LIBRARY.mask(), range, secrets, sink);
    }

    /**
     * Reports whether a token is a name of the module path in front of the {@code ::} of a type annotation, as
     * {@code units} in {@code skyharbor.units::Ticks}.
     *
     * @param token a token of the tree
     * @return whether the token names a module
     */
    private static boolean modulePart(@NotNull final SyntaxToken token) {
        if (!token.kind().equals(XiniKind.IDENT.kind())) {
            return false;
        }
        final SyntaxNode qualifier = token.parent();
        final SyntaxNode reference =
                qualifier.kind().equals(XiniKind.TYPE_QUALIFIER.kind()) ? qualifier.parent() : null;
        return reference != null && reference.kind().equals(XiniKind.TYPE_REFERENCE.kind())
                && new TypeReferenceView(reference).qualifier().contains(token);
    }

    /**
     * Reports whether a token is the {@code @} or the name of an attribute, as both halves of {@code @deprecated}.
     *
     * <p>The editor's tree may hold a script without its item structure, so the tokens decide: an attribute is an
     * {@code @} followed by a name, while the {@code @} of a binding pattern always follows the bound name.
     *
     * @param token a token of the tree
     * @return whether the token belongs to an attribute's head
     */
    private static boolean attributePart(@NotNull final SyntaxToken token) {
        if (token.kind().equals(XiniKind.AT.kind())) {
            return attributeSign(token);
        }
        final SyntaxToken previous = token.previousToken();
        return token.kind().equals(XiniKind.IDENT.kind()) && previous != null
                && previous.kind().equals(XiniKind.AT.kind()) && attributeSign(previous);
    }

    /**
     * Reports whether an {@code @} opens an attribute: a name follows it and none stands before it.
     *
     * @param at an {@code @} token
     * @return whether the sign opens an attribute
     */
    private static boolean attributeSign(@NotNull final SyntaxToken at) {
        final SyntaxToken next = at.nextToken();
        final SyntaxToken previous = at.previousToken();
        return next != null && next.kind().equals(XiniKind.IDENT.kind())
                && (previous == null || !previous.kind().equals(XiniKind.IDENT.kind()));
    }

    /**
     * Reports whether a piece overlaps one of the inactive branches.
     *
     * @param inactive ascending inactive ranges
     * @param start the piece start
     * @param end the piece end
     * @return whether the piece lies in an inactive branch
     */
    private static boolean inside(@NotNull final List<TextRange> inactive, final int start, final int end) {
        for (final TextRange branch : inactive) {
            if (branch.start() >= end) {
                return false;
            }
            if (start < branch.end()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Emits one token of a fixed kind unless it lies outside the range or in a masked range.
     *
     * @param start the start offset
     * @param end the end offset
     * @param kind the token kind
     * @param modifiers the modifier mask
     * @param range the requested range, or {@code null}
     * @param secrets masked ranges of the document
     * @param sink the emission sink
     */
    private static void semantic(final int start, final int end, @NotNull final HighlightKind kind, final int modifiers,
                                 @Nullable final TextRange range, @NotNull final SecretView secrets,
                                 @NotNull final HighlightSink sink) {
        if (start == end || range != null && (start >= range.end() || end <= range.start())
                || secrets.opaque(start, end)) {
            return;
        }
        sink.token(start, end, kind, modifiers);
    }

    /**
     * Emits one piece when it is classified, requested and shows no secret.
     *
     * @param start the piece start
     * @param end the piece end
     * @param kind the token or trivia kind
     * @param range the request range, or {@code null}
     * @param classifier the syntax classifier
     * @param secrets the masked ranges of the file
     * @param docs whether a documentation comment of a script is painted as one
     * @param sink the emission sink
     */
    private static void piece(final int start, final int end, @NotNull final SyntaxKind kind,
                              @Nullable final TextRange range, @NotNull final TokenClassifier classifier,
                              @NotNull final SecretView secrets, final boolean docs,
                              @NotNull final HighlightSink sink) {
        if (start == end || range != null && (start >= range.end() || end <= range.start())) {
            return;
        }
        if (kind.equals(XiniKind.DOC_LINE.kind()) || kind.equals(XiniKind.INNER_DOC_LINE.kind())
                || docs && kind.equals(XiniKind.DOC_COMMENT.kind())) {
            semantic(start, end, HighlightKind.COMMENT, HighlightModifier.DOCUMENTATION.mask(), range, secrets, sink);
            return;
        }
        final HighlightKind highlight = classifier.classify(kind);
        if (highlight == null) {
            return;
        }
        final boolean value = XiniKindSets.STRINGS.contains(kind) || XiniKindSets.NUMBER_LITERALS.contains(kind)
                || kind.equals(XiniKind.BARE_VALUE.kind()) || kind.equals(XiniKind.TEMPLATE_START.kind())
                || kind.equals(XiniKind.TEMPLATE_TEXT.kind()) || kind.equals(XiniKind.TEMPLATE_END.kind());
        if (value ? secrets.valueOpaque(start, end) : secrets.opaque(start, end)) {
            return;
        }
        sink.token(start, end, highlight, 0);
    }
}
