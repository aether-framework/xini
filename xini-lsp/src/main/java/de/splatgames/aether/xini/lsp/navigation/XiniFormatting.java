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
import de.splatgames.aether.nodes.ide.format.FormattingOptions;
import de.splatgames.aether.nodes.ide.format.FormattingProvider;
import de.splatgames.aether.xini.format.XiniFormatOptions;
import de.splatgames.aether.xini.format.XiniFormatResult;
import de.splatgames.aether.xini.format.XiniFormatter;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Formats a whole document with the XINI formatter.
 *
 * <p>The editor's tab size becomes the indentation width, clamped to the formatter's range of 1 to 16, and its choice
 * of spaces or tabs is kept. A document the formatter refuses, for example one with a syntax error, or one that is
 * already formatted gets no edit. Formatter diagnostics are never published. Range formatting keeps the host's
 * default. A text of the standard library stays as it is.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class XiniFormatting implements FormattingProvider {

    /**
     * The shared stateless instance.
     */
    @NotNull
    public static final XiniFormatting INSTANCE = new XiniFormatting();

    /**
     * Largest indentation width the formatter accepts.
     */
    private static final int MAX_INDENT = 16;

    /**
     * Prevents construction outside the shared instance.
     */
    private XiniFormatting() {
    }

    /**
     * Returns the formatted text of the context's document.
     *
     * @param context active feature context
     * @param options the editor's formatting preferences
     * @return the formatted text, or {@code null} when the formatter refuses the document or changes nothing
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    @Override
    public String format(@NotNull final FeatureContext context, @NotNull final FormattingOptions options) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(options, "options");
        if (LibraryDocuments.isLibraryDocument(context)) {
            return null;
        }
        final XiniFormatOptions formatOptions = XiniFormatOptions.defaults().toBuilder()
                .indentWidth(Math.clamp(options.tabSize(), 1, MAX_INDENT))
                .useTabs(!options.insertSpaces())
                .build();
        final XiniFormatResult result = XiniFormatter.create(formatOptions)
                .format(context.unit(), context.cancellation());
        return result.succeeded() && result.changed() ? result.text() : null;
    }
}
