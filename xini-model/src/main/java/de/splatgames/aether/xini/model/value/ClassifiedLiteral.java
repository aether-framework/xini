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

package de.splatgames.aether.xini.model.value;

import de.splatgames.aether.xini.model.type.XiniValueKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Holds a bare value's exact text, optional typed value, spelling style and context-free findings.
 *
 * <p>{@link #value()} is {@code null} exactly when the literal is text. This keeps classification total even for Java
 * strings containing unpaired surrogates, which {@link XiniValue.Text} deliberately rejects. A caller that has
 * validated Unicode text can construct the eventual text value with
 * {@code new XiniValue.Text(literal.text(), XiniType.STRING, literal.text())}; that constructor throws
 * {@link IllegalArgumentException} for an unpaired surrogate.
 *
 * <p>Instances are immutable and thread-safe. Findings preserve deterministic discovery order. The description omits
 * classified text, values and finding words so it is safe for a result that may belong to a secret key.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LiteralClassifier
 */
@ApiStatus.Experimental
public final class ClassifiedLiteral {

    /**
     * Exact supplied text.
     */
    @NotNull
    private final String text;
    /**
     * Typed scalar value, absent for text.
     */
    @Nullable
    private final XiniValue value;
    /**
     * Observed source style.
     */
    @NotNull
    private final LiteralStyle style;
    /**
     * Immutable findings in discovery order.
     */
    @NotNull
    private final List<LiteralFinding> findings;

    /**
     * Stores one completed classification result.
     *
     * @param text exact supplied text
     * @param value typed value, or {@code null} for text
     * @param style observed spelling style
     * @param findings findings in discovery order
     * @throws NullPointerException if {@code text}, {@code style}, {@code findings}, or a finding is {@code null}
     */
    ClassifiedLiteral(@NotNull final String text, @Nullable final XiniValue value,
                      @NotNull final LiteralStyle style, @NotNull final List<LiteralFinding> findings) {
        this.text = Objects.requireNonNull(text, "text");
        this.value = value;
        this.style = Objects.requireNonNull(style, "style");
        this.findings = List.copyOf(Objects.requireNonNull(findings, "findings"));
    }

    /**
     * Returns the classified text exactly as supplied.
     *
     * @return the unnormalized source text
     */
    @NotNull
    public String text() {
        return this.text;
    }

    /**
     * Returns the typed scalar value when one was inferred.
     *
     * @return the typed value, or {@code null} exactly when {@link #isText()} is true
     */
    @Nullable
    public XiniValue value() {
        return this.value;
    }

    /**
     * Returns the inferred value category.
     *
     * @return {@link XiniValueKind#TEXT} when no typed value was inferred, otherwise the value's kind
     */
    @NotNull
    public XiniValueKind kind() {
        return this.value == null ? XiniValueKind.TEXT : this.value.kind();
    }

    /**
     * Reports whether classification fell back to exact text.
     *
     * @return whether {@link #value()} is {@code null}
     */
    public boolean isText() {
        return this.value == null;
    }

    /**
     * Returns observations about the matched grammar and spelling.
     *
     * @return the immutable style
     */
    @NotNull
    public LiteralStyle style() {
        return this.style;
    }

    /**
     * Returns context-free findings in deterministic discovery order.
     *
     * @return an immutable list containing at most one finding from context-free classification
     */
    @NotNull
    public @Unmodifiable List<LiteralFinding> findings() {
        return this.findings;
    }

    /**
     * Compares exact text, value, style and findings.
     *
     * @param other the candidate object
     * @return whether all four result properties are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ClassifiedLiteral literal)) {
            return false;
        }
        return this.text.equals(literal.text) && Objects.equals(this.value, literal.value)
                && this.style.equals(literal.style) && this.findings.equals(literal.findings);
    }

    /**
     * Hashes exact text, value, style and findings.
     *
     * @return a deterministic structural hash
     */
    @Override
    public int hashCode() {
        int hash = this.text.hashCode();
        hash = 31 * hash + Objects.hashCode(this.value);
        hash = 31 * hash + this.style.hashCode();
        return 31 * hash + this.findings.hashCode();
    }

    /**
     * Returns a bounded summary that omits source text, typed value and finding words.
     *
     * @return kind, form and finding count
     */
    @NotNull
    @Override
    public String toString() {
        return "ClassifiedLiteral[kind=" + this.kind() + ", form=" + this.style.form()
                + ", findings=" + this.findings.size() + "]";
    }
}
