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

package de.splatgames.aether.xini.script.name;

import de.splatgames.aether.xini.model.path.PathSegment;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.text.Normalizer;
import java.util.Objects;

/**
 * Classifies and normalizes identifiers used by the script language.
 *
 * <p>A script identifier starts with underscore or Unicode {@code ID_Start}, continues with Unicode
 * {@code ID_Continue}, and is neither empty nor underscore alone. ASCII digits and hyphens accepted by bare path
 * segments are not accepted in their additional positions here. Keyword recognition is deliberately separate.
 *
 * <h2>Normalization</h2>
 * Identity uses NFC. Classification does not require NFC so a lexer can recognize source spelling before a name is
 * canonicalized. The operations inspect only caller-owned text, take linear time and have no separate length limit.
 *
 * <h2>Thread safety</h2>
 * The class holds no mutable state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.xini.model.path.PathSegment
 */
public final class ScriptIdentifiers {

    /**
     * Prevents instantiation of the static namespace.
     */
    private ScriptIdentifiers() {
    }

    /**
     * Reports whether text follows the script identifier production.
     *
     * @param text the complete text to classify
     * @return {@code true} for a non-keyword-independent script identifier
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isIdentifier(@NotNull final CharSequence text) {
        Objects.requireNonNull(text, "text");
        if (!PathSegment.isIdentifier(text) || "_".contentEquals(text)) {
            return false;
        }
        final int first = Character.codePointAt(text, 0);
        if (first >= '0' && first <= '9') {
            return false;
        }
        for (int index = Character.charCount(first); index < text.length();) {
            final int codePoint = Character.codePointAt(text, index);
            if (codePoint == '-') {
                return false;
            }
            index += Character.charCount(codePoint);
        }
        return true;
    }

    /**
     * Reports whether text is already in Unicode normalization form NFC.
     *
     * @param text the text to inspect
     * @return {@code true} when normalization does not change the text
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isNormalized(@NotNull final CharSequence text) {
        Objects.requireNonNull(text, "text");
        return PathSegment.isNormalized(text);
    }

    /**
     * Returns the NFC identity of a script name.
     *
     * <p>The argument itself is returned when it is already normalized. The operation does not classify identifiers.
     *
     * @param text the text to normalize
     * @return the NFC text, preserving identity for an already normalized argument
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String normalize(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        return isNormalized(text) ? text : Normalizer.normalize(text, Normalizer.Form.NFC);
    }
}
