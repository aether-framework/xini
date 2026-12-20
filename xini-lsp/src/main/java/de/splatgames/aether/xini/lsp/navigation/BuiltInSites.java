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
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.type.AnnotationNames;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirPattern;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.ScriptModuleNames;
import de.splatgames.aether.xini.script.type.BuiltinDeclaration;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.entry.TypeReferenceView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Finds the names of one file that the standard library declares.
 *
 * <p>The checked tree says what a name means, and the syntax says where it is written. A name becomes a site only when
 * the written token is the declared name, so a node that the checker inserted, such as the {@code Some} around a plain
 * value of an optional type, gives none, and neither does an item of the file that is spelled like a built-in.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class BuiltInSites {

    /**
     * Nodes between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Name of the method that counts a quantity in its base unit. It lowers to a division, not to a call.
     */
    private static final String COUNT = "count";

    /**
     * Name of the constant whose value has another type than the type that owns it.
     */
    private static final String BITS = "BITS";

    /**
     * Prevents construction.
     */
    private BuiltInSites() {
    }

    /**
     * Finds the built-in types that the annotations of the keys of a file name.
     *
     * <p>Only the syntax is read, so a file that runs no script has these sites too. The types in scripts are left out;
     * the walk over the scripts finds them.
     *
     * @param root the root of the document tree
     * @param names the meanings that the file gives to the type names of its keys
     * @param secrets the masked ranges of the file
     * @param file the file
     * @param cancellation the token polled while the tree is read
     * @return the sites in written order, at most {@link ScriptSites#MAX_SITES}
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<Site> annotations(@NotNull final SyntaxNode root, @NotNull final AnnotationNames names,
                                  @NotNull final SecretView secrets, @NotNull final ResourceId file,
                                  @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(names, "names");
        Objects.requireNonNull(secrets, "secrets");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<Site> found = new ArrayList<>();
        int steps = 0;
        for (final SyntaxNode node : root.descendants()) {
            if (++steps % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            if (!node.kind().equals(XiniKind.TYPE_REFERENCE.kind()) || found.size() >= ScriptSites.MAX_SITES) {
                continue;
            }
            final SyntaxToken token = new TypeReferenceView(node).nameToken();
            final String name = token == null ? null : SyntaxPaint.builtInType(token, names);
            if (name == null || ScriptSites.inScript(node)) {
                continue;
            }
            final Span span = token.span();
            final BuiltinDeclaration declaration = BuiltinSignatures.standard().typeDeclaration(name);
            if (declaration != null && !secrets.opaque(span.start(), span.end())) {
                found.add(new Site.BuiltInType(declaration, true, span, file));
            }
        }
        return List.copyOf(found);
    }

    /**
     * Finds the built-in name that an expression writes.
     *
     * @param node the checked expression
     * @param names the paths of the file's scripts
     * @param imported tells whether a normalised name is bound by a {@code use} item of the file
     * @param aliases the members of the library by the normalised name that a {@code use} item of the file gives them
     * @param file the file
     * @return the site, or {@code null} when the expression writes no built-in name
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    static Site.BuiltInName of(@NotNull final HirExpr node, @NotNull final PathNames names,
                               @NotNull final Predicate<String> imported,
                               @NotNull final Map<String, String> aliases, @NotNull final ResourceId file) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(names, "names");
        Objects.requireNonNull(aliases, "aliases");
        Objects.requireNonNull(file, "file");
        return switch (node) {
            case final HirExpr.CallBuiltin call -> !call.arguments().isEmpty()
                    && call.arguments().getFirst().span().equals(call.span()) ? null
                    : call(call.function(), call.span(), names, aliases, file);
            case final HirExpr.UpdateBuiltin call -> call(call.function(), call.span(), names, aliases,
                    file);
            case final HirExpr.CallCapability call -> site(Site.BuiltInName.Kind.FUNCTION,
                    call.function().declaration(), 0, call.function().functionName(), last(names.item(call.span())),
                    file);
            case final HirExpr.Binary binary -> binary.operator() == BinaryOperator.DIVIDE
                    && binary.left().type().origin() != null
                    ? site(Site.BuiltInName.Kind.METHOD, BuiltinSignatures.standard().quantityMember(COUNT), 0, COUNT,
                            names.method(binary.span()), file) : null;
            case final HirExpr.Literal literal -> constant(literal.type(), literal.span(), names,
                    imported, file);
            case final HirExpr.OptionalOf optional -> optional.value() != null
                    && optional.value().span().equals(optional.span()) ? null
                    : constructor(optional.value() == null ? "None" : "Some", optional.span(), names, aliases,
                            file);
            case final HirExpr.ResultOf result -> result.value().span().equals(result.span()) ? null
                    : constructor(result.ok() ? "Ok" : "Err", result.span(), names, aliases, file);
            default -> null;
        };
    }

    /**
     * Finds the built-in name that a pattern writes.
     *
     * @param node the checked pattern
     * @param names the paths of the file's scripts
     * @param imported tells whether a normalised name is bound by a {@code use} item of the file
     * @param aliases the members of the library by the normalised name that a {@code use} item of the file gives them
     * @param file the file
     * @return the site, or {@code null} when the pattern writes no built-in name
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    static Site.BuiltInName of(@NotNull final HirPattern node, @NotNull final PathNames names,
                               @NotNull final Predicate<String> imported,
                               @NotNull final Map<String, String> aliases, @NotNull final ResourceId file) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(names, "names");
        Objects.requireNonNull(aliases, "aliases");
        Objects.requireNonNull(file, "file");
        return switch (node) {
            case final HirPattern.Literal literal -> constant(literal.type(), literal.span(), names,
                    imported, file);
            case final HirPattern.OptionalOf optional -> optional.value() != null
                    && optional.value().span().equals(optional.span()) ? null
                    : constructor(optional.value() == null ? "None" : "Some", optional.span(), names, aliases,
                            file);
            case final HirPattern.ResultOf result -> result.value().span().equals(result.span()) ? null
                    : constructor(result.ok() ? "Ok" : "Err", result.span(), names, aliases, file);
            case final HirPattern.DynamicValue dynamic -> {
                final String name = dynamic.variant().text();
                yield site(Site.BuiltInName.Kind.CONSTRUCTOR,
                        BuiltinSignatures.standard().constructorDeclaration(name), 0, name,
                        last(names.item(dynamic.span())), file);
            }
            default -> null;
        };
    }

    /**
     * Finds the name of a called built-in function or method.
     *
     * @param function the called built-in
     * @param span the span of the call
     * @param names the paths of the file's scripts
     * @param aliases the members of the library by the name that an import gives them
     * @param file the file
     * @return the site, or {@code null} when the call does not write the name
     */
    @Nullable
    private static Site.BuiltInName call(@NotNull final BuiltinSignature function, @NotNull final Span span,
                                         @NotNull final PathNames names,
                                         @NotNull final Map<String, String> aliases,
                                         @NotNull final ResourceId file) {
        final boolean method = function.form() == BuiltinSignature.Form.METHOD;
        final PathNames.ItemName path = method ? null : names.item(span);
        if (path != null && isAlias(path, function.name(), aliases)) {
            return new Site.BuiltInName(Site.BuiltInName.Kind.FUNCTION, function.declaration(), function.minor(),
                    path.token().span(), file);
        }
        return site(method ? Site.BuiltInName.Kind.METHOD : Site.BuiltInName.Kind.FUNCTION, function.declaration(),
                function.minor(), function.name(), method ? names.method(span) : last(path), file);
    }

    /**
     * Finds the name of a constant that a built-in type or a quantity type owns, such as {@code MAX} of
     * {@code int::MAX}.
     *
     * <p>The checker replaces such a path by its value. The owner decides the declaration when it is written as a
     * built-in type that no {@code use} item rebinds and no further name stands between it and the constant, as in
     * {@code duration::Small::MAX}; behind any other name, such as a type alias, the type of the value does.
     *
     * @param type the type of the value
     * @param span the span of the value
     * @param names the paths of the file's scripts
     * @param imported tells whether a normalised name is bound by a {@code use} item of the file
     * @param file the file
     * @return the site, or {@code null} when the value is not written as such a path
     */
    @Nullable
    private static Site.BuiltInName constant(@NotNull final CheckType type, @NotNull final Span span,
                                             @NotNull final PathNames names,
                                             @NotNull final Predicate<String> imported,
                                             @NotNull final ResourceId file) {
        final PathNames.ItemName path = names.item(span);
        if (path == null || path.module().isEmpty()) {
            return null;
        }
        final boolean language = path.owner() != null && isPrelude(path);
        if (!language && path.module().size() != 1 && type.origin() == null) {
            return null;
        }
        final String written = ScriptIdentifiers.normalize(
                (language ? path.owner() : path.module().getFirst()).text());
        final BuiltinSignatures library = BuiltinSignatures.standard();
        final String name = ScriptIdentifiers.normalize(path.token().text());
        final CheckType owner = language || path.owner() == null && !imported.test(written)
                ? CheckType.builtIn(written) : null;
        if (owner == null && type.origin() != null) {
            return site(Site.BuiltInName.Kind.CONSTANT, library.quantityMember(name), 0, name, path.token(), file);
        }
        if (owner == null && name.equals(BITS)) {
            return null;
        }
        final BuiltinSignature constant = library.constant(owner == null ? type : owner, name);
        return constant == null ? null : site(Site.BuiltInName.Kind.CONSTANT, constant.declaration(),
                constant.minor(), name, path.token(), file);
    }

    /**
     * Finds the name of a constructor of an optional value or a result.
     *
     * @param name the constructor that the checked node means
     * @param span the span of the node
     * @param names the paths of the file's scripts
     * @param aliases the members of the library by the name that an import gives them
     * @param file the file
     * @return the site, or {@code null} when the constructor is not written
     */
    @Nullable
    private static Site.BuiltInName constructor(@NotNull final String name, @NotNull final Span span,
                                                @NotNull final PathNames names,
                                                @NotNull final Map<String, String> aliases,
                                                @NotNull final ResourceId file) {
        final PathNames.ItemName written = names.item(span);
        if (written == null || written.qualified() && (written.owner() != null || !isPrelude(written))) {
            return null;
        }
        final BuiltinDeclaration declaration = BuiltinSignatures.standard().constructorDeclaration(name);
        return declaration != null && isAlias(written, name, aliases)
                ? new Site.BuiltInName(Site.BuiltInName.Kind.CONSTRUCTOR, declaration, 0, written.token().span(), file)
                : site(Site.BuiltInName.Kind.CONSTRUCTOR, declaration, 0, name, written.token(), file);
    }

    /**
     * Finds the function or the constructor of the library that a {@code use} item names.
     *
     * @param use the import
     * @param span the span of the name or of its alias
     * @param file the file
     * @return the site, or {@code null} when the library has no such function or constructor
     */
    @Nullable
    static Site.BuiltInName imported(@NotNull final ScriptItems.PreludeUse use, @NotNull final Span span,
                                     @NotNull final ResourceId file) {
        final BuiltinSignatures library = BuiltinSignatures.standard();
        final String name = use.name().text();
        final BuiltinDeclaration constructor = library.constructorDeclaration(name);
        if (constructor != null) {
            return new Site.BuiltInName(Site.BuiltInName.Kind.CONSTRUCTOR, constructor, 0, span, file);
        }
        final BuiltinSignature function = library.function(name);
        return function == null ? null : new Site.BuiltInName(Site.BuiltInName.Kind.FUNCTION, function.declaration(),
                function.minor(), span, file);
    }

    /**
     * Reports whether a path starts with the library module.
     *
     * @param path the path
     * @return whether its module is {@code xini.prelude}
     */
    private static boolean isPrelude(@NotNull final PathNames.ItemName path) {
        return ScriptModuleNames.isPrelude(String.join(".",
                path.module().stream().map(SyntaxToken::text).toList()));
    }

    /**
     * Reports whether a plain name is the one that an import gives to a member of the library.
     *
     * @param path the written name
     * @param member the name of the member
     * @param aliases the members by the name that an import gives them
     * @return whether the name is an alias of the member
     */
    private static boolean isAlias(@NotNull final PathNames.ItemName path, @NotNull final String member,
                                   @NotNull final Map<String, String> aliases) {
        return !path.qualified() && member.equals(aliases.get(ScriptIdentifiers.normalize(path.token().text())));
    }

    /**
     * Returns the last name of a path.
     *
     * @param path the path, or {@code null}
     * @return the name token, or {@code null} without a path
     */
    @Nullable
    private static SyntaxToken last(@Nullable final PathNames.ItemName path) {
        return path == null ? null : path.token();
    }

    /**
     * Builds a site when the written token is the declared name.
     *
     * @param kind what the name is
     * @param declaration the declaration, or {@code null} when the library has none
     * @param minor the minor version of the language that added the name
     * @param name the declared name
     * @param token the written name, or {@code null}
     * @param file the file
     * @return the site, or {@code null} when the token is missing or spells another name
     */
    @Nullable
    private static Site.BuiltInName site(@NotNull final Site.BuiltInName.Kind kind,
                                         @Nullable final BuiltinDeclaration declaration, final int minor,
                                         @NotNull final String name, @Nullable final SyntaxToken token,
                                         @NotNull final ResourceId file) {
        return declaration == null || token == null || !ScriptIdentifiers.normalize(token.text()).equals(name) ? null
                : new Site.BuiltInName(kind, declaration, minor, token.span(), file);
    }
}
