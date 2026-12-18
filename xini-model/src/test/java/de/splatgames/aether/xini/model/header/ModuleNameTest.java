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

package de.splatgames.aether.xini.model.header;

import de.splatgames.aether.xini.model.support.ProcessorTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the bounded ASCII module-name grammar and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ModuleNameTest {

    @Test
    @DisplayName("valid dotted ASCII names retain identity and part counts")
    void acceptsValidNames() {
        final String retained = "app.base";
        final String sixteen = "abcdefghijklmno.".repeat(15) + "abcdefghijklmno";
        final ModuleName name = ModuleName.of(retained);
        assertAll(
                () -> assertThat(name.text()).isSameAs(retained),
                () -> assertThat(name.partCount()).isEqualTo(2),
                () -> assertThat(ModuleName.check("_")).isNull(),
                () -> assertThat(ModuleName.check("_._")).isNull(),
                () -> assertThat(ModuleName.check("a1.b2")).isNull(),
                () -> assertThat(ModuleName.check("A.B")).isNull(),
                () -> assertThat(ModuleName.check("xinix")).isNull(),
                () -> assertThat(ModuleName.check("xini_core")).isNull(),
                () -> assertThat(ModuleName.check("app.xini")).isNull(),
                () -> assertThat(ModuleName.of(sixteen).partCount()).isEqualTo(16),
                () -> assertThat(sixteen).hasSize(ModuleName.MAX_LENGTH));
    }

    @Test
    @DisplayName("violations follow the complete validation grammar")
    void classifiesViolations() {
        final String seventeen = "a.".repeat(16) + "a";
        assertAll(
                () -> assertThat(ModuleName.check("")).isEqualTo(ModuleName.Violation.EMPTY),
                () -> assertThat(ModuleName.check("a".repeat(256))).isEqualTo(ModuleName.Violation.TOO_LONG),
                () -> assertThat(ModuleName.check("app-base")).isEqualTo(ModuleName.Violation.INVALID_CHARACTER),
                () -> assertThat(ModuleName.check(".a")).isEqualTo(ModuleName.Violation.EMPTY_PART),
                () -> assertThat(ModuleName.check("a.")).isEqualTo(ModuleName.Violation.EMPTY_PART),
                () -> assertThat(ModuleName.check("a..b")).isEqualTo(ModuleName.Violation.EMPTY_PART),
                () -> assertThat(ModuleName.check(".")).isEqualTo(ModuleName.Violation.EMPTY_PART),
                () -> assertThat(ModuleName.check("1a")).isEqualTo(ModuleName.Violation.LEADING_DIGIT),
                () -> assertThat(ModuleName.check("a.1b")).isEqualTo(ModuleName.Violation.LEADING_DIGIT),
                () -> assertThat(ModuleName.check(seventeen)).isEqualTo(ModuleName.Violation.TOO_MANY_PARTS),
                () -> assertThat(ModuleName.check("xini")).isEqualTo(ModuleName.Violation.RESERVED),
                () -> assertThat(ModuleName.check("xini.core")).isEqualTo(ModuleName.Violation.RESERVED),
                () -> assertThat(ModuleName.check("XINI.core")).isEqualTo(ModuleName.Violation.RESERVED),
                () -> assertThat(ModuleName.check("Xini")).isEqualTo(ModuleName.Violation.RESERVED));
    }

    @Test
    @DisplayName("validation order reports the earliest stronger violation")
    void appliesStableValidationOrder() {
        final String seventeenWithHyphen = "a.".repeat(16) + "a-";
        assertAll(
                () -> assertThat(ModuleName.check("1" + "a".repeat(300)))
                        .isEqualTo(ModuleName.Violation.TOO_LONG),
                () -> assertThat(ModuleName.check("a-."))
                        .isEqualTo(ModuleName.Violation.INVALID_CHARACTER),
                () -> assertThat(ModuleName.check(seventeenWithHyphen))
                        .isEqualTo(ModuleName.Violation.INVALID_CHARACTER),
                () -> assertThat(ModuleName.check("xini."))
                        .isEqualTo(ModuleName.Violation.EMPTY_PART),
                () -> assertThat(ModuleName.check("xini.co-re"))
                        .isEqualTo(ModuleName.Violation.INVALID_CHARACTER));
    }

    @Test
    @DisplayName("Unicode lookalikes and normalization candidates stay invalid")
    void rejectsWhatNormalizationWouldAccept() {
        final String loneSurrogate = String.valueOf('\uD800');
        assertAll(
                () -> assertThat(ModuleName.check("Key")).isEqualTo(ModuleName.Violation.INVALID_CHARACTER),
                () -> assertThat(ModuleName.check("ａpp")).isEqualTo(ModuleName.Violation.INVALID_CHARACTER),
                () -> assertThat(ModuleName.check("İpp")).isEqualTo(ModuleName.Violation.INVALID_CHARACTER),
                () -> assertThat(ModuleName.check("ıpp")).isEqualTo(ModuleName.Violation.INVALID_CHARACTER),
                () -> assertThat(ModuleName.check("a٣")).isEqualTo(ModuleName.Violation.INVALID_CHARACTER),
                () -> assertThat(ModuleName.check("äpp")).isEqualTo(ModuleName.Violation.INVALID_CHARACTER),
                () -> assertThat(ModuleName.check("app​")).isEqualTo(ModuleName.Violation.INVALID_CHARACTER),
                () -> assertThat(ModuleName.check(loneSurrogate))
                        .isEqualTo(ModuleName.Violation.INVALID_CHARACTER));
    }

    @Test
    @DisplayName("factory and comparisons reject null and invalid candidates")
    void rejectsInvalidConstructionAndNulls() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ModuleName.of("app-base"))
                        .withMessageNotContaining("app-base")
                        .withMessage("invalid module name: only ASCII letters, digits and `_` are allowed"),
                () -> assertThatNullPointerException().isThrownBy(() -> ModuleName.check(null)).withMessage("text"),
                () -> assertThatNullPointerException().isThrownBy(() -> ModuleName.of(null)).withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ModuleName.of("app").differsOnlyByCase(null)).withMessage("other"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ModuleName.of("app").compareTo(null)).withMessage("other"));
    }

    @Test
    @DisplayName("case-only comparison excludes exact and unrelated names")
    void comparesCaseOnlySpelling() {
        final ModuleName lower = ModuleName.of("app.base");
        final ModuleName upper = ModuleName.of("app.Base");
        assertAll(
                () -> assertThat(lower.differsOnlyByCase(upper)).isTrue(),
                () -> assertThat(lower.differsOnlyByCase(ModuleName.of("app.base"))).isFalse(),
                () -> assertThat(lower.differsOnlyByCase(ModuleName.of("app.bases"))).isFalse(),
                () -> assertThat(lower.compareTo(ModuleName.of("app.base"))).isZero(),
                () -> assertThat(lower.compareTo(upper)).isPositive(),
                () -> assertThat(lower).isEqualTo(ModuleName.of("app.base")),
                () -> assertThat(lower.hashCode()).isEqualTo(ModuleName.of("app.base").hashCode()),
                () -> assertThat(lower.toString()).isEqualTo("app.base"));
    }

    @Test
    @DisplayName("violation reasons are stable diagnostic phrases")
    void exposesStableReasons() {
        assertThat(ModuleName.Violation.values()).extracting(ModuleName.Violation::reason).containsExactly(
                "it is empty",
                "it is longer than 255 characters",
                "only ASCII letters, digits and `_` are allowed",
                "a part is empty",
                "a part starts with a digit",
                "it has more than 16 parts",
                "the namespace `xini` is reserved");
    }

    @Test
    @DisplayName("hashes distribute names with a long shared prefix")
    void hashesApartUnderASharedPrefix() {
        final String prefix = "a".repeat(200);
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(ModuleName.of(prefix + index).hashCode());
        }
        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }

    @Test
    @DisplayName("oversized input is rejected before scanning")
    void longInputIsRejectedByLength() {
        ProcessorTime.within(Duration.ofSeconds(10), () -> {
            final String input = "-".repeat(16_000_000);
            assertThat(ModuleName.check(input)).isEqualTo(ModuleName.Violation.TOO_LONG);
        });
    }
}
