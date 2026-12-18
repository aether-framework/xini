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

package de.splatgames.aether.xini.syntax.parse;

import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Scans the leading directive header and records its body boundary.
 *
 * <p>The boundary is syntactic: comments and blanks remain trivia, while the first section or key-position token ends
 * the header regardless of conditional meaning. Marker position is derived from raw token indexes so a leading blank is
 * not accepted as marker position.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HeaderRules extends ParserBase<XiniKind> {

    /**
     * Raw index at which a marker keyword is allowed, or {@code -1}.
     */
    private final int markerIndex;

    /**
     * Raw index of the first body token, or {@code -1} at end of input.
     */
    private final int boundary;

    /**
     * Raw index at which the leading header container ends.
     */
    private final int headerEnd;

    /**
     * Creates a raw-token header scan for one parser input.
     *
     * @param parser parser whose tokens are scanned
     * @throws NullPointerException if {@code parser} is {@code null}
     */
    HeaderRules(@NotNull final Parser parser) {
        super(Objects.requireNonNull(parser, "parser"), XiniKind.KINDS);
        this.markerIndex = markerIndex(parser.tokens());
        final TokenInput tokens = parser.tokens();
        int depth = 0;
        int outer = -1;
        int found = -1;
        boolean first = true;
        for (int index = 0; index < tokens.size(); index++) {
            if ((index & 1_023) == 0) {
                parser.options().cancellation().checkCancelled();
            }
            if (tokens.kind(index).isTrivia()) {
                continue;
            }
            final XiniKind kind = XiniKind.of(tokens.kind(index));
            if (kind == XiniKind.EOF) {
                break;
            }
            if (!first && (tokens.flags(index) & TokenFlags.AT_LINE_START) == 0) {
                continue;
            }
            first = false;
            if (!XiniKindSets.DIRECTIVE_KEYWORDS.contains(kind.kind())) {
                found = index;
                break;
            }
            if (kind == XiniKind.KW_IF || kind == XiniKind.KW_IFDEF || kind == XiniKind.KW_IFNDEF) {
                if (depth == 0) {
                    outer = index;
                }
                depth++;
            } else if (kind == XiniKind.KW_ENDIF && depth > 0) {
                depth--;
            }
        }
        this.boundary = found;
        this.headerEnd = found < 0 ? Integer.MAX_VALUE : depth > 0 ? outer : found;
    }

    /**
     * Returns the first raw token not wholly contained by the leading header.
     *
     * @return boundary index, or {@link Integer#MAX_VALUE} for a header-only file
     */
    int headerEnd() {
        return this.headerEnd;
    }

    /**
     * Returns the first body token found during the constructor scan.
     *
     * @return raw token index, or {@code -1} when the file has no body token
     */
    int boundary() {
        return this.boundary;
    }

    /**
     * Returns the raw token index at which a marker keyword is allowed.
     *
     * @return marker-position index, or {@code -1} after a shebang without a terminator
     */
    int markerIndex() {
        return this.markerIndex;
    }

    /**
     * Computes marker position from retained byte-order-mark and shebang trivia.
     *
     * @param tokens complete raw token input
     * @return allowed raw index, or {@code -1}
     */
    private static int markerIndex(@NotNull final TokenInput tokens) {
        int index = 0;
        if (index < tokens.size() && XiniKind.of(tokens.kind(index)) == XiniKind.BYTE_ORDER_MARK) {
            index++;
        }
        if (index < tokens.size() && XiniKind.of(tokens.kind(index)) == XiniKind.HASH_COMMENT
                && tokens.text(index).startsWith("#!")) {
            if (index + 1 >= tokens.size() || XiniKind.of(tokens.kind(index + 1)) != XiniKind.NEWLINE) {
                return -1;
            }
            index += 2;
        }
        return index;
    }
}
