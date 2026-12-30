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

package de.splatgames.aether.xini.script.internal.type;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves model-facing named types declared directly by one file.
 *
 * <p>Imports and quantity declarations are intentionally absent. An alias is exposed only when its transparent target
 * is a nominal structure or enumeration declared by this file, satisfying the model resolver's non-optional named-type
 * contract.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. File-local indexes are copied before publication, while load-wide immutable
 * tables are shared by every resolver of that load.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
final class FileTypeResolver implements TypeResolver {
    /**
     * File identity for bounded descriptions.
     */
    @NotNull private final ResourceId file;
    /**
     * Own accepted type declarations by normalized name.
     */
    @NotNull private final Map<String, XiniSymbol.Item> declarations;
    /**
     * Cached unit variants by directly declared enumeration.
     */
    @NotNull private final Map<XiniSymbol.Item, List<String>> unitVariants;
    /**
     * Lowered aliases that the file declares.
     */
    @NotNull private final Map<XiniSymbol.Item, CheckType> aliases;
    /**
     * Stores one file-local resolver.
     *
     * @param file file identity
     * @param declarations own accepted type declarations
     * @param aliases lowered aliases
     * @param enums enumeration descriptions
     * @throws NullPointerException if a required argument or list element is {@code null}
     */
    FileTypeResolver(@NotNull final ResourceId file, @NotNull final List<XiniSymbol.Item> declarations,
                     @NotNull final Map<XiniSymbol.Item, CheckType> aliases,
                     @NotNull final Map<XiniSymbol.Item, TypeTable.EnumType> enums) {
        this.file = Objects.requireNonNull(file, "file");
        final Map<XiniSymbol.Item, TypeTable.EnumType> enumDescriptions = Objects.requireNonNull(enums, "enums");
        final Map<String, XiniSymbol.Item> declarationsByName = new LinkedHashMap<>();
        final Map<XiniSymbol.Item, List<String>> variantsByEnumeration = new LinkedHashMap<>();
        for (final XiniSymbol.Item declaration : List.copyOf(Objects.requireNonNull(declarations, "declarations"))) {
            declarationsByName.putIfAbsent(declaration.name().text(), declaration);
            final TypeTable.EnumType enumeration = enumDescriptions.get(declaration);
            if (enumeration == null) {
                continue;
            }
            final List<String> variants = new ArrayList<>();
            for (final TypeTable.Variant variant : enumeration.variants()) {
                if (variant.form() == TypeTable.Form.UNIT) {
                    variants.add(variant.name());
                }
            }
            variantsByEnumeration.put(declaration, List.copyOf(variants));
        }
        this.declarations = Map.copyOf(declarationsByName);
        this.unitVariants = Map.copyOf(variantsByEnumeration);
        Objects.requireNonNull(aliases, "aliases");
        final Map<XiniSymbol.Item, CheckType> ownAliases = new LinkedHashMap<>();
        for (final XiniSymbol.Item declaration : this.declarations.values()) {
            final CheckType target = aliases.get(declaration);
            if (target != null) {
                ownAliases.put(declaration, target);
            }
        }
        this.aliases = Map.copyOf(ownAliases);
    }

    /**
     * Resolves a directly declared nominal name or transparent alias.
     *
     * @param name source spelling to normalize to NFC
     * @return non-optional named model type, or {@code null}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    @Override
    public XiniType resolve(@NotNull final String name) {
        final XiniSymbol.Item declaration = this.find(name);
        if (declaration == null) {
            return null;
        }
        if (declaration.kind() == ItemKind.STRUCT || declaration.kind() == ItemKind.ENUM) {
            return XiniType.named(declaration.name().text());
        }
        if (declaration.kind() == ItemKind.TYPE_ALIAS) {
            final CheckType target = this.aliases.get(declaration);
            if (target != null && target.declaration() != null
                    && target.declaration().file().equals(this.file)
                    && (target.declaration().kind() == ItemKind.STRUCT
                    || target.declaration().kind() == ItemKind.ENUM)) {
                return target.atom();
            }
        }
        return null;
    }

    /**
     * Returns unit variants of a directly declared enumeration.
     *
     * @param name source spelling to normalize to NFC
     * @return immutable unit-variant names, or {@code null}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    @Unmodifiable
    @Override
    public List<String> enumVariants(@NotNull final String name) {
        final XiniSymbol.Item declaration = this.find(name);
        return declaration == null ? null : this.unitVariants.get(declaration);
    }

    /**
     * Finds an own declaration by normalized name.
     *
     * @param name source spelling
     * @return declaration, or {@code null}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    private XiniSymbol.Item find(@NotNull final String name) {
        final String normalized = ScriptIdentifiers.normalize(Objects.requireNonNull(name, "name"));
        return this.declarations.get(normalized);
    }

    /**
     * Reports whether another resolver answers every request like this one.
     *
     * <p>An editor keeps what it derived from the types of a file as long as an edit leaves them equal.
     *
     * @param other the object to compare with, or {@code null}
     * @return whether it resolves the same declarations of the same file
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final FileTypeResolver resolver && this.file.equals(resolver.file)
                && this.declarations.equals(resolver.declarations)
                && this.unitVariants.equals(resolver.unitVariants) && this.aliases.equals(resolver.aliases);
    }

    /**
     * Returns the hash of the file and of its declarations.
     *
     * @return the hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.file, this.declarations);
    }

    /**
     * Returns a bounded source-value-free description.
     *
     * @return file-local resolver description
     */
    @NotNull
    @Override
    public String toString() {
        return "TypeResolver[" + this.file + ']';
    }
}
