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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirPattern;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Finds the sites of the fields and methods that a checked script names.
 *
 * <p>The struct or enum always comes from the checked node, so two types with a field of the same name never mix. Only
 * the place of the name comes from the syntax tree.
 *
 * <h2>Thread safety</h2>
 * An instance is immutable after construction.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class MemberSites {

    /**
     * The types of the load.
     */
    @NotNull
    private final TypeTable types;

    /**
     * The places of the names.
     */
    @NotNull
    private final PathNames names;

    /**
     * The file whose scripts are read.
     */
    @NotNull
    private final ResourceId file;

    /**
     * Keeps what the sites are made of.
     *
     * @param types the types of the load
     * @param names the places of the names
     * @param file the file whose scripts are read
     * @throws NullPointerException if an argument is {@code null}
     */
    MemberSites(@NotNull final TypeTable types, @NotNull final PathNames names, @NotNull final ResourceId file) {
        this.types = Objects.requireNonNull(types, "types");
        this.names = Objects.requireNonNull(names, "names");
        this.file = Objects.requireNonNull(file, "file");
    }

    /**
     * Returns the sites of the field or method names that one expression writes itself.
     *
     * @param node the checked expression
     * @return the sites in written order; empty when the expression names no member
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<Site> of(@NotNull final HirExpr node) {
        return switch (Objects.requireNonNull(node, "node")) {
            case final HirExpr.Field access -> {
                final XiniSymbol.Item owner = access.receiver().type().declaration();
                final Site site = this.field(owner, access.index(), this.names.field(access.span()), false);
                yield site == null ? List.of() : List.of(site);
            }
            case final HirExpr.StructOf literal -> this.members(literal.declaration(), null, literal.span());
            case final HirExpr.VariantOf literal -> this.members(literal.declaration(),
                    this.variant(literal.declaration(), literal.variant()), literal.span());
            case final HirExpr.CallMethod call -> this.method(call);
            default -> List.of();
        };
    }

    /**
     * Returns the sites of the field names that one pattern writes itself.
     *
     * @param node the checked pattern
     * @return the sites in written order; empty when the pattern names no field
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<Site> of(@NotNull final HirPattern node) {
        return switch (Objects.requireNonNull(node, "node")) {
            case final HirPattern.Struct pattern -> this.members(pattern.declaration(), null, pattern.span());
            case final HirPattern.Variant pattern -> this.members(pattern.declaration(),
                    this.variant(pattern.declaration(), pattern.variant()), pattern.span());
            default -> List.of();
        };
    }

    /**
     * Returns the sites of the fields on the way to a changed place, such as {@code at} and {@code x} of
     * {@code zone.at.x = 1}.
     *
     * @param local the type of the local that the place starts with
     * @param path the checked steps from the local to the place
     * @param span the span of the statement or call
     * @return the sites in written order
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<Site> changed(@NotNull final CheckType local, @NotNull final List<HirStmt.Update.Step> path,
                       @NotNull final Span span) {
        Objects.requireNonNull(local, "local");
        Objects.requireNonNull(path, "path");
        final List<@Nullable SyntaxToken> links = this.names.links(span);
        if (links.size() != path.size()) {
            return List.of();
        }
        final List<Site> found = new ArrayList<>();
        CheckType holder = local;
        for (int at = 0; at < path.size(); at++) {
            switch (path.get(at)) {
                case final HirStmt.Update.Step.Field step -> {
                    final Site site = this.field(holder.declaration(), step.index(), links.get(at), true);
                    if (site != null) {
                        found.add(site);
                    }
                    holder = step.type();
                }
                case final HirStmt.Update.Step.Index step -> holder = step.type();
            }
        }
        return List.copyOf(found);
    }

    /**
     * Returns the site of one field of a struct.
     *
     * @param owner the struct, or {@code null} when the value has no declared type
     * @param index the position of the field in the struct
     * @param name the name token, or {@code null} when the access writes none
     * @param assigned whether a statement assigns the field, completely or in part
     * @return the site, or {@code null} when the value is no struct or no name is written
     */
    @Nullable
    private Site field(@Nullable final XiniSymbol.Item owner, final int index, @Nullable final SyntaxToken name,
                       final boolean assigned) {
        final TypeTable.StructType struct = owner == null || name == null ? null : this.types.struct(owner);
        if (struct == null || index >= struct.fields().size()) {
            return null;
        }
        return new Site.FieldName(owner, null, struct.fields().get(index).name(), false, false, assigned, null,
                name.span(), this.file);
    }

    /**
     * Returns the sites of the field names in a literal or pattern.
     *
     * @param owner the struct or enum
     * @param variant the variant of the enum, or {@code null} for a struct
     * @param span the span of the literal or pattern
     * @return the sites in written order
     */
    @NotNull
    @Unmodifiable
    private List<Site> members(@NotNull final XiniSymbol.Item owner, @Nullable final TypeTable.Variant variant,
                               @NotNull final Span span) {
        final TypeTable.StructType struct = variant == null ? this.types.struct(owner) : null;
        final List<TypeTable.Field> fields = variant != null ? variant.fields()
                : struct == null ? List.of() : struct.fields();
        final List<Site> found = new ArrayList<>();
        for (final PathNames.Member member : this.names.members(span)) {
            final String name = ScriptIdentifiers.normalize(member.token().text());
            for (final TypeTable.Field field : fields) {
                if (field.name().equals(name)) {
                    found.add(new Site.FieldName(owner, variant == null ? null : variant.name(), name, false,
                            member.shorthand(), false, null, member.token().span(), this.file));
                    break;
                }
            }
        }
        return List.copyOf(found);
    }

    /**
     * Returns the name of the variant at a position of an enum.
     *
     * @param owner the enum
     * @param index the position of the variant
     * @return the normalized name, or {@code null} when the enum has no variant there
     * @throws NullPointerException if {@code owner} is {@code null}
     */
    @Nullable
    String variantName(@NotNull final XiniSymbol.Item owner, final int index) {
        final TypeTable.Variant variant = this.variant(Objects.requireNonNull(owner, "owner"), index);
        return variant == null ? null : variant.name();
    }

    /**
     * Returns the variant at a position of an enum.
     *
     * @param owner the enum
     * @param index the position of the variant
     * @return the variant, or {@code null} when the enum has none there
     */
    @Nullable
    private TypeTable.Variant variant(@NotNull final XiniSymbol.Item owner, final int index) {
        final TypeTable.EnumType type = this.types.enumType(owner);
        return type == null || index >= type.variants().size() ? null : type.variants().get(index);
    }

    /**
     * Returns the site of the name of a called method or associated function.
     *
     * @param call the checked call
     * @return the site, or an empty list when the name is not written
     */
    @NotNull
    @Unmodifiable
    private List<Site> method(@NotNull final HirExpr.CallMethod call) {
        final SyntaxToken dotted = this.names.method(call.span());
        final PathNames.ItemName path = dotted == null ? this.names.item(call.span()) : null;
        final SyntaxToken name = path == null ? dotted : path.token();
        return name == null ? List.of() : List.of(new Site.MethodName(call.method().owner(), call.method().name(),
                dotted != null, false, name.span(), this.file));
    }
}
