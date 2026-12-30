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

import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniParse;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.SoftReference;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Objects;

/**
 * Keeps the last parses of open documents, so that the load of a document does not parse the same text again.
 *
 * <p>An editor asks for the tree of a document before it asks for anything of the load, and both parse the whole text.
 * The memory may take the parses back at any time.
 *
 * <h2>Thread safety</h2>
 * Thread-safe. The parses are immutable.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class RecentParses {

    /**
     * Largest number of parses. Requests for a few documents may run at once.
     */
    private static final int MAX_PARSES = 4;

    /**
     * The parses, the latest first.
     */
    @NotNull
    private static final Deque<SoftReference<XiniParse>> PARSES = new ArrayDeque<>(MAX_PARSES + 1);

    /**
     * Prevents construction of the static helper.
     *
     * @throws AssertionError always
     */
    private RecentParses() {
        throw new AssertionError("no instances");
    }

    /**
     * Keeps a parse and drops the oldest one when there are too many.
     *
     * @param parse the parse
     * @throws NullPointerException if {@code parse} is {@code null}
     */
    public static void add(@NotNull final XiniParse parse) {
        final SoftReference<XiniParse> kept = new SoftReference<>(Objects.requireNonNull(parse, "parse"));
        synchronized (PARSES) {
            PARSES.addFirst(kept);
            if (PARSES.size() > MAX_PARSES) {
                PARSES.removeLast();
            }
        }
    }

    /**
     * Finds the latest parse of a text.
     *
     * @param text the text; its display name does not matter
     * @return the parse, or {@code null} when none is kept
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Nullable
    public static XiniParse find(@NotNull final SourceText text) {
        Objects.requireNonNull(text, "text");
        synchronized (PARSES) {
            final Iterator<SoftReference<XiniParse>> kept = PARSES.iterator();
            while (kept.hasNext()) {
                final XiniParse parse = kept.next().get();
                if (parse == null) {
                    kept.remove();
                } else if (parse.isParseOf(text)) {
                    return parse;
                }
            }
        }
        return null;
    }
}
