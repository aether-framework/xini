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
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.lsp.internal.DocPage;
import de.splatgames.aether.xini.lsp.internal.LibraryVersion;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.model.library.LibraryTexts;
import de.splatgames.aether.xini.script.type.BuiltinDeclaration;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CapabilityFunction;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The library as it is shipped, read from the table of the built-ins.
 *
 * <p>An editor can open a library address with a changed text. The names declared in such a text are then not those of
 * the library and have no declaration.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ShippedLibrary implements LibraryNames {

    /**
     * Version that an attribute in front of a declaration states.
     */
    @NotNull
    private static final Pattern STABLE = Pattern.compile("#\\[stable\\(version = \"([0-9.]+)\"\\)]");

    /**
     * Every declaration that has a signature, by the place of its name.
     */
    @NotNull
    private static final @Unmodifiable Map<Place, BuiltinSignature> SIGNATURES = BuiltinSignatures.standard()
            .all().stream().collect(Collectors.toUnmodifiableMap(
                    signature -> Place.of(signature.declaration()), Function.identity()));

    /**
     * The functions outside every type by the address of their text and their name, for each text that was asked for.
     */
    @NotNull
    private static final Map<ResourceId, Map<String, BuiltinDeclaration>> FUNCTIONS = new ConcurrentHashMap<>();

    /**
     * Whether the document has the text that the library has under its address.
     */
    private final boolean unchanged;

    /**
     * Prepares the answers for one document.
     *
     * @param source address of the document
     * @param text its text
     */
    ShippedLibrary(@NotNull final ResourceId source, @NotNull final String text) {
        final LibraryPart part = LibraryTexts.find(source);
        this.unchanged = part != null && part.text().equals(text);
    }

    /**
     * Finds a type in the table.
     *
     * @param name the name as written
     * @return its declaration, or {@code null}
     */
    @Nullable
    @Override
    public BuiltinDeclaration type(@NotNull final String name) {
        return BuiltinSignatures.standard().typeDeclaration(name);
    }

    /**
     * Finds an enum variant in the table.
     *
     * @param name the name of the variant
     * @return its declaration, or {@code null}
     */
    @Nullable
    @Override
    public BuiltinDeclaration variant(@NotNull final String name) {
        return BuiltinSignatures.standard().constructorDeclaration(name);
    }

    /**
     * Finds a function, a method or a constant in the table, or a function of a capability module.
     *
     * @param owner the type, the group, or the module of a free function
     * @param name the name of the member
     * @return the member, or {@code null}
     */
    @Nullable
    @Override
    public Member member(@NotNull final String owner, @NotNull final String name) {
        final BuiltinSignature signature = BuiltinSignatures.standard().find(owner + '.' + name);
        if (signature != null) {
            return new Member(switch (signature.form()) {
                case FUNCTION -> HighlightKind.FUNCTION;
                case METHOD -> HighlightKind.METHOD;
                case CONSTANT -> HighlightKind.VARIABLE;
            }, signature.declaration());
        }
        final CapabilityFunction capability = CapabilityFunction.find(owner, name);
        if (capability != null) {
            return new Member(HighlightKind.FUNCTION, capability.declaration());
        }
        final BuiltinDeclaration quantity = owner.equals("quantity")
                ? BuiltinSignatures.standard().quantityMember(name) : null;
        return quantity == null ? null
                : new Member(name.equals("count") ? HighlightKind.METHOD : HighlightKind.VARIABLE, quantity);
    }

    /**
     * Finds a function of a shipped text.
     *
     * @param source address of the text
     * @param name the name of the function
     * @return its declaration, or {@code null}
     */
    @Nullable
    @Override
    public BuiltinDeclaration function(@NotNull final ResourceId source, @NotNull final String name) {
        final LibraryPart part = LibraryTexts.find(source);
        return part == null ? null : FUNCTIONS.computeIfAbsent(source, _ -> functions(part)).get(name);
    }

    /**
     * Reads the functions that a text declares outside every type.
     *
     * @param part the text
     * @return the functions by name
     */
    @NotNull
    private static @Unmodifiable Map<String, BuiltinDeclaration> functions(@NotNull final LibraryPart part) {
        final Map<String, BuiltinDeclaration> found = new HashMap<>();
        for (final SyntaxNode node : XiniLanguage.library().parse(SourceUnit.standalone(
                SourceText.of(part.resource().canonical(), part.text()))).tree().root().descendants()) {
            final SyntaxToken name = node.kind().equals(XiniKind.FN_DECL.kind()) ? new FnDeclView(node).nameToken()
                    : null;
            if (name == null) {
                continue;
            }
            boolean member = false;
            for (final SyntaxNode around : node.ancestors()) {
                member |= around.kind().equals(XiniKind.IMPL_DECL.kind());
            }
            if (!member) {
                found.putIfAbsent(name.text(), new BuiltinDeclaration(part.resource(), node.range(), name.range()));
            }
        }
        return Map.copyOf(found);
    }

    /**
     * Returns a declaration of the document when its text is that of the library.
     *
     * @param declaration the declaration
     * @return the same declaration, or {@code null}
     */
    @Nullable
    @Override
    public BuiltinDeclaration own(@NotNull final BuiltinDeclaration declaration) {
        return this.unchanged ? declaration : null;
    }

    /**
     * Returns the version of a declaration from the table, or from its attribute when the table has no signature.
     *
     * @param declaration the declaration
     * @return the rank of the version, see {@link LibraryVersion}
     */
    @Override
    public int minor(@NotNull final BuiltinDeclaration declaration) {
        final BuiltinSignature known = SIGNATURES.get(Place.of(declaration));
        final LibraryPart part = LibraryTexts.find(declaration.source());
        if (known != null || part == null) {
            return known == null ? 0 : known.minor();
        }
        final Matcher version = STABLE.matcher(part.text())
                .region(declaration.range().start(), declaration.name().start());
        return version.find() ? Math.max(0, LibraryVersion.rank(version.group(1))) : 0;
    }

    /**
     * Describes a declaration from the shipped text.
     *
     * @param context context of the request
     * @param declaration the declaration
     * @return the page, or {@code null}
     */
    @Nullable
    @Override
    public DocPage hover(@NotNull final FeatureContext context, @NotNull final BuiltinDeclaration declaration) {
        return NavigationLoad.libraryHover(context, declaration, this.minor(declaration));
    }

    /**
     * Locates a declaration at its library address.
     *
     * @param context context of the request
     * @param declaration the declaration
     * @return the target, or {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    @Override
    public NavigationTarget target(@NotNull final FeatureContext context,
                                   @NotNull final BuiltinDeclaration declaration) {
        return NavigationLoad.library(context, declaration);
    }

    /**
     * The place of a declared name.
     *
     * @param source the text
     * @param name the range of the name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Place(@NotNull ResourceId source, @NotNull TextRange name) {

        /**
         * Returns the place of a declaration.
         *
         * @param declaration the declaration
         * @return its place
         */
        @NotNull
        private static Place of(@NotNull final BuiltinDeclaration declaration) {
            return new Place(declaration.source(), declaration.name());
        }
    }
}
