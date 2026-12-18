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

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.ClassifiedLiteral;
import de.splatgames.aether.xini.model.value.Conformance;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.LiteralFinding;
import de.splatgames.aether.xini.model.value.UnitLiterals;
import de.splatgames.aether.xini.model.value.ValueInference;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;

import java.math.BigInteger;
import java.util.List;

/**
 * Supplies compiled regions embedded in the literal-classification API documentation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LiteralExamples {

    /**
     * Prevents construction of the examples holder.
     */
    private LiteralExamples() {
    }

    /**
     * Demonstrates complete literal classification and style inspection.
     *
     * @return kind, type, Java value and radix
     * @throws IllegalStateException if the classified literal has no value
     */
    @NotNull
    public static List<Object> classifyLiteral() {
        // @formatter:off
        // @start region="classifyLiteral"
        final ClassifiedLiteral literal = LiteralClassifier.classify("0xFF_FF");
        final XiniValue value = literal.value();
        if (value == null) {
            throw new IllegalStateException("text");
        }
        return List.of(literal.kind(), value.type().name(), value.toJava(), literal.style().radix());
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates inspection of a context-free finding.
     *
     * @return text status, kind, subject and suggested spelling
     */
    @NotNull
    public static List<Object> classifyFindings() {
        // @formatter:off
        // @start region="classifyFindings"
        final ClassifiedLiteral literal = LiteralClassifier.classify("10mb");
        final LiteralFinding finding = literal.findings().getFirst();
        return List.of(literal.isText(), finding.kind(), finding.subject(), finding.detail());
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates conforming inferred literals to declared numeric types.
     *
     * @return conformed decimal value and rejected fixed-literal outcome
     */
    @NotNull
    public static List<Object> conformValue() {
        // @formatter:off
        // @start region="conformValue"
        final Conformance conformed = LiteralClassifier.conform(
                ValueInference.inferBare("19.90", 0).value(), XiniType.DECIMAL);
        final Conformance rejected = LiteralClassifier.conform(
                ValueInference.inferBare("5L", 0).value(), XiniType.INT);
        return List.of(conformed.value().toJava(), rejected.outcome());
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates classifying stored INI text at typed-access time.
     *
     * @return kinds of bare and quoted stored values
     */
    @NotNull
    public static List<Object> accessIniValue() {
        // @formatter:off
        // @start region="accessIniValue"
        final XiniValue bare = new XiniValue.Text("8080", XiniType.STRING, "8080");
        final XiniValue quoted = new XiniValue.Text("8080", XiniType.STRING, "\"8080\"");
        return List.of(LiteralClassifier.accessValue(bare).kind(), LiteralClassifier.accessValue(quoted).kind());
        // @end
        // @formatter:on
    }

    /**
     * Demonstrates exact duration evaluation and canonical printing.
     *
     * @return outcome, nanosecond count and canonical literal
     * @throws IllegalStateException if duration evaluation produces no count
     */
    @NotNull
    public static List<Object> unitLiterals() {
        // @formatter:off
        // @start region="unitLiterals"
        final UnitLiterals.Evaluation evaluation = UnitLiterals.DURATION.evaluate("1h30min");
        final BigInteger count = evaluation.count();
        if (count == null) {
            throw new IllegalStateException(evaluation.outcome().name());
        }
        return List.of(evaluation.outcome(), count, UnitLiterals.DURATION.print(count));
        // @end
        // @formatter:on
    }
}
