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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.entry.KeyPathView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Finds the keys of missing-delimiter entries that could be secret value text.
 *
 * <p>After an unrecognized modifier beside {@code secret}, the parser cannot tell an intended key from a value that
 * followed the modifier, so a view that must not show a secret value treats the recovered key of such an entry as one.
 * The set of offsets comes from one walk of the syntax tree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SecretKeyMasking {

    /**
     * Number of syntax nodes between cancellation polls.
     */
    private static final int POLL_INTERVAL = 256;

    /**
     * Prevents construction of the static helper.
     *
     * @throws AssertionError always
     */
    private SecretKeyMasking() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds recovered key-path offsets that become ambiguous in secret entries.
     *
     * <p>The set lets a caller decide for each of its sites in constant time.
     *
     * @param root parsed file root
     * @param cancellation active cancellation
     * @return recovered key-path start offsets that must remain private
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Set<Integer> ambiguousSecretKeys(@NotNull final SyntaxNode root,
                                                   @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(cancellation, "cancellation");
        final Set<Integer> starts = new HashSet<>();
        final ArrayDeque<SyntaxNode> pending = new ArrayDeque<>();
        pending.push(root);
        int nodeCount = 0;
        while (!pending.isEmpty()) {
            if (nodeCount++ % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final SyntaxNode node = pending.pop();
            if (XiniKind.of(node.kind()) == XiniKind.ENTRY) {
                final EntryView entry = new EntryView(node);
                final KeyPathView path = entry.keyPath();
                if (path != null && XiniSecretRecovery.hasAmbiguousKey(entry)) {
                    starts.add(path.syntax().range().start());
                }
            }
            for (int index = node.elementCount() - 1; index >= 0; index--) {
                final SyntaxElement element = node.element(index);
                if (element instanceof SyntaxNode child) {
                    pending.push(child);
                }
            }
        }
        return starts;
    }
}
