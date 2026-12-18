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

package de.splatgames.aether.xini.examples.model.value;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.value.DecodedString;
import de.splatgames.aether.xini.model.value.InferredValue;
import de.splatgames.aether.xini.model.value.StringLiterals;
import de.splatgames.aether.xini.model.value.ValueFinding;
import de.splatgames.aether.xini.model.value.ValueInference;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import de.splatgames.aether.xini.syntax.view.value.ValueView;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Supplies compiled regions embedded in the string-decoding and composite-inference API documentation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CompositeExamples {

    /**
     * Prevents construction of the examples holder.
     */
    private CompositeExamples() {
    }

    /**
     * Decodes an ordinary escaped string.
     *
     * @return {@code a}, a tab, then {@code b}
     * @throws NullPointerException if the documented valid token unexpectedly has no decoded value
     */
    @NotNull
    public static String decodeString() {
        // @formatter:off
        // @start region="decodeString"
        final DecodedString decoded = StringLiterals.decode(StringValueView.Form.STRING, "\"a\\tb\"");
        return Objects.requireNonNull(decoded.value(), "decoded.value");
        // @end
        // @formatter:on
    }

    /**
     * Decodes a text block after incidental indentation and line joining.
     *
     * @return the normalized banner with one joined line
     * @throws NullPointerException if the documented valid token unexpectedly has no decoded value
     */
    @NotNull
    public static String decodeTextBlock() {
        // @formatter:off
        // @start region="decodeTextBlock"
        final String source = "\"\"\"\n    Welcome to\n      XINI \\\n    today\n    \"\"\"";
        final DecodedString decoded = StringLiterals.decode(StringValueView.Form.TEXT_BLOCK, source);
        return Objects.requireNonNull(decoded.value(), "decoded.value");
        // @end
        // @formatter:on
    }

    /**
     * Infers one homogeneous list with exact integer adaptation.
     *
     * @return list type name and immutable Java carrier
     * @throws IllegalStateException if the documented valid value is not constructed
     */
    @NotNull
    public static List<Object> inferList() {
        // @formatter:off
        // @start region="inferList"
        final InferredValue inferred = CompositeExamples.infer("ports = [80, 443, 8080L]");
        final XiniValue value = inferred.value();
        if (value == null) {
            throw new IllegalStateException(inferred.status().name());
        }
        return List.of(value.type().name(), value.toJava());
        // @end
        // @formatter:on
    }

    /**
     * Inspects the first finding from a rejected composite.
     *
     * @return status, finding kind and absolute finding range
     */
    @NotNull
    public static List<Object> inferFindings() {
        // @formatter:off
        // @start region="inferFindings"
        final InferredValue inferred = CompositeExamples.infer("tags = [alpha, \"b\"]");
        final ValueFinding finding = inferred.findings().getFirst();
        return List.of(inferred.status(), finding.kind(), finding.start(), finding.end());
        // @end
        // @formatter:on
    }

    /**
     * Parses one root entry and infers its non-empty value.
     *
     * @param line complete one-line XINI entry
     * @return inference result for the entry value
     * @throws NullPointerException if {@code line} is {@code null}
     * @throws IllegalStateException if parsing produces no root entry or value
     */
    @NotNull
    public static InferredValue infer(@NotNull final String line) {
        Objects.requireNonNull(line, "line");
        final XiniParse parse = XiniLanguage.xini().parse(
                SourceUnit.standalone(SourceText.of("example.xini", line + "\n")));
        final FileView file = new FileView(parse.tree().root());
        final SectionView root = file.rootSection();
        if (root == null || root.entries().isEmpty()) {
            throw new IllegalStateException("example has no root entry");
        }
        final EntryView entry = root.entries().getFirst();
        final ValueView value = entry.value();
        if (value == null) {
            throw new IllegalStateException("example entry has no value");
        }
        return ValueInference.infer(value);
    }
}
