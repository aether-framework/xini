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
package de.splatgames.aether.xini.lsp.hint;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.hints.InlayHint;
import de.splatgames.aether.nodes.ide.hints.InlayHintProvider;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.navigation.InlayHints;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Shows in an editor what a call, a {@code let} and a unit literal do not say themselves.
 *
 * <p>Broken files never lead to an exception; only a cancellation passes through.
 *
 * <h2>Thread safety</h2>
 * The shared instance has no state and can be used from any thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class XiniInlayHints implements InlayHintProvider {

    /**
     * The shared stateless instance.
     */
    @NotNull
    public static final XiniInlayHints INSTANCE = new XiniInlayHints();

    /**
     * Prevents construction outside the shared instance.
     */
    private XiniInlayHints() {
    }

    /**
     * Computes the hints for a part of a file.
     *
     * @param context the context of the request
     * @param range the part that the editor is about to show
     * @return the hints of the part, possibly none
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public List<InlayHint> hints(@NotNull final FeatureContext context, @NotNull final TextRange range) {
        return InlayHints.of(context, range);
    }
}
