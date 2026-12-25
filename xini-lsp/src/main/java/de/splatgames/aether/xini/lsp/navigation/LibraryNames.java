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
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.internal.DocPage;
import de.splatgames.aether.xini.script.type.BuiltinDeclaration;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Tells where the names of the standard library are declared, for the document of one request.
 *
 * <p>A text at a library address asks the library as it is shipped. A source file of the library asks the current texts
 * of the same source tree, because an edit moves declarations and adds new ones.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LibrarySites
 */
interface LibraryNames {

    /**
     * Module whose names every text sees, which is the owner of its free functions.
     */
    @NotNull
    String PRELUDE = "prelude";

    /**
     * Finds a type.
     *
     * @param name the name as written, which can be an alias
     * @return its declaration, or {@code null}
     */
    @Nullable
    BuiltinDeclaration type(@NotNull final String name);

    /**
     * Finds an enum variant.
     *
     * @param name the name of the variant
     * @return its declaration with the range of the whole enum, or {@code null}
     */
    @Nullable
    BuiltinDeclaration variant(@NotNull final String name);

    /**
     * Finds a function, a method or a constant.
     *
     * @param owner the type, the group of types, or the module of a free function, such as {@link #PRELUDE}
     * @param name the name of the member
     * @return the member, or {@code null}
     */
    @Nullable
    Member member(@NotNull final String owner, @NotNull final String name);

    /**
     * Finds a function that a text declares outside every type, such as one of a capability.
     *
     * @param source address of the text
     * @param name the name of the function
     * @return its declaration, or {@code null}
     */
    @Nullable
    BuiltinDeclaration function(@NotNull final ResourceId source, @NotNull final String name);

    /**
     * Finds what a name in a documentation comment means: a function of the same text, then a function, a method or a
     * constant, then a type, then a variant. A name without a path is looked up in the module first and then in the
     * prelude.
     *
     * @param text the name as written, such as {@code List::push} or {@code min()}
     * @param module the module of the text that has the comment, such as {@code clock}; empty outside the library
     * @param own the function of the same text that has the name, or {@code null}
     * @return what the name means, or {@code null} for a name that means nothing
     */
    @Nullable
    default Reference reference(@NotNull final String text, @NotNull final String module,
                                @Nullable final BuiltinDeclaration own) {
        int end = 0;
        while (end < text.length() && "<(".indexOf(text.charAt(end)) < 0) {
            end++;
        }
        final String path = text.substring(0, end);
        final int separator = path.lastIndexOf("::");
        final String name = separator < 0 ? path : path.substring(separator + 2);
        final String owner = separator < 0 ? "" : path.substring(0, separator);
        final TextRange range = TextRange.of(path.length() - name.length(), path.length());
        final BuiltinDeclaration type = this.type(separator < 0 ? name : owner);
        if (separator < 0 && own != null) {
            return new Reference(range, HighlightKind.FUNCTION, own, null);
        }
        Member member = this.member(separator < 0 ? module : owner, name);
        if (member == null && separator < 0) {
            member = this.member(PRELUDE, name);
        }
        if (member == null && (owner.equals("duration") || owner.equals("size"))) {
            member = this.member("quantity", name);
        }
        if (member != null) {
            return new Reference(range, member.kind(), member.declaration(), type);
        }
        if (separator < 0 && type != null) {
            return new Reference(range, HighlightKind.TYPE, type, null);
        }
        final BuiltinDeclaration variant = this.variant(name);
        return variant != null && (separator < 0 || type != null && type.source().equals(variant.source())
                && type.range().equals(variant.range()))
                ? new Reference(range, HighlightKind.ENUM_MEMBER, variant, type) : null;
    }

    /**
     * Returns the declaration that a name in the document of the request makes.
     *
     * @param declaration the declaration as the document has it
     * @return the same declaration, or {@code null} when the library does not have this text
     */
    @Nullable
    BuiltinDeclaration own(@NotNull final BuiltinDeclaration declaration);

    /**
     * Returns the version that added a declaration.
     *
     * @param declaration a declaration of this library
     * @return the minor version of the language
     */
    int minor(@NotNull final BuiltinDeclaration declaration);

    /**
     * Describes a declaration as at its use in a configuration file.
     *
     * @param context context of the request
     * @param declaration a declaration of this library
     * @return the page, or {@code null} when its text is gone
     */
    @Nullable
    DocPage hover(@NotNull final FeatureContext context, @NotNull final BuiltinDeclaration declaration);

    /**
     * Locates a declaration in the files of the host.
     *
     * @param context context of the request
     * @param declaration a declaration of this library
     * @return the target, or {@code null} when the host has no equal text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    NavigationTarget target(@NotNull final FeatureContext context, @NotNull final BuiltinDeclaration declaration);

    /**
     * What a name in a documentation comment means.
     *
     * @param name range of the last part of the name in the text
     * @param kind its token kind
     * @param target where it is declared
     * @param owner the type in front of {@code ::}, or {@code null} without one
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Reference(@NotNull TextRange name, @NotNull HighlightKind kind, @NotNull BuiltinDeclaration target,
                     @Nullable BuiltinDeclaration owner) {
    }

    /**
     * A function, a method or a constant of the library.
     *
     * @param kind its token kind
     * @param declaration where it is declared
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Member(@NotNull HighlightKind kind, @NotNull BuiltinDeclaration declaration) {
    }
}
