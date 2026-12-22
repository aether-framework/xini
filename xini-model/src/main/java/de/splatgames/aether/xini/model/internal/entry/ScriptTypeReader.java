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

package de.splatgames.aether.xini.model.internal.entry;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.item.ScriptBlockView;
import de.splatgames.aether.xini.syntax.view.script.body.ItemBlockBodyView;
import de.splatgames.aether.xini.syntax.view.script.declaration.EnumDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.StructDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.TypeAliasDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.UseDeclView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Reads the names of the types in the active script blocks of one file, without analysing or running a script.
 *
 * <p>The model must know these names in every permission mode, also where a block is kept as text. The text of each
 * block is therefore parsed here on its own. No diagnostic leaves this reader, and a block with a syntax error names
 * nothing. The rules which names count are those of {@code ItemCollector} in the script module, which the model cannot
 * use; {@code TypeNamesAgreeTest} in the conformance module compares the two.
 *
 * <p>The walks are iterative and bounded by the syntax tree; cancellation is polled every 256 nodes or items. The
 * class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class ScriptTypeReader {

    /**
     * The word that every script block begins with; a text without it has no block.
     */
    @NotNull
    private static final String KEYWORD = "script";

    /**
     * The built-in types that files of version 1.0 cannot declare in addition to the primitive ones.
     */
    @NotNull
    private static final Set<String> RESERVED_AT_FIRST = Set.of("List", "Map", "Result", "Section", "Value");

    /**
     * Module names that belong to the language and never name a file.
     */
    @NotNull
    private static final Set<String> RESERVED_MODULES = Set.of("host", "clock", "random", "env");

    /**
     * Prevents instantiation of the static helper.
     */
    private ScriptTypeReader() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads the type names of one document.
     *
     * @param document parsed document
     * @param minor minor version of the language that the file uses
     * @param module module name of the file, or {@code null} when it has none
     * @param active active-item index
     * @param cancellation cooperative token
     * @return immutable names, {@link ScriptTypeNames#NONE} without a usable block
     * @throws NullPointerException if a required argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static ScriptTypeNames read(@NotNull final XiniDocument document, final int minor,
                                       @Nullable final ModuleName module, @NotNull final ActiveItems active,
                                       @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(active, "active");
        Objects.requireNonNull(cancellation, "cancellation");
        if (document.view() == null || document.level() != XiniLevel.XINI
                || !document.text().contains(KEYWORD)) {
            return ScriptTypeNames.NONE;
        }
        final List<SyntaxNode> blocks = new ArrayList<>();
        for (final SyntaxNode node : blocks(document.syntax().root(), cancellation)) {
            if (active.isActive(node.range().start())) {
                blocks.add(node);
            }
        }
        if (blocks.isEmpty()) {
            return ScriptTypeNames.NONE;
        }
        final XiniLanguage language = XiniLanguage.of(XiniLevel.XINI,
                document.options().withScriptStructure(ScriptStructure.STRUCTURED));
        final Names names = new Names(minor, module != null, cancellation);
        for (final SyntaxNode block : blocks) {
            final TextRange range = block.range();
            final XiniParse parse = language.parse(SourceUnit.standalone(SourceText.of(document.unit().name(),
                    document.text().substring(range.start(), range.end()))), cancellation);
            if (parse.hasErrors()) {
                continue;
            }
            for (final SyntaxNode structured : blocks(parse.tree().root(), cancellation)) {
                final ItemBlockBodyView body = ItemBlockBodyView.find(new ScriptBlockView(structured));
                if (body != null) {
                    names.add(body);
                }
            }
        }
        return new ScriptTypeNames(names.declared, names.exported, names.imports);
    }

    /**
     * Reports whether a name of a type always means the type of the language.
     *
     * @param name normalized name
     * @param minor minor version of the language that the file uses
     * @return whether no declaration or import of the file can take the name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public static boolean isReserved(@NotNull final String name, final int minor) {
        Objects.requireNonNull(name, "name");
        return "never".equals(name) || XiniType.builtIn(name) != null
                || minor < TypeAnnotations.RANKED_SINCE && RESERVED_AT_FIRST.contains(name);
    }

    /**
     * Finds the script blocks below one node in source order, without descending into them.
     *
     * @param root file root
     * @param cancellation cooperative token
     * @return block nodes
     */
    @NotNull
    private static List<SyntaxNode> blocks(@NotNull final SyntaxNode root, @NotNull final Cancellation cancellation) {
        final List<SyntaxNode> blocks = new ArrayList<>();
        final ArrayDeque<SyntaxNode> open = new ArrayDeque<>();
        open.push(root);
        int visited = 0;
        while (!open.isEmpty()) {
            if ((visited++ & 0xff) == 0) {
                cancellation.checkCancelled();
            }
            final SyntaxNode node = open.pop();
            final XiniKind kind = XiniKind.of(node.kind());
            if (kind == XiniKind.SCRIPT_BLOCK) {
                blocks.add(node);
                continue;
            }
            if (kind == XiniKind.ENTRY) {
                continue;
            }
            for (int index = node.elementCount() - 1; index >= 0; index--) {
                final SyntaxElement element = node.element(index);
                if (element instanceof final SyntaxNode child) {
                    open.push(child);
                }
            }
        }
        return blocks;
    }

    /**
     * Collects the names of one file.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Names {

        /**
         * Minor version of the file.
         */
        private final int minor;

        /**
         * Whether the file has a module name, without which {@code pub} exports nothing.
         */
        private final boolean named;

        /**
         * Cooperative token.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Declared names.
         */
        @NotNull
        private final Set<String> declared = new HashSet<>();

        /**
         * Exported names.
         */
        @NotNull
        private final Set<String> exported = new HashSet<>();

        /**
         * Imports by local name.
         */
        @NotNull
        private final Map<String, ScriptTypeNames.Import> imports = new HashMap<>();

        /**
         * Number of visited items.
         */
        private int visited;

        /**
         * Creates an empty collection.
         *
         * @param minor minor version of the file
         * @param named whether the file has a module name
         * @param cancellation cooperative token
         */
        private Names(final int minor, final boolean named, @NotNull final Cancellation cancellation) {
            this.minor = minor;
            this.named = named;
            this.cancellation = cancellation;
        }

        /**
         * Adds the items of one block.
         *
         * @param body block without syntax errors
         */
        private void add(@NotNull final ItemBlockBodyView body) {
            for (final Object item : body.items()) {
                if ((this.visited++ & 0xff) == 0) {
                    this.cancellation.checkCancelled();
                }
                if (item instanceof final StructDeclView struct) {
                    this.declare(struct.nameToken(), struct.isPub());
                } else if (item instanceof final EnumDeclView enumeration) {
                    this.declare(enumeration.nameToken(), enumeration.isPub());
                } else if (item instanceof final TypeAliasDeclView alias) {
                    this.declare(alias.nameToken(), alias.isPub());
                } else if (item instanceof final UseDeclView use) {
                    this.bring(use);
                }
            }
        }

        /**
         * Adds one declared type; the first declaration of a name counts.
         *
         * @param token name, or {@code null} after recovery
         * @param isPublic whether {@code pub} was written
         */
        private void declare(@Nullable final SyntaxToken token, final boolean isPublic) {
            if (token == null) {
                return;
            }
            final String name = normalize(token.text());
            if (isReserved(name, this.minor)) {
                return;
            }
            if (this.declared.add(name) && isPublic && this.named) {
                this.exported.add(name);
            }
        }

        /**
         * Adds one import; the first import of a local name counts.
         *
         * @param use import view
         */
        private void bring(@NotNull final UseDeclView use) {
            final SyntaxToken nameToken = use.nameToken();
            if (nameToken == null || use.module().isEmpty()) {
                return;
            }
            final String module = String.join(".", use.module().stream().map(SyntaxToken::text).toList());
            if (RESERVED_MODULES.contains(module)) {
                return;
            }
            final SyntaxToken alias = use.aliasToken();
            this.imports.putIfAbsent(normalize(alias == null ? nameToken.text() : alias.text()),
                    new ScriptTypeNames.Import(module, normalize(nameToken.text())));
        }

        /**
         * Brings a name into the form in which names are compared.
         *
         * @param name name as written
         * @return name in NFC
         */
        @NotNull
        private static String normalize(@NotNull final String name) {
            return Normalizer.normalize(name, Normalizer.Form.NFC);
        }
    }
}
