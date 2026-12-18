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

package de.splatgames.aether.xini.syntax.view.entry;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.nodes.syntax.view.ViewType;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.internal.ViewSupport;
import de.splatgames.aether.xini.syntax.view.value.ValueView;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Provides total typed access to one parsed entry.
 *
 * <p>An entry without an equals delimiter is a declaration without a value. An equals token without a value node
 * represents the empty value. At INI level the key is a direct token; at XINI level modifiers, the key path and an
 * optional type annotation are nested nodes, so {@link #keyToken()} and {@link #key()} return {@code null}. A typed
 * declaration such as {@code port: int} has no delimiter but has a type annotation. Accessors never throw because a
 * child is missing. The view is immutable and thread-safe.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=readEntries :
 * final XiniParse parse = XiniLanguage.ini().parse(
 *         SourceUnit.standalone(SourceText.of("app.ini", "[server]\nport = \"8080\"\n")));
 * final FileView file = new FileView(parse.tree().root());
 * final SectionView server = file.sections().get(0);
 * final EntryView port = server.entries().get(0);
 * final PlainValueView value = (PlainValueView) port.value();
 * return server.name() + "." + port.key() + "=" + value.unquotedText();
 * }
 * <!-- @formatter:on -->
 *
 * <p>XINI-level paths, modifiers and type annotations are read through their nested views.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=readTypedEntry :
 * final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
 *         SourceText.of("app.xini", "secret [db]\nread-only port: int = 5432 ; default\n")));
 * final SectionView db = new FileView(parse.tree().root()).sections().get(0);
 * final EntryView port = db.entries().get(0);
 * return db.modifiers().get(0).name() + " " + db.path().segments().get(0).text() + "."
 *         + port.keyPath().segments().get(0).text() + ": " + port.type().type().name();
 * }
 * <!-- @formatter:on -->
 *
 * @param syntax wrapped {@code ENTRY} node
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record EntryView(@NotNull SyntaxNode syntax) implements AstView {

    /**
     * Entry delimiters in ascending declaration-id order.
     */
    @NotNull
    private static final KindSet DELIMITERS = XiniKind.KINDS.setOf(XiniKind.EQUALS, XiniKind.COLON);

    /**
     * Describes the sole node kind accepted by this view.
     */
    @NotNull
    public static final ViewType<EntryView> TYPE = ViewType.of(XiniKind.ENTRY.kind(), EntryView::new);

    /**
     * Validates that the wrapped node is an entry.
     *
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws IllegalArgumentException if {@code syntax} is not an {@code ENTRY} node
     */
    @SuppressWarnings("RequireJavadocComplete")
    public EntryView {
        syntax = ViewSupport.requireKind(syntax, XiniKind.KINDS.setOf(XiniKind.ENTRY), "ENTRY");
    }

    /**
     * Returns contextual modifiers attached to the entry.
     *
     * @return a fresh unmodifiable list in source order
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<ModifierView> modifiers() {
        final SyntaxNode list = this.syntax.child(XiniKind.MODIFIER_LIST.kind());
        if (list == null) {
            return Collections.unmodifiableList(new ArrayList<>());
        }
        return ViewSupport.children(list, ModifierView.TYPE);
    }

    /**
     * Returns the XINI-level key path.
     *
     * @return path view, or {@code null} for INI-level and recovered empty-key entries
     */
    @Nullable
    @Contract(pure = true)
    public KeyPathView keyPath() {
        return this.child(KeyPathView.TYPE);
    }

    /**
     * Returns the optional XINI-level type annotation.
     *
     * @return annotation view, or {@code null} when no annotation exists
     */
    @Nullable
    @Contract(pure = true)
    public TypeAnnotationView type() {
        return this.child(TypeAnnotationView.TYPE);
    }

    /**
     * Returns the INI-level entry key token.
     *
     * <p>At XINI level the key is nested in {@link #keyPath()} and this accessor returns {@code null}.
     *
     * @return the trimmed key token, or {@code null} for an empty-key or XINI-level entry
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken keyToken() {
        return this.token(XiniKind.KEY_TEXT.kind());
    }

    /**
     * Returns the key exactly as written after profile trimming.
     *
     * @return the key text, or {@code null} for an empty-key entry
     */
    @Nullable
    @Contract(pure = true)
    public String key() {
        final SyntaxToken token = this.keyToken();
        return token == null ? null : token.text();
    }

    /**
     * Returns the equals or colon delimiter token.
     *
     * @return the delimiter, or {@code null} for a key without a value
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken delimiter() {
        return this.token(DELIMITERS);
    }

    /**
     * Reports whether the entry has a delimiter, including an empty value.
     *
     * @return {@code true} when {@link #delimiter()} is present
     */
    @Contract(pure = true)
    public boolean hasDelimiter() {
        return this.delimiter() != null;
    }

    /**
     * Returns the parsed value form.
     *
     * @return the value view, or {@code null} for no-value and empty-value entries
     */
    @Nullable
    @Contract(pure = true)
    public ValueView value() {
        return this.child(ValueView.TYPE);
    }

    /**
     * Returns the kind and semantic range without key or value text.
     *
     * @return a bounded source-text-free description
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return ViewSupport.describe("EntryView", this.syntax);
    }
}
