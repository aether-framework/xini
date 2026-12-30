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

package de.splatgames.aether.xini.lsp;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.completion.CompletionDetails;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionProvider;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.InitializeContext;
import de.splatgames.aether.nodes.lsp.ProtocolFeature;
import de.splatgames.aether.xini.lsp.completion.XiniCompletion;
import de.splatgames.aether.xini.lsp.internal.Indentation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.List;

/**
 * Writes the frames of constructs as the connected client can take them. The only snippet items of
 * {@link XiniCompletion} are these frames, whose further lines carry the indentation of the caret's line.
 *
 * <p>A client that cannot place a caret gets no frames. A client that does not keep white space as it is sent indents
 * the further lines of an insertion itself, so that the indentation of the caret's line is taken out of them. Until
 * the client is known, the answers are those of {@link XiniCompletion}.
 *
 * <h2>Thread safety</h2>
 * One instance serves one server; what it learns of the client is published safely to the requests.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ClientFrames implements CompletionProvider {

    /**
     * Value of the protocol for an insertion whose white space is kept.
     */
    private static final long AS_IS = 1;

    /**
     * Whether the client places the caret of a snippet.
     */
    private volatile boolean snippets = true;

    /**
     * Whether the client keeps the white space of an insertion.
     */
    private volatile boolean asIs = true;

    /**
     * Creates the provider of one server.
     */
    ClientFrames() {
    }

    /**
     * Reads what the client can do.
     *
     * @param initialize what the client said about itself
     */
    void learn(@NotNull final InitializeContext initialize) {
        final ClientCapabilities client = initialize.client();
        this.snippets = client.supports(ProtocolFeature.COMPLETION_SNIPPETS);
        // A client keeps it when it says so of every insertion, or lets the items choose and has this choice.
        this.asIs = JsonNumber.of(AS_IS).equals(client.find("textDocument.completion.insertTextMode"))
                || client.find("textDocument.completion.completionItem.insertTextModeSupport.valueSet")
                instanceof final JsonArray modes && modes.elements().contains(JsonNumber.of(AS_IS));
    }

    /**
     * {@inheritDoc}
     *
     * @param context {@inheritDoc}
     * @param offset {@inheritDoc}
     * @param trigger {@inheritDoc}
     * @return {@inheritDoc}
     */
    @Override
    @NotNull
    public CompletionList complete(@NotNull final FeatureContext context,
                                   @Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                                   @NotNull final CompletionTrigger trigger) {
        final CompletionList list = XiniCompletion.INSTANCE.complete(context, offset, trigger);
        if (this.snippets && this.asIs || list.items().stream().noneMatch(ClientFrames::isFrame)) {
            return list;
        }
        final String text = context.text().asString();
        int end = Indentation.lineStart(text, offset);
        final int start = end;
        while (end < offset && (text.charAt(end) == ' ' || text.charAt(end) == '\t')) {
            end++;
        }
        final String prefix = text.substring(start, end);
        final List<CompletionItem> items = list.items().stream()
                .filter(item -> this.snippets || !isFrame(item))
                .map(item -> !this.asIs && isFrame(item) ? unindented(item, prefix) : item)
                .toList();
        return CompletionList.of(list.range(), items);
    }

    /**
     * {@inheritDoc}
     *
     * @param context {@inheritDoc}
     * @param data {@inheritDoc}
     * @return {@inheritDoc}
     */
    @Override
    @Nullable
    public CompletionDetails resolve(@NotNull final FeatureContext context, @NotNull final String data) {
        return XiniCompletion.INSTANCE.resolve(context, data);
    }

    /**
     * Reports whether an item is the frame of a construct.
     *
     * @param item the item
     * @return whether it is one
     */
    private static boolean isFrame(@NotNull final CompletionItem item) {
        return item.kind() == CompletionKind.SNIPPET;
    }

    /**
     * Takes the indentation of the caret's line out of the further lines of a frame.
     *
     * @param item the frame
     * @param prefix that indentation
     * @return the frame whose lines are indented relative to its first
     */
    @NotNull
    private static CompletionItem unindented(@NotNull final CompletionItem item, @NotNull final String prefix) {
        final CompletionItem plain = item.withInsertText(withoutPrefix(item.insertText(), prefix));
        final Integer caret = item.caret();
        if (caret == null) {
            return plain;
        }
        final String before = item.insertText().substring(0, caret);
        return plain.withCaret(withoutPrefix(before, prefix).length());
    }

    /**
     * Takes an indentation away from the start of every further line, whatever ends the line before it.
     *
     * @param text the text
     * @param prefix the indentation
     * @return the text without it
     */
    @NotNull
    private static String withoutPrefix(@NotNull final String text, @NotNull final String prefix) {
        return text.replace("\n" + prefix, "\n").replace("\r" + prefix, "\r");
    }
}
