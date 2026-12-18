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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.xini.model.value.ClassifiedLiteral;
import de.splatgames.aether.xini.model.value.Conformance;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.LiteralFinding;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks that the verdict of the checker for {@code let v: T = literal;} is the verdict of the value chapter's
 * conformance for the classified literal and {@code T}.
 *
 * <p>Two thousand pairs of a numeric literal spelling and a numeric type are drawn with a fixed seed. The oracle is
 * written down as a mapping, not computed by the checker's own code path: a conforming literal gives no finding of
 * the literal rules, a value out of range or inexact gives {@code XINI2303}, and a fixed literal of another type or
 * an adaptable literal of another kind gives {@code XINI2301}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiteralAdaptationPropertyTest {
    private static final List<String> TYPES = List.of("u8", "u16", "u32", "u64", "i8", "i16", "int", "long",
            "float", "double");
    private static final List<String> TEXTS = List.of("0", "1", "42", "127", "128", "255", "256", "32767",
            "32768", "65535", "65536", "2147483647", "2147483648", "4294967295", "4294967296",
            "9007199254740993", "9223372036854775807", "9223372036854775808", "18446744073709551615",
            "18446744073709551616", "-1", "-128", "-129", "-32768", "-32769", "-2147483648", "-2147483649",
            "-9223372036854775808", "0x7F", "0xFF", "0x100", "0xFFFFFFFF", "0b1010", "0o777", "1_000_000",
            "16777216", "16777217", "5L", "255L", "-5L", "2F", "0.5", "1.0", "3.14", "1e3", "1e40", "1e-3",
            "0.1", "-0.5", "-1e3", "0.1D", "1.5F", "123456789.0");

    @Test
    @DisplayName("two thousand drawn pairs get the verdict of the value chapter's conformance")
    void matchesConformance() {
        final Random random = new Random(20_260_315L);
        final List<List<String>> perType = new ArrayList<>();
        for (int index = 0; index < TYPES.size(); index++) {
            perType.add(new ArrayList<>());
        }
        for (int draw = 0; draw < 2_000; draw++) {
            perType.get(random.nextInt(TYPES.size())).add(TEXTS.get(random.nextInt(TEXTS.size())));
        }
        int checked = 0;
        for (int index = 0; index < TYPES.size(); index++) {
            checked += this.verify(TYPES.get(index), perType.get(index));
        }

        assertThat(checked).isEqualTo(2_000);
    }

    private int verify(@NotNull final String type, @NotNull final List<String> texts) {
        final StringBuilder body = new StringBuilder();
        for (int index = 0; index < texts.size(); index++) {
            body.append("let v").append(index).append(": ").append(type).append(" = ").append(texts.get(index))
                    .append(";\n");
        }
        body.append("0");
        final CheckSupport.Outcome outcome = CheckSupport.body("", "int", body.toString());
        final CheckType target = CheckType.builtIn(type);
        for (int index = 0; index < texts.size(); index++) {
            final int line = 7 + index;
            final List<String> found = outcome.diagnostics().stream()
                    .filter(item -> item.line() == line && item.code().startsWith("XINI230"))
                    .map(CheckSupport.Reported::code).toList();
            assertThat(found).as(type + " = " + texts.get(index)).isEqualTo(expected(texts.get(index), target));
        }
        return texts.size();
    }

    @NotNull
    private static List<String> expected(@NotNull final String text, @NotNull final CheckType target) {
        final ClassifiedLiteral classified = LiteralClassifier.classify(text);
        final XiniValue value = classified.value();
        if (value == null) {
            assertThat(classified.findings()).as(text).extracting(LiteralFinding::kind)
                    .containsExactly(LiteralFinding.Kind.NUMBER_OUT_OF_RANGE);
            return List.of("XINI2303");
        }
        if (!value.isAdaptable()) {
            return value.type().equals(target.atom()) ? List.of() : List.of("XINI2301");
        }
        final Conformance conformance = LiteralClassifier.conform(value, target.atom());
        return switch (conformance.outcome()) {
            case CONFORMS -> List.of();
            case OUT_OF_RANGE, NOT_EXACT -> List.of("XINI2303");
            default -> List.of("XINI2301");
        };
    }
}
