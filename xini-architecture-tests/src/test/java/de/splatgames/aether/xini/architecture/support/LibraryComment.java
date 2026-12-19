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
package de.splatgames.aether.xini.architecture.support;

import de.splatgames.aether.xini.architecture.support.LibraryDeclarations.Declared;
import de.splatgames.aether.xini.architecture.support.LibraryDeclarations.Kind;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import de.splatgames.aether.xini.model.library.LibraryPart;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Holds one doc comment of the library with its lines as written, so that a rule can see what
 * {@link LibraryDoc} leaves out or joins.
 *
 * @param part part that holds the comment
 * @param declared what the comment documents, or {@code null} for the comment of the whole file
 * @param lines lines without their comment marks, in the order written
 * @param doc the comment as tools read it
 * @author Erik Pförtner
 * @since 0.2.0
 */
public record LibraryComment(@NotNull LibraryPart part, @Nullable Declared declared,
                             @NotNull @Unmodifiable List<Line> lines, @NotNull LibraryDoc doc) {

    /**
     * Marks of a code block.
     */
    private static final String FENCE = "```";

    /**
     * Rejects missing components and copies the lines.
     *
     * @throws NullPointerException if a component other than {@code declared} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LibraryComment {
        Objects.requireNonNull(part, "part");
        lines = List.copyOf(Objects.requireNonNull(lines, "lines"));
        Objects.requireNonNull(doc, "doc");
    }

    /**
     * Reads the comment of every file and of every declaration. The variants of an enum share the comment of the enum,
     * which is read once.
     *
     * @param parts parts to read
     * @param declared declarations of the parts
     * @return the comments, those of the files first
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static @Unmodifiable List<LibraryComment> read(@NotNull final List<LibraryPart> parts,
                                                          @NotNull final List<Declared> declared) {
        Objects.requireNonNull(parts, "parts");
        Objects.requireNonNull(declared, "declared");
        final List<LibraryComment> result = new ArrayList<>();
        for (final LibraryPart part : parts) {
            result.add(new LibraryComment(part, null, lines(part, 0, part.text().length(), "//!"),
                    LibraryDoc.file(part.text())));
        }
        for (final Declared each : declared) {
            if (each.kind() != Kind.VARIANT) {
                result.add(new LibraryComment(each.part(), each,
                        lines(each.part(), each.range().start(), each.name().start(), "///"),
                        LibraryDoc.of(each.part().text(), each.range())));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Counts the lines up to an offset.
     *
     * @param part part that holds the offset
     * @param offset offset in the text of the part
     * @return the one-based line
     * @throws NullPointerException if {@code part} is {@code null}
     */
    public static int lineAt(@NotNull final LibraryPart part, final int offset) {
        Objects.requireNonNull(part, "part");
        return 1 + (int) part.text().substring(0, offset).chars().filter(unit -> unit == '\n').count();
    }

    /**
     * Names what the comment documents.
     *
     * @return the id of the declaration, or {@code the file}
     */
    @NotNull
    public String subject() {
        return this.declared == null ? "the file" : this.declared.id();
    }

    /**
     * Returns the line to report when no line of the comment is at fault.
     *
     * @return the line of the declared name, or the first line of the file
     */
    public int line() {
        return this.declared == null ? 1 : lineAt(this.part, this.declared.name().start());
    }

    /**
     * Collects the comment lines of a range.
     *
     * @param part part to read
     * @param from offset of the first character
     * @param to offset behind the last character
     * @param mark comment mark to look for
     * @return the lines
     */
    @NotNull
    private static List<Line> lines(@NotNull final LibraryPart part, final int from, final int to,
                                    @NotNull final String mark) {
        final List<Line> result = new ArrayList<>();
        int number = lineAt(part, from);
        boolean open = false;
        for (final String written : part.text().substring(from, to).split("\n", -1)) {
            final String line = written.strip();
            if (line.startsWith(mark)) {
                final String text = line.substring(mark.length()).strip();
                final boolean fence = text.startsWith(FENCE);
                result.add(new Line(number, text, open || fence, fence && !open));
                open = open != fence;
            }
            number++;
        }
        return result;
    }

    /**
     * Holds one line of a comment.
     *
     * @param number one-based line in the part
     * @param text text without the comment mark and the blanks around it
     * @param code whether the line belongs to a code block, its fences included
     * @param opens whether the line opens a code block
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Line(int number, @NotNull String text, boolean code, boolean opens) {

        /**
         * Rejects a missing text.
         *
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Line {
            Objects.requireNonNull(text, "text");
        }
    }
}
