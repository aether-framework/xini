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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.completion.CompletionDetails;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionProvider;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.lsp.navigation.ItemTexts;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Suggests what may stand at the caret of a XINI document.
 *
 * <p>{@code CaretContext} classifies the caret from the text and the tree alone, and one source per context answers.
 * Only a context whose items are names of the file or of the files it includes opens the load of the document. When
 * that load is missing, does not match the document or fails, the items that need no names are still offered. The list
 * holds everything that may stand at the caret, in the order in which it is meant; the editor filters it by the typed
 * word.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Thread safety</h2>
 * The provider has no state.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public enum XiniCompletion implements CompletionProvider {

    /**
     * The only provider.
     */
    INSTANCE;

    /**
     * Characters after which an editor asks without being told to. Behind {@code =} and a blank only the values of a
     * key are offered.
     *
     * <p>{@code #} is none of them: it starts a comment as often as a directive, and an editor that opens a list
     * behind it takes Enter as the choice of the first item.
     */
    @NotNull
    public static final Set<Character> TRIGGERS = Set.of('[', '.', ':', '<', '/', '\'', '"', '@', '=', ' ');

    /**
     * {@inheritDoc}
     *
     * @param context {@inheritDoc}
     * @param offset {@inheritDoc}
     * @param trigger {@inheritDoc}
     * @return {@inheritDoc}
     * @throws NullPointerException if an argument is {@code null}
     * @throws CancelledException if cancellation is observed
     */
    @Override
    @NotNull
    public CompletionList complete(@NotNull final FeatureContext context,
                                   @Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                                   @NotNull final CompletionTrigger trigger) {
        Objects.requireNonNull(trigger, "trigger");
        if (LibraryDocuments.isLibraryDocument(context)) {
            return CompletionList.empty(offset);
        }
        final CaretContext caret = CaretContext.at(context, offset);
        if (isValueTrigger(trigger) && !(caret instanceof CaretContext.Constant
                || caret instanceof CaretContext.Variant)) {
            return CompletionList.empty(offset);
        }
        final CompletionList answer = switch (caret) {
            case final CaretContext.None none -> CompletionList.empty(none.word().start());
            case final CaretContext.DirectiveName name -> list(caret, FixedItems.directives(name));
            case final CaretContext.DirectiveArgument argument -> list(caret, FixedItems.argument(argument));
            case final CaretContext.Constant constant -> list(caret, FixedItems.constants());
            case final CaretContext.Variant variant -> loaded(context, offset, caret);
            case final CaretContext.IncludePath path -> IncludePathItems.complete(context, offset, path);
            case final CaretContext.ScriptName name -> loaded(context, offset, caret);
            case final CaretContext.ItemModifier item -> list(caret, FixedItems.modifiers(item.written()));
            case final CaretContext.Symbol symbol -> loaded(context, offset, caret);
            case final CaretContext.SectionName section -> loaded(context, offset, caret);
            case final CaretContext.KeyStart key -> loaded(context, offset, caret);
            case final CaretContext.TypeName type -> type.base() ? list(caret, TypeItems.items(null, type))
                    : loaded(context, offset, caret);
            case final CaretContext.UnitName unit -> loaded(context, offset, caret);
        };
        return standsAgainstSign(context, caret) ? spaced(context, caret.word().start() - 1, answer) : answer;
    }

    /**
     * Reports whether what is accepted for a value would stand directly against the equals sign in front of it, or a
     * type directly against the colon of its key.
     *
     * @param context the context of the request
     * @param caret what may stand at the caret
     * @return whether a blank is missing in front of the insertion
     */
    private static boolean standsAgainstSign(@NotNull final FeatureContext context,
                                             @NotNull final CaretContext caret) {
        final boolean type = caret instanceof CaretContext.TypeName;
        final int start = caret.word().start();
        if (start == 0 || !(type || caret instanceof CaretContext.Constant || caret instanceof CaretContext.Variant)) {
            return false;
        }
        final char before = context.text().charAt(start - 1);
        // two colons qualify a name
        return before == '=' || type && before == ':' && !(start > 1 && context.text().charAt(start - 2) == ':');
    }

    /**
     * Lets each item write a blank behind the sign as well. The blank is no part of the inserted text, because an
     * editor may show that text in its list, and the sign is replaced, because an insertion at the start of the
     * replaced word would collide with it.
     *
     * @param context the context of the request
     * @param sign the offset of the sign
     * @param list the answer
     * @return the answer with the further edit
     */
    @NotNull
    private static CompletionList spaced(@NotNull final FeatureContext context, final int sign,
                                         @NotNull final CompletionList list) {
        final TextReplacement blank = new TextReplacement(TextRange.of(sign, sign + 1),
                context.text().charAt(sign) + " ");
        return CompletionList.of(list.range(), list.items().stream().map(item -> item.withAdditionalEdits(
                Stream.concat(Stream.of(blank), item.additionalEdits().stream()).toList())).toList());
    }

    /**
     * Reports whether a character asks that stands in front of a value and nearly everywhere else.
     *
     * @param trigger why the editor asks
     * @return whether it asks because of an equals sign or a blank
     */
    private static boolean isValueTrigger(@NotNull final CompletionTrigger trigger) {
        final Character typed = trigger.character();
        return typed != null && (typed == '=' || typed == ' ');
    }

    /**
     * {@inheritDoc}
     *
     * @param context {@inheritDoc}
     * @param data {@inheritDoc}
     * @return {@inheritDoc}
     * @throws NullPointerException if an argument is {@code null}
     * @throws CancelledException if cancellation is observed
     */
    @Override
    @Nullable
    public CompletionDetails resolve(@NotNull final FeatureContext context, @NotNull final String data) {
        Objects.requireNonNull(context, "context");
        final ItemData item = ItemData.parse(Objects.requireNonNull(data, "data"));
        if (item == null) {
            return null;
        }
        try {
            final Markup documentation = switch (item.kind()) {
                case BUILT_IN_TYPE -> ItemTexts.builtInDocumentation(context, item.name());
                case TYPE -> item.file() == null ? null
                        : ItemTexts.typeDocumentation(context, item.file(), item.name());
                case KEY -> KeyItems.documentation(context, item);
                case BUILT_IN -> ItemTexts.builtInDocumentation(context, item.name());
                case ITEM -> item.file() == null ? null
                        : ItemTexts.itemDocumentation(context, item.file(), item.name());
                case MEMBER -> item.file() == null ? null
                        : ItemTexts.memberDocumentation(context, item.file(), item.name());
            };
            return documentation == null ? null : CompletionDetails.of().withDocumentation(documentation);
        } catch (final QueryFailedException failed) {
            rethrowCancelled(context, failed);
            return null;
        }
    }

    /**
     * Answers a context whose items are names, with the load of the document when it can be used.
     *
     * @param context the context of the request
     * @param offset the caret
     * @param caret what may stand at the caret
     * @return the answer
     */
    @NotNull
    private static CompletionList loaded(@NotNull final FeatureContext context, final int offset,
                                         @NotNull final CaretContext caret) {
        try (XiniEditorLoad load = load(context, caret)) {
            final LoadedCaret at = LoadedCaret.of(context, load, offset);
            if (at != null) {
                return list(caret, items(caret, at));
            }
        } catch (final QueryFailedException failed) {
            rethrowCancelled(context, failed);
        }
        return list(caret, items(caret, null));
    }

    /**
     * Opens the load that answers a context. Keys, sections, names of the configuration and units are those of the
     * document as written. What can be declared in a script needs the load that reads every script.
     *
     * @param context the context of the request
     * @param caret what may stand at the caret
     * @return the load
     */
    @NotNull
    private static XiniEditorLoad load(@NotNull final FeatureContext context, @NotNull final CaretContext caret) {
        return switch (caret) {
            case final CaretContext.ScriptName _, final CaretContext.TypeName _, final CaretContext.Variant _ ->
                    XiniEditorLoad.openForHelp(context);
            default -> XiniEditorLoad.openShared(context, context.path());
        };
    }

    /**
     * Asks the source of a context.
     *
     * @param caret what may stand at the caret
     * @param at the caret in the load, or {@code null} to get only what needs no names
     * @return the items in their order
     */
    @NotNull
    private static List<CompletionItem> items(@NotNull final CaretContext caret, @Nullable final LoadedCaret at) {
        return switch (caret) {
            case final CaretContext.Variant variant -> at == null ? List.of() : TypeItems.variants(at, variant.type());
            case final CaretContext.Symbol symbol -> at == null ? List.of() : SymbolItems.items(at, symbol);
            case final CaretContext.SectionName section -> at == null ? List.of() : SectionItems.items(at, section);
            case final CaretContext.KeyStart key -> KeyItems.items(at, key);
            case final CaretContext.TypeName type -> TypeItems.items(at, type);
            case final CaretContext.UnitName unit -> at == null ? List.of() : UnitItems.items(at, unit);
            case final CaretContext.ScriptName name -> at == null ? List.of() : ScriptItemsSource.items(at, name);
            default -> List.of();
        };
    }

    /**
     * Builds the answer of a context.
     *
     * @param caret what may stand at the caret
     * @param items the items in their order
     * @return the answer
     */
    @NotNull
    private static CompletionList list(@NotNull final CaretContext caret, @NotNull final List<CompletionItem> items) {
        return CompletionList.of(caret.word(), items);
    }

    /**
     * Ends a cancelled request.
     *
     * @param context the context of the request
     * @param failed the failure of a query
     * @throws CancelledException if the request is cancelled
     */
    static void rethrowCancelled(@NotNull final FeatureContext context,
                                         @NotNull final QueryFailedException failed) {
        if (failed.getCause() instanceof final CancelledException cancelled) {
            throw cancelled;
        }
        context.cancellation().checkCancelled();
    }
}
