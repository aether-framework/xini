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

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.navigation.References;
import de.splatgames.aether.nodes.ide.navigation.ReferencesProvider;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Lists the references of the key, section, script item, quantity type or unit under the caret across the loads that
 * read its file.
 *
 * <p>A reference is a script read of a key or section, a use of a script item, or a name of a quantity type or unit
 * outside its declaration, in any file of a searched load; quantity types and units are matched by declaring file and
 * name, never by structure. A path qualified with a module refers to the value of that file, and an alias that a
 * {@code use} item introduces is a name of its own. The requesting document's load is searched first, then the loads
 * of up to {@link #MAX_ROOTS} files that include the declaring file, the open ones before the closed ones of the
 * workspace. So a file that includes the document contributes its reads and overriding declarations and one that does
 * not contributes nothing. A symbol of the preprocessor never leaves its file: its references are the conditions,
 * {@code #undef} lines, values and scripts of that file that name it, and its declarations the {@code #define} lines.
 * Declaration sites are listed only when the client asks for them. The result holds at most {@link #MAX_REFERENCES}
 * ranges; the host sorts them and removes duplicates. A text of the standard library has none.
 *
 * <p>Uses in branches of the preprocessor that are not active are listed too, and so are uses in values that a later
 * line of the same file replaces.
 *
 * <p>The files are searched for five seconds at most. If that, another limit or a file that cannot be read leaves
 * something out, the result holds what was found, and {@link #find} and {@link #uses} also tell why.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class XiniReferences implements ReferencesProvider {

    /**
     * The shared stateless instance.
     */
    @NotNull
    public static final XiniReferences INSTANCE = new XiniReferences();

    /**
     * Largest number of other files whose loads are searched.
     */
    static final int MAX_ROOTS = 256;

    /**
     * Largest number of ranges in one result.
     */
    static final int MAX_REFERENCES = 10_000;

    /**
     * Prevents construction outside the shared instance.
     */
    private XiniReferences() {
    }

    /**
     * Returns the references of the site at a caret offset of the context's document.
     *
     * <p>The references of a key are the script reads and assignments of its path, of a section the script reads of
     * the section, and of a script item its uses; the declarations follow when asked for.
     *
     * @param context active feature context
     * @param offset UTF-16 caret offset
     * @param includeDeclaration whether declaration sites are listed
     * @return the ranges, empty when no key, section or item is at the offset
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<FileRange> references(@NotNull final FeatureContext context,
                                      @Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                                      final boolean includeDeclaration) {
        return references(context, offset, includeDeclaration, UsesSearch.budget());
    }

    /**
     * Returns the same references, and tells the user when some may be missing.
     *
     * @param context active feature context
     * @param offset UTF-16 caret offset
     * @param includeDeclaration whether declaration sites are listed
     * @return the ranges, with a notice only when a limit or a file that cannot be read left something out
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    @Override
    public References find(@NotNull final FeatureContext context,
                           @Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                           final boolean includeDeclaration) {
        final NameUses uses = new UsesSearch(Objects.requireNonNull(context, "context"), includeDeclaration,
                UsesSearch.budget()).at(offset);
        final References found = References.of(uses.places().stream().map(NameUses.Place::range).toList());
        return uses.reason() == null ? found : found.withNotice(oneLine(uses.reason()));
    }

    /**
     * Makes a text fit for a notice, which is one line. The name of a file may hold a line break.
     *
     * @param text a text that is not blank
     * @return the text with a space for each control character and each line or paragraph separator
     * @since 0.2.0
     */
    @NotNull
    static String oneLine(@NotNull final String text) {
        final StringBuilder line = new StringBuilder(text.length());
        text.codePoints().forEach(character -> line.appendCodePoint(Character.isISOControl(character)
                || Character.getType(character) == Character.LINE_SEPARATOR
                || Character.getType(character) == Character.PARAGRAPH_SEPARATOR ? ' ' : character));
        return line.toString();
    }

    /**
     * Returns the references with another measure of time.
     *
     * @param context active feature context
     * @param offset UTF-16 caret offset
     * @param includeDeclaration whether declaration sites are listed
     * @param spent tells whether the time for the search in other files is over
     * @return the ranges, empty when no key, section or item is at the offset
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    static List<FileRange> references(@NotNull final FeatureContext context, final int offset,
                                      final boolean includeDeclaration, @NotNull final BooleanSupplier spent) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(spent, "spent");
        return new UsesSearch(context, includeDeclaration, spent).at(offset).places().stream()
                .map(NameUses.Place::range).toList();
    }

    /**
     * Returns the places of the name at a caret offset, its declarations among them, and whether they are all.
     *
     * @param context active feature context
     * @param offset UTF-16 caret offset
     * @return the places, none when no name is at the offset
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    public static NameUses uses(@NotNull final FeatureContext context,
                                @Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        return new UsesSearch(Objects.requireNonNull(context, "context"), true, UsesSearch.budget()).at(offset);
    }
}
