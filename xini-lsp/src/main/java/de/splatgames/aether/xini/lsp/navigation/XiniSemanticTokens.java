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
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightModifier;
import de.splatgames.aether.nodes.ide.highlight.HighlightProvider;
import de.splatgames.aether.nodes.ide.highlight.HighlightSink;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.analysis.InactiveRegions;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.lsp.internal.XiniHighlighting;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.type.AnnotationNames;
import de.splatgames.aether.xini.script.name.ItemKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Emits the syntax tokens, and the semantic tokens that the syntax alone cannot tell: units, quantity types, key
 * reads and script items.
 *
 * <p>A unit is a {@link #UNIT} token in a quantity declaration, in a factor, in a literal on a key and in a script
 * literal; a quantity type's name is a {@code type} token where it is declared and where it annotates a key or a
 * script; a key read is a {@code property}, a section read a {@code namespace}; a script item has the kind of what it
 * declares. A built-in type name such as {@code int} or {@code List} is a {@code type} token with
 * {@code defaultLibrary}, and so are a built-in {@code function}, {@code method}, constant, which is a read-only
 * {@code variable}, and constructor, which is an {@code enumMember}; an enum variant is an {@code enumMember}, a
 * parameter a {@code parameter} and a local binding a {@code variable}, where declared and where used. Declaration
 * sites carry the {@code declaration} modifier, units of built-in types {@code defaultLibrary}. Keys, sections and
 * modifiers keep the tokens of the syntax pass, as do attributes such as {@code @deprecated}, which are one
 * {@code decorator}. A key read through {@code self} or {@code root} is a {@code property} on the key's name; a field
 * is a {@link #FIELD} token, except in a shorthand, where the name keeps the kind of the local it stands for. Nothing
 * is emitted inside an inactive branch, which the diagnostics already grey. Only the load of the requesting document
 * is read. A text of the standard library is no configuration file; its names come from its own syntax tree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class XiniSemanticTokens implements HighlightProvider {

    /**
     * The token kind of a unit: a member of its quantity type, shown as an enum member by clients without it.
     */
    @NotNull
    public static final HighlightKind UNIT = HighlightKind.custom("unit", HighlightKind.ENUM_MEMBER);

    /**
     * The token kind of a name in a module path in front of {@code ::}, shown as a namespace by clients without it.
     */
    @NotNull
    public static final HighlightKind MODULE = HighlightKind.custom("module", HighlightKind.NAMESPACE);

    /**
     * The token kind of a {@code _} in a script, shown as a variable by clients without it.
     */
    @NotNull
    public static final HighlightKind WILDCARD = HighlightKind.custom("wildcard", HighlightKind.VARIABLE);

    /**
     * The token kind of a field of a struct or enum variant, shown as a variable by clients without it, so that it
     * never looks like a key.
     */
    @NotNull
    public static final HighlightKind FIELD = HighlightKind.custom("field", HighlightKind.VARIABLE);

    /**
     * The custom kinds the provider emits, for the language's legend.
     */
    @NotNull
    public static final List<HighlightKind> KINDS = List.of(UNIT, MODULE, WILDCARD, FIELD);

    /**
     * The shared stateless instance.
     */
    @NotNull
    public static final XiniSemanticTokens INSTANCE = new XiniSemanticTokens();

    /**
     * Sites emitted between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Prevents construction outside the shared instance.
     */
    private XiniSemanticTokens() {
    }

    /**
     * Emits the semantic tokens of the context's document that touch the requested range.
     *
     * @param context active feature context
     * @param range the requested range, or {@code null} for the whole document
     * @param sink the emission sink
     * @throws NullPointerException if {@code context} or {@code sink} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Override
    public void highlight(@NotNull final FeatureContext context, @Nullable final TextRange range,
                          @NotNull final HighlightSink sink) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(sink, "sink");
        final LibrarySites library = LibrarySites.of(context);
        if (library != null) {
            library.paint(context, range, sink);
            return;
        }
        try (NavigationLoad load = NavigationLoad.open(context)) {
            final Cancellation cancellation = context.cancellation();
            if (load == null) {
                SyntaxPaint.paint(context.syntax().tree().root(), range, XiniHighlighting.CLASSIFIER,
                        AnnotationNames.NONE, List.of(), false, sink, cancellation);
                return;
            }
            final SiteIndex index = load.index(load.document());
            final XiniDocument document = index.document();
            SyntaxPaint.paint(context.syntax().tree().root(), range, XiniHighlighting.CLASSIFIER,
                    QuantitySites.names(load.load(), load.document()), inactive(load),
                    document != null && document.options().docComments(), sink, cancellation);
            int steps = 0;
            Span read = null;
            for (final Site site : index.all()) {
                if (++steps % POLL_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                if (site instanceof Site.KeyRead) {
                    read = site.span();
                } else if (site instanceof Site.KeyWrite && site.span().equals(read)) {
                    continue;
                }
                final HighlightKind kind = kind(site);
                if (kind == null) {
                    continue;
                }
                final TextRange placed = load.ownRange(site.nameSpan());
                if (placed == null || placed.isEmpty() || placed.end() > context.text().length()
                        || range != null && (placed.end() <= range.start() || placed.start() >= range.end())) {
                    continue;
                }
                sink.token(placed, kind, modifiers(site));
                final Span amount = amount(site);
                if (amount != null) {
                    final TextRange number = load.ownRange(amount);
                    if (number != null && !number.isEmpty() && number.end() <= context.text().length()
                            && (range == null || number.end() > range.start() && number.start() < range.end())) {
                        sink.token(number, HighlightKind.NUMBER, 0);
                    }
                }
            }
            for (final Site site : load.mentions(load.document())) {
                if (++steps % POLL_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                final HighlightKind kind = kind(site);
                final TextRange placed = kind == null ? null : load.ownRange(site.nameSpan());
                if (placed != null && !placed.isEmpty() && placed.end() <= context.text().length()
                        && (range == null || placed.end() > range.start() && placed.start() < range.end())) {
                    sink.token(placed, kind, modifiers(site));
                }
            }
        }
    }

    /**
     * Returns the inactive branches of the root document in the coordinates of the requesting document's text.
     *
     * @param load the navigation load
     * @return ascending ranges; empty when the requesting document is not the root or nothing was evaluated
     */
    @NotNull
    private static List<TextRange> inactive(@NotNull final NavigationLoad load) {
        final XiniEditorLoad model = load.load();
        final XiniDocument root = model.isLoaded() ? model.graph().root() : null;
        if (root == null) {
            return List.of();
        }
        final List<TextRange> result = new ArrayList<>();
        for (final TextRange range : InactiveRegions.of(model)) {
            final TextRange placed = load.ownRange(new Span(root.unit().id(), range.start(), range.end()));
            if (placed != null) {
                result.add(placed);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Chooses the token kind of a site.
     *
     * @param site a site of the document
     * @return the kind, or {@code null} for a site the syntax highlighter already colours
     */
    @Nullable
    private static HighlightKind kind(@NotNull final Site site) {
        return switch (site) {
            case Site.UnitName _, Site.BuiltInUnit _ -> UNIT;
            case Site.QuantityName _ -> HighlightKind.TYPE;
            case Site.KeyRead _, Site.KeyWrite _ -> HighlightKind.PROPERTY;
            case Site.SectionRead _ -> HighlightKind.NAMESPACE;
            case Site.ItemUse use -> item(use.item().kind());
            case Site.ItemName name -> item(name.item().kind());
            case Site.VariantName _ -> HighlightKind.ENUM_MEMBER;
            case Site.LocalName local -> local.parameter() ? HighlightKind.PARAMETER : HighlightKind.VARIABLE;
            case Site.BuiltInType type -> type.annotation() ? null : HighlightKind.TYPE;
            case Site.BuiltInName name -> switch (name.kind()) {
                case FUNCTION -> HighlightKind.FUNCTION;
                case METHOD -> HighlightKind.METHOD;
                case CONSTANT -> HighlightKind.VARIABLE;
                case CONSTRUCTOR -> HighlightKind.ENUM_MEMBER;
            };
            case Site.CallName call -> call.method() ? HighlightKind.METHOD : HighlightKind.FUNCTION;
            case Site.MethodName method -> method.method() ? HighlightKind.METHOD : HighlightKind.FUNCTION;
            case Site.FieldName field -> field.shorthand() ? null : FIELD;
            case Site.ModulePart _ -> MODULE;
            case Site.Wildcard _ -> WILDCARD;
            case Site.KeyName _, Site.KeyValue _, Site.SectionName _, Site.IncludePath _,
                 Site.HeaderName _, Site.SymbolUse _, Site.DirectiveWord _, Site.OverrideWord _,
                 Site.AllowAttribute _ -> null;
        };
    }

    /**
     * Returns the span of the amount a unit site's literal writes in front of the unit.
     *
     * @param site a site of the document
     * @return the amount's span, or {@code null} for any other site and for a unit applied by name
     */
    @Nullable
    private static Span amount(@NotNull final Site site) {
        return switch (site) {
            case Site.UnitName unit -> unit.amount();
            case Site.BuiltInUnit unit -> unit.amount();
            default -> null;
        };
    }

    /**
     * Chooses the token kind of a script item.
     *
     * @param kind the item's kind
     * @return the token kind
     */
    @NotNull
    private static HighlightKind item(@NotNull final ItemKind kind) {
        return switch (kind) {
            case FN, EXTERN_FN -> HighlightKind.FUNCTION;
            case EXTERN_CAPABILITY -> HighlightKind.NAMESPACE;
            case CONST -> HighlightKind.VARIABLE;
            case STRUCT -> HighlightKind.STRUCT;
            case ENUM -> HighlightKind.ENUM;
            case TYPE_ALIAS, QUANTITY -> HighlightKind.TYPE;
        };
    }

    /**
     * Chooses the modifiers of a site's token.
     *
     * @param site a site of the document
     * @return the modifier mask
     */
    private static int modifiers(@NotNull final Site site) {
        return switch (site) {
            case Site.UnitName unit -> unit.isDeclaration() ? HighlightModifier.DECLARATION.mask() : 0;
            case Site.QuantityName name -> name.isDeclaration() ? HighlightModifier.DECLARATION.mask() : 0;
            case Site.ItemName name -> name.item().kind() == ItemKind.CONST
                    ? HighlightModifier.combine(HighlightModifier.DECLARATION, HighlightModifier.READONLY)
                    : HighlightModifier.DECLARATION.mask();
            case Site.ItemUse use -> use.item().kind() == ItemKind.CONST
                    ? HighlightModifier.READONLY.mask() : 0;
            case Site.BuiltInUnit _, Site.BuiltInType _ -> HighlightModifier.DEFAULT_LIBRARY.mask();
            case Site.BuiltInName name -> name.kind() == Site.BuiltInName.Kind.CONSTANT
                    ? HighlightModifier.combine(HighlightModifier.DEFAULT_LIBRARY, HighlightModifier.READONLY)
                    : HighlightModifier.DEFAULT_LIBRARY.mask();
            case Site.VariantName variant -> variant.declaration() ? HighlightModifier.DECLARATION.mask() : 0;
            case Site.LocalName local -> local.declaration() ? HighlightModifier.DECLARATION.mask() : 0;
            case Site.CallName call -> call.declaration() ? HighlightModifier.DECLARATION.mask() : 0;
            case Site.FieldName field -> field.declaration() ? HighlightModifier.DECLARATION.mask() : 0;
            case Site.MethodName method -> method.declaration() ? HighlightModifier.DECLARATION.mask() : 0;
            default -> 0;
        };
    }
}
