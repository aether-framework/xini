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

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * What may stand at a caret, with the range of the word that an item replaces.
 *
 * <p>The answer comes from the text of the caret's line and the tree around it. It needs no other file and holds while
 * the line does not parse.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
sealed interface CaretContext {

    /**
     * Classifies a caret.
     *
     * @param context the context of the request
     * @param offset the caret, at most the length of the document
     * @return what may stand there
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static CaretContext at(@NotNull final FeatureContext context,
                           @Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        return new CaretScanner(Objects.requireNonNull(context, "context"), offset).scan();
    }

    /**
     * Returns the range that an item replaces.
     *
     * @return a range on one line that holds or touches the caret
     */
    @NotNull
    TextRange word();

    /**
     * Arguments of directives that have a fixed set of words.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    enum Argument {
        /**
         * Version of the language after {@code #xini}.
         */
        XINI_VERSION,
        /**
         * Mode after {@code #scripts}.
         */
        SCRIPT_MODE
    }

    /**
     * The caret stands in the name of a directive, or directly behind its {@code #}.
     *
     * @param word range from the {@code #} to the end of the name
     * @param header whether the line belongs to the header of the file
     * @param firstLine whether the line may hold the version marker
     * @param module whether another line names the module already
     * @param scripts whether another line sets the script mode already
     * @param versionOneOne whether the file declares language version 1.1 or newer
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record DirectiveName(@NotNull TextRange word, boolean header, boolean firstLine, boolean module,
                         boolean scripts, boolean versionOneOne) implements CaretContext {

        /**
         * Rejects a missing component.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public DirectiveName {
            Objects.requireNonNull(word, "word");
        }
    }

    /**
     * The caret stands in an argument that has a fixed set of words.
     *
     * @param word range of the word under the caret, empty between words
     * @param argument which argument it is
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record DirectiveArgument(@NotNull TextRange word, @NotNull Argument argument) implements CaretContext {

        /**
         * Rejects a missing component.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public DirectiveArgument {
            Objects.requireNonNull(word, "word");
            Objects.requireNonNull(argument, "argument");
        }
    }

    /**
     * The caret stands at the name of a symbol of the conditions.
     *
     * @param word range of the word under the caret, empty between words
     * @param limit offset before which a definition counts
     * @param undef whether the name is the argument of {@code #undef}
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Symbol(@NotNull TextRange word, int limit, boolean undef) implements CaretContext {

        /**
         * Rejects a missing component.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Symbol {
            Objects.requireNonNull(word, "word");
        }
    }

    /**
     * The caret stands in the path of an include.
     *
     * @param word range of the part of the path between two slashes
     * @param directory path before the word as written, with its last slash, or empty
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record IncludePath(@NotNull TextRange word, @NotNull String directory) implements CaretContext {

        /**
         * Rejects a missing component.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public IncludePath {
            Objects.requireNonNull(word, "word");
            Objects.requireNonNull(directory, "directory");
        }
    }

    /**
     * The caret stands in the name of a section.
     *
     * @param word range of the part of the name between two dots
     * @param parent path of the parts before the word
     * @param header offset of the opening bracket
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record SectionName(@NotNull TextRange word, @NotNull XiniPath parent, int header) implements CaretContext {

        /**
         * Rejects a missing component.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public SectionName {
            Objects.requireNonNull(word, "word");
            Objects.requireNonNull(parent, "parent");
        }
    }

    /**
     * The caret stands where a line starts that has no value yet: at a modifier or a key.
     *
     * @param word range of the modifier or of the part of the key between two dots
     * @param modifiers modifiers written before the word
     * @param parent path of the parts of the key before the word
     * @param section section around the line, or {@code null} at the root
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record KeyStart(@NotNull TextRange word, @NotNull @Unmodifiable Set<XiniModifier> modifiers,
                    @NotNull XiniPath parent, @Nullable SyntaxNode section) implements CaretContext {

        /**
         * Rejects a missing component.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public KeyStart {
            Objects.requireNonNull(word, "word");
            modifiers = Collections.unmodifiableSet(new LinkedHashSet<>(modifiers));
            Objects.requireNonNull(parent, "parent");
        }
    }

    /**
     * The caret stands at the name of a type.
     *
     * @param word range of the name, with its module when the caret stands in the module
     * @param module module written before the caret, or {@code null}
     * @param arguments whether type arguments follow the word
     * @param base whether the type is the base of a unit declaration, which takes a sized integer only
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record TypeName(@NotNull TextRange word, @Nullable String module, boolean arguments, boolean base)
            implements CaretContext {

        /**
         * Rejects a missing component.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public TypeName {
            Objects.requireNonNull(word, "word");
        }
    }

    /**
     * The caret stands behind a number, at the name of a unit.
     *
     * @param word range of the word under the caret with the blanks between the number and it
     * @param entry entry whose value the number is
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record UnitName(@NotNull TextRange word, @NotNull SyntaxNode entry) implements CaretContext {

        /**
         * Rejects a missing component.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public UnitName {
            Objects.requireNonNull(word, "word");
            Objects.requireNonNull(entry, "entry");
        }
    }

    /**
     * The caret stands at the value of a key of the type {@code bool}.
     *
     * @param word range of the word under the caret, empty between words
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Constant(@NotNull TextRange word) implements CaretContext {

        /**
         * Rejects a missing component.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Constant {
            Objects.requireNonNull(word, "word");
        }
    }

    /**
     * The caret stands at the value of a key that names a declared type, which lists its values when it is an enum.
     *
     * @param word range of the word under the caret, empty between words
     * @param type the type as written, without the mark of an optional value
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Variant(@NotNull TextRange word, @NotNull String type) implements CaretContext {

        /**
         * Rejects a missing component.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Variant {
            Objects.requireNonNull(word, "word");
            Objects.requireNonNull(type, "type");
        }
    }

    /**
     * The caret stands in script code where a name can stand: not in a comment, in a string, in a number or in the
     * head of an item.
     *
     * @param word range of the word under the caret, empty between words
     * @param body innermost part of the tree that holds the script
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record ScriptName(@NotNull TextRange word, @NotNull SyntaxNode body) implements CaretContext {

        /**
         * Rejects a missing component.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ScriptName {
            Objects.requireNonNull(word, "word");
            Objects.requireNonNull(body, "body");
        }
    }

    /**
     * The caret stands at a modifier in the head of a script item.
     *
     * @param word range of the word under the caret, empty between words
     * @param written the other modifiers of the item
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record ItemModifier(@NotNull TextRange word, @NotNull @Unmodifiable Set<XiniModifier> written)
            implements CaretContext {

        /**
         * Rejects a missing component.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ItemModifier {
            Objects.requireNonNull(word, "word");
            written = Set.copyOf(written);
        }
    }

    /**
     * Nothing can be offered at the caret.
     *
     * @param word empty range at the caret
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record None(@NotNull TextRange word) implements CaretContext {

        /**
         * Rejects a missing component.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public None {
            Objects.requireNonNull(word, "word");
        }
    }
}
