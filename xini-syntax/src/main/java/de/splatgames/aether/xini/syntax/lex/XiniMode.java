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

package de.splatgames.aether.xini.syntax.lex;

import de.splatgames.aether.nodes.lex.LexMode;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Identifies the lexical context active at a token boundary in XINI source text.
 *
 * <p>A whole-file run begins with the stack returned by {@link XiniLexer#initialModes()}; callers do not need to
 * construct frames. INI-level runs use only {@link Line}, {@link SectionHeader} and {@link Value}. XINI-level runs also
 * use {@link Key}, {@link Type}, {@link Composite}, {@link Trailer}, {@link Directive}, {@link Condition},
 * {@link Script}, {@link Template} and {@link TupleIndex}. Every frame is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniLexer
 */
public sealed interface XiniMode extends LexMode {

    /**
     * Represents the ordinary line context that remains at the base of a whole-file run.
     *
     * <p>The header flag is true while a XINI-level file is in its leading directive region. INI-level runs always use
     * {@code false} and do not interpret the flag.
     *
     * @param header whether a XINI-level run is still in its header region
     * @param cuts number of forms without their closing bracket that ended early above this line
     * @param groups number of conditional groups that are open on this line
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Line(boolean header, int cuts, int groups) implements XiniMode {

        /**
         * Rejects a negative number of forms or groups.
         *
         * @throws IllegalArgumentException if {@code cuts} or {@code groups} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Line {
            if (cuts < 0) {
                throw new IllegalArgumentException("cuts must not be negative: " + cuts);
            }
            if (groups < 0) {
                throw new IllegalArgumentException("groups must not be negative: " + groups);
            }
        }

        /**
         * Creates the line context of a file in which every form so far has its closing bracket and no conditional
         * group is open.
         *
         * @param header whether a XINI-level run is still in its header region
         */
        public Line(final boolean header) {
            this(header, 0, 0);
        }
    }

    /**
     * Represents a section-header line from its opening bracket through its line terminator.
     *
     * <p>An open frame scans path segments and the closing bracket. A closed frame preserves the line context so text
     * after the closing bracket cannot be mistaken for a new line form.
     *
     * @param closed whether the closing bracket has been consumed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record SectionHeader(boolean closed) implements XiniMode {
    }

    /**
     * Represents the position of the first non-blank value token after an entry delimiter.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Value() implements XiniMode {
    }

    /**
     * Represents the key and modifier region after the first non-blank token of a line.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Key() implements XiniMode {
    }

    /**
     * Represents the remainder of a recognized directive line.
     *
     * @param name directive keyword kind, including the number sign
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Directive(@NotNull XiniKind name) implements XiniMode {

        /**
         * Rejects a missing or non-directive keyword.
         *
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is not a directive keyword
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Directive {
            Objects.requireNonNull(name, "name");
            if (!XiniKindSets.DIRECTIVE_KEYWORDS.contains(name.kind())) {
                throw new IllegalArgumentException("not a directive keyword: " + name);
            }
        }
    }

    /**
     * Represents a type-syntax region: the annotation behind a key's colon, or the head of a unit declaration.
     *
     * @param form grammatical form being scanned
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Type(@NotNull Type.Form form) implements XiniMode {

        /**
         * Rejects a missing type form.
         *
         * @throws NullPointerException if {@code form} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Type {
            Objects.requireNonNull(form, "form");
        }

        /**
         * Identifies the grammar that owns a type-syntax region.
         *
         * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
         * {@code default} branch.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        public enum Form {

            /**
             * A type annotation between an entry key and its value delimiter.
             */
            ANNOTATION,
            /**
             * The head of a unit declaration between its keyword and the opening curly bracket of its unit list.
             */
            UNIT_HEAD
        }
    }

    /**
     * Represents a form that ends at its closing bracket, and early when that bracket is missing.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    sealed interface Form extends XiniMode permits Composite, Script {

        /**
         * Number of lines in a form of which no line was read ahead yet.
         */
        int UNREAD = -1;

        /**
         * Returns the number of brackets that are open in the form.
         *
         * @return number of brackets, which is zero before the first bracket of a script region
         */
        int depth();

        /**
         * Returns the largest number of blanks before a line that can end the form.
         *
         * @return number of blanks before the line that opens the form
         */
        int indent();

        /**
         * Returns how many lines behind the next one are known not to end the form.
         *
         * @return number of lines, or {@link #UNREAD}
         */
        int passed();

        /**
         * Reports whether the form ends only at its closing bracket.
         *
         * @return whether no line ends it early
         */
        boolean closes();

        /**
         * Returns the state of the same form with another number of lines that are known not to end it.
         *
         * @param lines number of lines behind the next one
         * @return the state with that number
         * @throws IllegalArgumentException if {@code lines} is less than {@link #UNREAD}
         */
        @NotNull
        Form withPassed(final int lines);

        /**
         * Returns the state of the same form when it ends only at its closing bracket.
         *
         * @return the state that no later line ends
         */
        @NotNull
        Form closing();
    }

    /**
     * Represents a list, map or unit list whose nested bracket depth is counted without matching bracket kinds.
     *
     * @param depth positive number of currently open square or curly brackets
     * @param indent number of blanks before the line that opens the form; a line of the file that stands further
     *         left or as far left ends a form that lacks its closing bracket
     * @param passed number of lines behind the next one that are known not to end the form, or {@link Form#UNREAD}
     * @param closes whether the form ends only at its closing bracket, because the bracket is known to stand further
     *         down in the file or a conditional directive stands in the form
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Composite(int depth, int indent, int passed, boolean closes) implements Form {

        /**
         * Rejects a non-positive open-bracket depth and a negative indentation or number of lines.
         *
         * @throws IllegalArgumentException if {@code depth} is less than one, {@code indent} is negative, or
         *         {@code passed} is less than {@link Form#UNREAD}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Composite {
            if (depth < 1) {
                throw new IllegalArgumentException("depth must be positive: " + depth);
            }
            if (indent < 0) {
                throw new IllegalArgumentException("indent must not be negative: " + indent);
            }
            if (passed < Form.UNREAD) {
                throw new IllegalArgumentException("passed must be a number of lines: " + passed);
            }
        }

        /**
         * Creates the state of a form whose line starts without blanks.
         *
         * @param depth positive number of currently open square or curly brackets
         * @throws IllegalArgumentException if {@code depth} is less than one
         */
        public Composite(final int depth) {
            this(depth, 0);
        }

        /**
         * Creates the state of a form of which no line was read ahead yet.
         *
         * @param depth positive number of currently open square or curly brackets
         * @param indent number of blanks before the line that opens the form
         * @throws IllegalArgumentException if {@code depth} is less than one or {@code indent} is negative
         * @since 0.2.0
         */
        Composite(final int depth, final int indent) {
            this(depth, indent, Form.UNREAD, false);
        }

        /**
         * Returns the state of the same form with another number of open brackets.
         *
         * @param open positive number of currently open square or curly brackets
         * @return the state with that depth
         * @throws IllegalArgumentException if {@code open} is less than one
         * @since 0.2.0
         */
        @NotNull
        Composite withDepth(final int open) {
            return new Composite(open, this.indent, this.passed, this.closes);
        }

        /**
         * Returns the state of the same list or map with another number of lines that are known not to end it.
         *
         * @param lines number of lines behind the next one
         * @return the state with that number
         * @throws IllegalArgumentException if {@code lines} is less than {@link Form#UNREAD}
         * @since 0.2.0
         */
        @Override
        @NotNull
        public Composite withPassed(final int lines) {
            return new Composite(this.depth, this.indent, lines, this.closes);
        }

        /**
         * Returns the state of the same list or map when it ends only at its closing bracket.
         *
         * @return the state that no later line ends
         * @since 0.2.0
         */
        @Override
        @NotNull
        public Composite closing() {
            return new Composite(this.depth, this.indent, Form.UNREAD, true);
        }
    }

    /**
     * Represents the remainder of a line after a closed value or composite form.
     *
     * @param spaced whether blank trivia has been consumed after the closed form
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Trailer(boolean spaced) implements XiniMode {
    }

    /**
     * Represents one opaque script region while its delimiters are counted lexically.
     *
     * <p>Brace regions have positive depth. A head or line body combines parenthesis, square-bracket and curly-brace
     * depth and may therefore have depth zero, and so has an item block before its opening bracket.
     *
     * @param region kind of enclosing script form
     * @param depth current delimiter depth
     * @param indent number of blanks before the line that opens the form; a line of the file that stands further
     *         left or as far left ends a form that lacks its closing bracket
     * @param passed number of lines behind the next one that are known not to end the form, or {@link Form#UNREAD}
     * @param closes whether the form ends only at its closing bracket, because the bracket is known to stand further
     *         down in the file or a conditional directive stands in the form
     * @param resumed whether the region goes on behind closing braces without an opening one, up to the first brace
     *         that begins its line no deeper than the line that opens the form
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Script(@NotNull Region region, int depth, int indent, int passed, boolean closes, boolean resumed)
            implements Form {

        /**
         * Validates the region and its depth invariant.
         *
         * @throws NullPointerException if {@code region} is {@code null}
         * @throws IllegalArgumentException if {@code depth} or {@code indent} is negative, {@code passed} is less
         *         than {@link Form#UNREAD}, or a brace region has depth zero
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Script {
            Objects.requireNonNull(region, "region");
            if (depth < 0) {
                throw new IllegalArgumentException("depth must not be negative: " + depth);
            }
            if (indent < 0) {
                throw new IllegalArgumentException("indent must not be negative: " + indent);
            }
            if (passed < Form.UNREAD) {
                throw new IllegalArgumentException("passed must be a number of lines: " + passed);
            }
            if (depth == 0 && region != Region.HEAD && region != Region.LINE_BODY && region != Region.ITEMS) {
                throw new IllegalArgumentException("a brace region has a positive depth: " + region);
            }
        }

        /**
         * Creates the state of a region whose line starts without blanks.
         *
         * @param region kind of enclosing script form
         * @param depth current delimiter depth
         * @throws NullPointerException if {@code region} is {@code null}
         * @throws IllegalArgumentException if {@code depth} is negative or a brace region has depth zero
         */
        public Script(@NotNull final Region region, final int depth) {
            this(region, depth, 0);
        }

        /**
         * Creates the state of a region of which no line was read ahead yet.
         *
         * @param region kind of enclosing script form
         * @param depth current delimiter depth
         * @param indent number of blanks before the line that opens the form
         * @throws NullPointerException if {@code region} is {@code null}
         * @throws IllegalArgumentException if {@code depth} or {@code indent} is negative or a brace region has depth
         *         zero
         * @since 0.2.0
         */
        Script(@NotNull final Region region, final int depth, final int indent) {
            this(region, depth, indent, Form.UNREAD, false, false);
        }

        /**
         * Returns the state of the same form in another part or with another number of open brackets.
         *
         * @param part kind of the part
         * @param open delimiter depth in it
         * @return the state in that part
         * @throws NullPointerException if {@code part} is {@code null}
         * @throws IllegalArgumentException if {@code open} is negative or a brace region has depth zero
         * @since 0.2.0
         */
        @NotNull
        Script with(@NotNull final Region part, final int open) {
            return new Script(part, open, this.indent, this.passed, this.closes, this.resumed);
        }

        /**
         * Returns the state of the same script region with another number of lines that are known not to end it.
         *
         * @param lines number of lines behind the next one
         * @return the state with that number
         * @throws IllegalArgumentException if {@code lines} is less than {@link Form#UNREAD}
         * @since 0.2.0
         */
        @Override
        @NotNull
        public Script withPassed(final int lines) {
            return new Script(this.region, this.depth, this.indent, lines, this.closes, this.resumed);
        }

        /**
         * Returns the state of the same script region when it ends only at its closing bracket.
         *
         * @return the state that no later line ends
         * @since 0.2.0
         */
        @Override
        @NotNull
        public Script closing() {
            return new Script(this.region, this.depth, this.indent, Form.UNREAD, true, this.resumed);
        }

        /**
         * Identifies the script form whose end the lexer controls.
         *
         * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
         * {@code default} branch.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        public enum Region {

            /**
             * A computed value opened by a dollar sign and left curly bracket.
             */
            VALUE,
            /**
             * A function or check head.
             */
            HEAD,
            /**
             * A single-expression function or check body.
             */
            LINE_BODY,
            /**
             * A curly-braced function body.
             */
            BLOCK,
            /**
             * A script block, whose head is its opening bracket alone and which holds items.
             *
             * @since 0.2.0
             */
            ITEMS,
            /**
             * A template interpolation opened by a backslash and left curly bracket.
             */
            INTERPOLATION
        }
    }

    /**
     * Represents literal text between interpolations of one script string.
     *
     * @param form delimiter form of the surrounding template
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Template(@NotNull Template.Form form) implements XiniMode {

        /**
         * Validates that the template form is present.
         *
         * @throws NullPointerException if {@code form} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Template {
            Objects.requireNonNull(form, "form");
        }

        /**
         * Identifies the delimiter form of a template.
         *
         * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
         * {@code default} branch.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        public enum Form {

            /**
             * A single-line double-quoted string.
             */
            STRING,
            /**
             * A triple-double-quoted text block.
             */
            TEXT_BLOCK
        }
    }

    /**
     * Causes the digit run directly following a dot to be one integer token.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record TupleIndex() implements XiniMode {
    }

    /**
     * Represents the one-line expression after an {@code #if} or {@code #elif} keyword.
     *
     * <p>The spacing bit decides whether a semicolon or number sign begins a trailing configuration comment. It is
     * carried in the frame so incremental relexing never depends on source text before the restart position.
     *
     * @param spaced whether blank trivia directly precedes the next token
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Condition(boolean spaced) implements XiniMode {
    }
}
