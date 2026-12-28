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

import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.xini.lsp.navigation.ItemTexts;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Items that the language fixes: directives, their fixed arguments, modifiers and the constants of {@code bool}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class FixedItems {

    /**
     * Directives that only a header accepts, in the order in which a header is written.
     */
    @NotNull
    private static final List<XiniKind> HEADER = List.of(XiniKind.KW_MODULE, XiniKind.KW_INCLUDE,
            XiniKind.KW_INCLUDE_OPTIONAL, XiniKind.KW_SCRIPTS, XiniKind.KW_DEFINE, XiniKind.KW_UNDEF);

    /**
     * Directives that every line accepts.
     */
    @NotNull
    private static final List<XiniKind> ANYWHERE = List.of(XiniKind.KW_IF, XiniKind.KW_IFDEF, XiniKind.KW_IFNDEF,
            XiniKind.KW_ELIF, XiniKind.KW_ELSE, XiniKind.KW_ENDIF, XiniKind.KW_ERROR, XiniKind.KW_WARNING,
            XiniKind.KW_REGION, XiniKind.KW_ENDREGION);

    /**
     * Prevents construction of the source.
     */
    private FixedItems() {
        throw new AssertionError("no instances");
    }

    /**
     * Lists the directives that the caret's line accepts.
     *
     * @param caret the name of a directive
     * @return the items in the order of a header
     */
    @NotNull
    static @Unmodifiable List<CompletionItem> directives(@NotNull final CaretContext.DirectiveName caret) {
        final List<XiniKind> kinds = new ArrayList<>();
        if (caret.firstLine()) {
            kinds.add(XiniKind.KW_XINI);
        }
        if (caret.header()) {
            kinds.addAll(HEADER);
            if (caret.module()) {
                kinds.remove(XiniKind.KW_MODULE);
            }
            if (caret.scripts()) {
                kinds.remove(XiniKind.KW_SCRIPTS);
            }
        }
        kinds.addAll(ANYWHERE);
        if (caret.versionOneOne()) {
            kinds.add(kinds.indexOf(XiniKind.KW_ELSE), XiniKind.KW_ELIFDEF);
            kinds.add(kinds.indexOf(XiniKind.KW_ELSE), XiniKind.KW_ELIFNDEF);
        }
        final List<CompletionItem> items = new ArrayList<>(kinds.size());
        for (final XiniKind kind : kinds) {
            final String word = String.valueOf(kind.spec().fixedText());
            items.add(CompletionItem.of(word, CompletionKind.KEYWORD).withDetail(ItemTexts.directive(word)));
        }
        return List.copyOf(items);
    }

    /**
     * Lists the words that an argument of a directive may be.
     *
     * @param caret the argument
     * @return the versions of the language, or the script modes from the closed to the open one
     */
    @NotNull
    static @Unmodifiable List<CompletionItem> argument(@NotNull final CaretContext.DirectiveArgument caret) {
        final List<CompletionItem> items = new ArrayList<>();
        switch (caret.argument()) {
            case XINI_VERSION -> {
                for (int minor = 0; minor <= XiniLanguage.versionMinor(); minor++) {
                    final String version = XiniLanguage.versionMajor() + (minor == 0 ? "" : "." + minor);
                    items.add(CompletionItem.of(version, CompletionKind.VALUE)
                            .withDetail("version " + version + " of the language"));
                }
            }
            case SCRIPT_MODE -> {
                for (final ScriptMode mode : List.of(ScriptMode.DENY, ScriptMode.TEXT, ScriptMode.ALLOW)) {
                    items.add(CompletionItem.of(mode.name().toLowerCase(Locale.ROOT), CompletionKind.KEYWORD)
                            .withDetail(ItemTexts.scriptMode(mode)));
                }
            }
        }
        return List.copyOf(items);
    }

    /**
     * Lists the modifiers that a line does not have yet.
     *
     * @param written the modifiers of the line
     * @return the items in the order of the language
     */
    @NotNull
    static @Unmodifiable List<CompletionItem> modifiers(@NotNull final Set<XiniModifier> written) {
        final List<CompletionItem> items = new ArrayList<>();
        for (final XiniModifier modifier : XiniModifier.values()) {
            if (!written.contains(modifier)) {
                items.add(CompletionItem.of(modifier.keyword(), CompletionKind.KEYWORD)
                        .withDetail(ItemTexts.modifier(modifier)));
            }
        }
        return List.copyOf(items);
    }

    /**
     * Lists the constants of the type {@code bool}.
     *
     * @return the two items
     */
    @NotNull
    static @Unmodifiable List<CompletionItem> constants() {
        return List.of(CompletionItem.of("true", CompletionKind.CONSTANT),
                CompletionItem.of("false", CompletionKind.CONSTANT));
    }
}
