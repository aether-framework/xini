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

package de.splatgames.aether.xini.model.library;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Reads the documentation comments of a file from its syntax tree.
 *
 * <h2>Contract</h2>
 *
 * <p>Only lines that the lexer took as documentation are read, so a tree that was parsed without documentation comments
 * has none, whatever its comments look like. The exception is the tree of a script, where {@code ///} lines are
 * documentation in every version; a caller that shows them checks the version of the file. The texts are split into
 * description and tags like those of a library file. A {@code //!} line that the parser refuses, behind a {@code ///}
 * line or inside a condition, is no file doc. The ranges of the examples are positions in the parsed file.
 *
 * <p>The result repeats what the author of the file wrote. A doc comment of a {@code secret} key may contain the value
 * of the key, so a caller that shows the text masks it first.
 *
 * <p>The methods report no error and accept the tree of a broken file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LibraryDoc
 */
@ApiStatus.Internal
public final class FileDocs {

    /**
     * Number of characters of a documentation mark.
     */
    private static final int MARK_LENGTH = 3;

    /**
     * Prevents instantiation.
     */
    private FileDocs() {
    }

    /**
     * Reads the doc comment of a declaration: the {@code ///} lines above its first token that no blank line separates
     * from it.
     *
     * @param declaration node of a property, a section, a unit, a script declaration or a {@code #define}
     * @return the doc comment, or {@code null} when there is no such line
     * @throws NullPointerException if {@code declaration} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static LibraryDoc of(@NotNull final SyntaxNode declaration) {
        final SyntaxToken first = Objects.requireNonNull(declaration, "declaration").firstToken();
        if (first == null) {
            return null;
        }
        final List<LibraryDocReader.Line> lines = new ArrayList<>();
        boolean emptyLine = true;
        int offset = first.fullRange().start();
        for (final SyntaxTrivia trivia : first.leadingTrivia()) {
            final int start = offset;
            offset += trivia.text().length();
            final XiniKind kind = XiniKind.of(trivia.kind());
            if (kind == XiniKind.NEWLINE) {
                if (emptyLine) {
                    lines.clear();
                }
                emptyLine = true;
            } else if (kind != XiniKind.WHITESPACE) {
                emptyLine = false;
                if (kind == XiniKind.DOC_LINE || kind == XiniKind.DOC_COMMENT) {
                    lines.add(line(trivia, start));
                }
            }
        }
        return lines.isEmpty() ? null : LibraryDocReader.read(lines);
    }

    /**
     * Reads the doc comment of a file: the {@code //!} lines above its first line that is neither a comment nor a
     * directive.
     *
     * @param tree tree of the file
     * @return the doc comment, or {@code null} when the header has no such line
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static LibraryDoc file(@NotNull final SyntaxTree tree) {
        final List<LibraryDocReader.Line> lines = new ArrayList<>();
        read(Objects.requireNonNull(tree, "tree"), lines, new HashSet<>());
        return lines.isEmpty() ? null : LibraryDocReader.read(lines);
    }

    /**
     * Tells where the lines of the doc comment of a file begin.
     *
     * @param tree tree of the file
     * @return the offsets of the {@code //!} marks of the lines that {@link #file(SyntaxTree)} reads
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static @Unmodifiable Set<Integer> fileLines(@NotNull final SyntaxTree tree) {
        final Set<Integer> starts = new HashSet<>();
        read(Objects.requireNonNull(tree, "tree"), new ArrayList<>(), starts);
        return Set.copyOf(starts);
    }

    /**
     * Collects the lines of the doc comment of a file.
     *
     * @param tree tree of the file
     * @param lines receives the lines for the reader
     * @param starts receives the offsets of their marks
     */
    private static void read(@NotNull final SyntaxTree tree, @NotNull final List<LibraryDocReader.Line> lines,
                             @NotNull final Set<Integer> starts) {
        boolean lineStart = true;
        boolean documented = false;
        int conditions = 0;
        for (final SyntaxToken token : tree.root().descendantTokens()) {
            int offset = token.fullRange().start();
            for (final SyntaxTrivia trivia : token.leadingTrivia()) {
                final int start = offset;
                offset += trivia.text().length();
                final XiniKind kind = XiniKind.of(trivia.kind());
                lineStart |= kind == XiniKind.NEWLINE;
                documented |= kind == XiniKind.DOC_LINE;
                if (kind == XiniKind.INNER_DOC_LINE && !documented && conditions == 0) {
                    lines.add(line(trivia, start));
                    starts.add(start);
                }
            }
            if (lineStart && !XiniKindSets.DIRECTIVE_KEYWORDS.contains(token.kind())) {
                break;
            }
            final XiniKind kind = XiniKind.of(token.kind());
            if (kind == XiniKind.KW_IF || kind == XiniKind.KW_IFDEF || kind == XiniKind.KW_IFNDEF) {
                conditions++;
            } else if (kind == XiniKind.KW_ENDIF && conditions > 0) {
                conditions--;
            }
            lineStart = false;
            for (final SyntaxTrivia trivia : token.trailingTrivia()) {
                lineStart |= XiniKind.of(trivia.kind()) == XiniKind.NEWLINE;
            }
        }
    }

    /**
     * Takes the mark and one blank behind it from a documentation line.
     *
     * @param trivia documentation line
     * @param start offset of the line in the file
     * @return the line for the reader
     */
    @NotNull
    private static LibraryDocReader.Line line(@NotNull final SyntaxTrivia trivia, final int start) {
        final String text = trivia.text();
        final boolean blank = text.length() > MARK_LENGTH
                && (text.charAt(MARK_LENGTH) == ' ' || text.charAt(MARK_LENGTH) == '\t');
        final int content = blank ? MARK_LENGTH + 1 : MARK_LENGTH;
        return new LibraryDocReader.Line(text.substring(content), start + content,
                start + text.length());
    }
}
