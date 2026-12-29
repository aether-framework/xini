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

package de.splatgames.aether.xini;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Describes one immutable, safely renderable diagnostic reported by the XINI facade.
 *
 * <p>The message is plain one-line text and contains no source position. A positioned diagnostic has a one-based line
 * and Unicode code-point column; a locationless diagnostic has a {@code null} file and zero coordinates. The rendering
 * follows the safety plan selected by the operation and never exposes a secret value. Implementations are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface XiniDiagnostic {

    /**
     * Returns the stable XINI diagnostic identifier.
     *
     * <p>A BUG diagnostic without a code declaration is projected as {@code XINI5011}.
     *
     * @return an identifier such as {@code XINI5001}
     */
    @NotNull
    String code();

    /**
     * Returns the effective public severity.
     *
     * @return immutable severity classification
     */
    @NotNull
    Severity severity();

    /**
     * Returns the plain one-line diagnostic message.
     *
     * <p>Structured arguments retain their delimiters. In summary-only rendering this is the code's fixed summary for
     * a positioned diagnostic.
     *
     * @return message without a position or line terminator
     */
    @NotNull
    String message();

    /**
     * Returns the bounded one-line presented source name.
     *
     * @return source name, or {@code null} for a locationless diagnostic
     */
    @Nullable
    String file();

    /**
     * Returns the full name of the file of this diagnostic, as the load named it.
     *
     * <p>{@link #file()} is bounded: a long name is cut to an ellipsis and its last characters, so two different files
     * can share it. This value is the same name without the cut, in the canonical form the load used for the file
     * (an absolute, normalized path); only line terminators and Unicode line separators are escaped, so that the value
     * stays one line. A path is no secret and a masked load shows it as well. Use it, not {@link #file()}, to tell
     * files apart. It is {@code null} exactly when {@link #file()} is {@code null}, and for a view read from an older
     * serialized form.
     *
     * @return one-line full file name, or {@code null} for a locationless diagnostic
     */
    @Nullable
    String resource();

    /**
     * Returns the one-based presented source line.
     *
     * @return positive line, or zero for a locationless diagnostic
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int line();

    /**
     * Returns the one-based Unicode code-point column.
     *
     * @return positive column, or zero for a locationless diagnostic
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int column();

    /**
     * Returns the one-based presented line where the primary span ends.
     *
     * <p>The end is exclusive and counted like {@link #line()}: together with {@link #endColumn()} it names the
     * position just after the last character of the primary span. A diagnostic whose span is empty ends where it
     * starts, and so does one whose span touches a {@code secret} value: its end would tell how far the secret reaches.
     *
     * @return positive line at or after {@link #line()}, or zero for a locationless diagnostic
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int endLine();

    /**
     * Returns the one-based Unicode code-point column where the primary span ends, exclusive.
     *
     * <p>The column is counted like {@link #column()} and is the column of the first code point after the span on
     * {@link #endLine()}; on a one-character span it is {@code column() + 1}.
     *
     * @return positive column, or zero for a locationless diagnostic
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int endColumn();

    /**
     * Returns the help the facade prints for this diagnostic.
     *
     * <p>The text is the help of the rendered diagnostic, which is masked like the rest of the rendering: it never
     * holds a {@code secret} value. Several helps are joined by a line feed.
     *
     * @return help text, or {@code null} when the diagnostic carries none
     */
    @Nullable
    String help();

    /**
     * Returns the source line that the facade's annotated rendering prints for this diagnostic.
     *
     * <p>The value is the text of the line holding the diagnostic's primary position, without its line terminator,
     * taken from the same source view the annotated rendering reads. In a load that defines a {@code secret} value and
     * still renders source excerpts, that view is masked: each secret value is replaced by the same fixed placeholder
     * {@code ***}, whatever its length, and a value that spans several lines is shown on its first line only, the lines
     * it covers being empty. The text in front of a secret is unchanged, so {@link #column()} points at the same
     * character up to the start of the first secret on the line; a place on a secret is reported at the start of its
     * value, where the placeholder stands, and a place behind one at the start of that value as well. Tabs and control
     * characters are returned as they are; the renderer substitutes them for display. The line is the physical line of
     * the file that {@link #line()} counts, also behind a secret that spans lines; XINI has no construct that renumbers
     * lines, so no presumed line differs from it. Line numbers behind such a secret are those of the file and so show
     * how many lines it spans; nothing else about its extent is reported.
     *
     * <p>The value is {@code null} whenever the facade's own rendering prints no source excerpt: for a locationless
     * diagnostic, for every diagnostic of a load whose secrets cannot be masked completely (compact rendering), for
     * every diagnostic of a failed load that defines a secret (summary rendering), and after deserialization of a
     * view that had none. It never shows more of the file than {@link #render()} of the same diagnostic.
     *
     * @return terminator-free source line, or {@code null} when the facade prints no source for this diagnostic
     */
    @Nullable
    String sourceLine();

    /**
     * Returns this diagnostic's deterministic plain rendering.
     *
     * @return one safe rendering block without a trailing line feed
     */
    @NotNull
    String render();

    /**
     * Classifies a facade diagnostic without exposing framework types.
     *
     * <p>Framework informational and hint diagnostics both map to {@link #NOTE}.
     *
     * <p>This enum is closed: its constants are the complete set, and adding one is a major change.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Severity {
        /**
         * Invalid configuration or a failed operation.
         */
        ERROR,
        /**
         * Suspicious input that remains processable.
         */
        WARNING,
        /**
         * Informational or low-priority guidance.
         */
        NOTE,
        /**
         * An internal implementation defect.
         */
        BUG
    }
}
