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

package de.splatgames.aether.xini.syntax;

import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.parse.ParseOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/**
 * Verifies bounded immutable syntax limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxLimitsTest {

    @Test
    @DisplayName("defaults expose the specified limits")
    void defaultsExposeSpecifiedLimits() {
        final SyntaxLimits limits = SyntaxLimits.defaults();
        assertAll(
                () -> assertThat(limits.maxTokens()).isEqualTo(1_000_000),
                () -> assertThat(limits.maxModeDepth()).isEqualTo(256),
                () -> assertThat(limits.maxNesting()).isEqualTo(128),
                () -> assertThat(limits.maxParserFuel()).isEqualTo(1_000_000),
                () -> assertThat(limits.maxRepeatedErrors()).isEqualTo(50),
                () -> assertThat(limits.maxConditionalNesting()).isEqualTo(64),
                () -> assertThat(limits.maxConditionNesting()).isEqualTo(64),
                () -> assertThat(limits.maxPathDepth()).isEqualTo(32));
    }

    @Test
    @DisplayName("strict limits expose the specified smaller preset")
    void strictLimitsExposeSpecifiedPreset() {
        final SyntaxLimits limits = SyntaxLimits.strict();
        assertAll(
                () -> assertThat(limits.maxTokens()).isEqualTo(100_000),
                () -> assertThat(limits.maxModeDepth()).isEqualTo(32),
                () -> assertThat(limits.maxNesting()).isEqualTo(32),
                () -> assertThat(limits.maxParserFuel()).isEqualTo(100_000),
                () -> assertThat(limits.maxRepeatedErrors()).isEqualTo(10),
                () -> assertThat(limits.maxConditionalNesting()).isEqualTo(8),
                () -> assertThat(limits.maxConditionNesting()).isEqualTo(16),
                () -> assertThat(limits.maxPathDepth()).isEqualTo(8));
    }

    @Test
    @DisplayName("each copy changes only its selected field")
    void eachCopyChangesOnlySelectedField() {
        final SyntaxLimits defaults = SyntaxLimits.defaults();
        assertAll(
                () -> assertThat(values(defaults.withMaxTokens(7)))
                        .containsExactly(7, 256, 128, 1_000_000, 50, 64, 64, 32),
                () -> assertThat(values(defaults.withMaxModeDepth(7)))
                        .containsExactly(1_000_000, 7, 128, 1_000_000, 50, 64, 64, 32),
                () -> assertThat(values(defaults.withMaxNesting(7)))
                        .containsExactly(1_000_000, 256, 7, 1_000_000, 50, 64, 64, 32),
                () -> assertThat(values(defaults.withMaxParserFuel(17)))
                        .containsExactly(1_000_000, 256, 128, 17, 50, 64, 64, 32),
                () -> assertThat(values(defaults.withMaxRepeatedErrors(7)))
                        .containsExactly(1_000_000, 256, 128, 1_000_000, 7, 64, 64, 32),
                () -> assertThat(values(defaults.withMaxConditionalNesting(7)))
                        .containsExactly(1_000_000, 256, 128, 1_000_000, 50, 7, 64, 32),
                () -> assertThat(values(defaults.withMaxConditionNesting(7)))
                        .containsExactly(1_000_000, 256, 128, 1_000_000, 50, 64, 7, 32),
                () -> assertThat(values(defaults.withMaxPathDepth(7)))
                        .containsExactly(1_000_000, 256, 128, 1_000_000, 50, 64, 64, 7),
                () -> assertThat(SyntaxLimits.defaults()).isSameAs(defaults),
                () -> assertThat(values(defaults))
                        .containsExactly(1_000_000, 256, 128, 1_000_000, 50, 64, 64, 32));
    }

    @Test
    @DisplayName("a non-default conditional nesting limit reaches the parser")
    void conditionalNestingLimitTakesEffect() {
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxConditionalNesting(1);
        final XiniParse parse = XiniLanguage.xini(XiniParseOptions.defaults().withLimits(limits))
                .parse(ParserSupport.unit("#if A\n#if B\n#endif\n#endif\n"));

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI1713@6..9");
    }

    @Test
    @DisplayName("both inclusive ends of every range are accepted")
    void acceptsBothEndsOfEveryRange() {
        final SyntaxLimits limits = SyntaxLimits.defaults();
        assertAll(
                () -> assertThat(limits.withMaxTokens(1).maxTokens()).isEqualTo(1),
                () -> assertThat(limits.withMaxTokens(2_147_483_000).maxTokens()).isEqualTo(2_147_483_000),
                () -> assertThat(limits.withMaxModeDepth(1).maxModeDepth()).isEqualTo(1),
                () -> assertThat(limits.withMaxModeDepth(65_536).maxModeDepth()).isEqualTo(65_536),
                () -> assertThat(limits.withMaxNesting(1).maxNesting()).isEqualTo(1),
                () -> assertThat(limits.withMaxNesting(512).maxNesting()).isEqualTo(512),
                () -> assertThat(limits.withMaxParserFuel(16).maxParserFuel()).isEqualTo(16),
                () -> assertThat(limits.withMaxParserFuel(Integer.MAX_VALUE).maxParserFuel())
                        .isEqualTo(Integer.MAX_VALUE),
                () -> assertThat(limits.withMaxRepeatedErrors(2).maxRepeatedErrors()).isEqualTo(2),
                () -> assertThat(limits.withMaxRepeatedErrors(10_000).maxRepeatedErrors()).isEqualTo(10_000),
                () -> assertThat(limits.withMaxConditionalNesting(1).maxConditionalNesting()).isEqualTo(1),
                () -> assertThat(limits.withMaxConditionalNesting(512).maxConditionalNesting()).isEqualTo(512),
                () -> assertThat(limits.withMaxConditionNesting(1).maxConditionNesting()).isEqualTo(1),
                () -> assertThat(limits.withMaxConditionNesting(512).maxConditionNesting()).isEqualTo(512),
                () -> assertThat(limits.withMaxPathDepth(1).maxPathDepth()).isEqualTo(1),
                () -> assertThat(limits.withMaxPathDepth(1_024).maxPathDepth()).isEqualTo(1_024));
    }

    @Test
    @DisplayName("every value outside each range is rejected with the stable message")
    void rejectsValuesOutsideEveryRange() {
        final SyntaxLimits limits = SyntaxLimits.defaults();
        assertAll(
                () -> assertThatThrownBy(() -> limits.withMaxTokens(0))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxTokens must be in [1, 2147483000]: 0"),
                () -> assertThatThrownBy(() -> limits.withMaxTokens(-1))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxTokens must be in [1, 2147483000]: -1"),
                () -> assertThatThrownBy(() -> limits.withMaxTokens(Integer.MIN_VALUE))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxTokens must be in [1, 2147483000]: -2147483648"),
                () -> assertThatThrownBy(() -> limits.withMaxTokens(2_147_483_001))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxTokens must be in [1, 2147483000]: 2147483001"),
                () -> assertThatThrownBy(() -> limits.withMaxModeDepth(0))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxModeDepth must be in [1, 65536]: 0"),
                () -> assertThatThrownBy(() -> limits.withMaxModeDepth(-1))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxModeDepth must be in [1, 65536]: -1"),
                () -> assertThatThrownBy(() -> limits.withMaxModeDepth(Integer.MIN_VALUE))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxModeDepth must be in [1, 65536]: -2147483648"),
                () -> assertThatThrownBy(() -> limits.withMaxModeDepth(65_537))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxModeDepth must be in [1, 65536]: 65537"),
                () -> assertThatThrownBy(() -> limits.withMaxNesting(0))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxNesting must be in [1, 512]: 0"),
                () -> assertThatThrownBy(() -> limits.withMaxNesting(-1))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxNesting must be in [1, 512]: -1"),
                () -> assertThatThrownBy(() -> limits.withMaxNesting(Integer.MIN_VALUE))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxNesting must be in [1, 512]: -2147483648"),
                () -> assertThatThrownBy(() -> limits.withMaxNesting(513))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxNesting must be in [1, 512]: 513"),
                () -> assertThatThrownBy(() -> limits.withMaxParserFuel(15))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxParserFuel must be in [16, 2147483647]: 15"),
                () -> assertThatThrownBy(() -> limits.withMaxParserFuel(-1))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxParserFuel must be in [16, 2147483647]: -1"),
                () -> assertThatThrownBy(() -> limits.withMaxParserFuel(Integer.MIN_VALUE))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxParserFuel must be in [16, 2147483647]: -2147483648"),
                () -> assertThatThrownBy(() -> limits.withMaxRepeatedErrors(1))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxRepeatedErrors must be in [2, 10000]: 1"),
                () -> assertThatThrownBy(() -> limits.withMaxRepeatedErrors(-1))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxRepeatedErrors must be in [2, 10000]: -1"),
                () -> assertThatThrownBy(() -> limits.withMaxRepeatedErrors(Integer.MIN_VALUE))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxRepeatedErrors must be in [2, 10000]: -2147483648"),
                () -> assertThatThrownBy(() -> limits.withMaxRepeatedErrors(10_001))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxRepeatedErrors must be in [2, 10000]: 10001"),
                () -> assertThatThrownBy(() -> limits.withMaxConditionalNesting(0))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxConditionalNesting must be in [1, 512]: 0"),
                () -> assertThatThrownBy(() -> limits.withMaxConditionalNesting(-1))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxConditionalNesting must be in [1, 512]: -1"),
                () -> assertThatThrownBy(() -> limits.withMaxConditionalNesting(Integer.MIN_VALUE))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxConditionalNesting must be in [1, 512]: -2147483648"),
                () -> assertThatThrownBy(() -> limits.withMaxConditionalNesting(513))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxConditionalNesting must be in [1, 512]: 513"),
                () -> assertThatThrownBy(() -> limits.withMaxConditionNesting(0))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxConditionNesting must be in [1, 512]: 0"),
                () -> assertThatThrownBy(() -> limits.withMaxConditionNesting(-1))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxConditionNesting must be in [1, 512]: -1"),
                () -> assertThatThrownBy(() -> limits.withMaxConditionNesting(Integer.MIN_VALUE))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxConditionNesting must be in [1, 512]: -2147483648"),
                () -> assertThatThrownBy(() -> limits.withMaxConditionNesting(513))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxConditionNesting must be in [1, 512]: 513"),
                () -> assertThatThrownBy(() -> limits.withMaxPathDepth(0))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxPathDepth must be in [1, 1024]: 0"),
                () -> assertThatThrownBy(() -> limits.withMaxPathDepth(-1))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxPathDepth must be in [1, 1024]: -1"),
                () -> assertThatThrownBy(() -> limits.withMaxPathDepth(Integer.MIN_VALUE))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxPathDepth must be in [1, 1024]: -2147483648"),
                () -> assertThatThrownBy(() -> limits.withMaxPathDepth(1_025))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxPathDepth must be in [1, 1024]: 1025"));
    }

    @Test
    @DisplayName("framework options accept every corresponding syntax boundary")
    void rangesMatchFrameworkOptions() {
        assertAll(
                () -> assertThat(SyntaxLimits.MAX_TOKENS_CEILING).isEqualTo(LexOptions.MAX_TOKENS_LIMIT),
                () -> assertThat(SyntaxLimits.MAX_MODE_DEPTH_CEILING).isEqualTo(LexOptions.MAX_MODE_DEPTH_LIMIT),
                () -> assertThat(SyntaxLimits.MIN_PARSER_FUEL).isEqualTo(ParseOptions.MIN_FUEL),
                () -> assertThat(SyntaxLimits.MIN_REPEATED_ERRORS)
                        .isEqualTo(ParseOptions.MIN_REPEATED_ERROR_THRESHOLD),
                () -> assertThat(SyntaxLimits.MAX_REPEATED_ERRORS_CEILING)
                        .isEqualTo(ParseOptions.MAX_REPEATED_ERROR_THRESHOLD),
                () -> assertThat(SyntaxLimits.MAX_NESTING_CEILING)
                        .isLessThanOrEqualTo(ParseOptions.MAX_MAX_NESTING));
        final SyntaxLimits lower = SyntaxLimits.defaults()
                .withMaxTokens(1).withMaxModeDepth(1).withMaxNesting(1)
                .withMaxParserFuel(16).withMaxRepeatedErrors(2);
        final SyntaxLimits upper = SyntaxLimits.defaults()
                .withMaxTokens(2_147_483_000).withMaxModeDepth(65_536).withMaxNesting(512)
                .withMaxParserFuel(Integer.MAX_VALUE).withMaxRepeatedErrors(10_000);
        for (final SyntaxLimits limits : List.of(SyntaxLimits.defaults(), SyntaxLimits.strict(), lower, upper)) {
            assertDoesNotThrow(() -> LexOptions.defaults()
                    .withMaxTokens(limits.maxTokens())
                    .withMaxModeDepth(limits.maxModeDepth()));
            assertDoesNotThrow(() -> ParseOptions.defaults()
                    .withFuel(limits.maxParserFuel())
                    .withMaxNesting(limits.maxNesting())
                    .withRepeatedErrorThreshold(limits.maxRepeatedErrors()));
        }
    }

    @Test
    @DisplayName("equality and hashing use all eight fields")
    void equalityAndHashingUseAllFields() {
        final SyntaxLimits defaults = SyntaxLimits.defaults();
        final SyntaxLimits equal = SyntaxLimits.defaults().withMaxTokens(1_000_000);
        final SyntaxLimits first = defaults.withMaxConditionalNesting(8).withMaxConditionNesting(16);
        final SyntaxLimits second = defaults.withMaxConditionalNesting(16).withMaxConditionNesting(8);
        assertAll(
                () -> assertThat(equal).isEqualTo(defaults).hasSameHashCodeAs(defaults),
                () -> assertThat(defaults).isNotEqualTo(null).isNotEqualTo("limits"),
                () -> assertThat(defaults.withMaxTokens(999_999)).isNotEqualTo(defaults),
                () -> assertThat(defaults.withMaxModeDepth(255)).isNotEqualTo(defaults),
                () -> assertThat(defaults.withMaxNesting(127)).isNotEqualTo(defaults),
                () -> assertThat(defaults.withMaxParserFuel(999_999)).isNotEqualTo(defaults),
                () -> assertThat(defaults.withMaxRepeatedErrors(49)).isNotEqualTo(defaults),
                () -> assertThat(defaults.withMaxConditionalNesting(63)).isNotEqualTo(defaults),
                () -> assertThat(defaults.withMaxConditionNesting(63)).isNotEqualTo(defaults),
                () -> assertThat(defaults.withMaxPathDepth(31)).isNotEqualTo(defaults),
                () -> assertThat(defaults.withMaxTokens(999_999).hashCode()).isNotEqualTo(defaults.hashCode()),
                () -> assertThat(defaults.withMaxModeDepth(255).hashCode()).isNotEqualTo(defaults.hashCode()),
                () -> assertThat(defaults.withMaxNesting(127).hashCode()).isNotEqualTo(defaults.hashCode()),
                () -> assertThat(defaults.withMaxParserFuel(999_999).hashCode()).isNotEqualTo(defaults.hashCode()),
                () -> assertThat(defaults.withMaxRepeatedErrors(49).hashCode()).isNotEqualTo(defaults.hashCode()),
                () -> assertThat(defaults.withMaxConditionalNesting(63).hashCode())
                        .isNotEqualTo(defaults.hashCode()),
                () -> assertThat(defaults.withMaxConditionNesting(63).hashCode()).isNotEqualTo(defaults.hashCode()),
                () -> assertThat(defaults.withMaxPathDepth(31).hashCode()).isNotEqualTo(defaults.hashCode()),
                () -> assertThat(first.hashCode()).isNotEqualTo(second.hashCode()));
    }

    @Test
    @DisplayName("the default value has a literal bounded summary")
    void toStringIsLiteral() {
        assertThat(SyntaxLimits.defaults()).hasToString("SyntaxLimits[maxTokens=1000000, maxModeDepth=256, "
                + "maxNesting=128, maxParserFuel=1000000, maxRepeatedErrors=50, maxConditionalNesting=64, "
                + "maxConditionNesting=64, maxPathDepth=32]");
    }

    /**
     * Extracts all fields in declaration order so copy tests can use literal expectations.
     *
     * @param limits value to inspect
     * @return all eight field values
     */
    @NotNull
    private static int[] values(@NotNull final SyntaxLimits limits) {
        return new int[]{
                limits.maxTokens(), limits.maxModeDepth(), limits.maxNesting(), limits.maxParserFuel(),
                limits.maxRepeatedErrors(), limits.maxConditionalNesting(), limits.maxConditionNesting(),
                limits.maxPathDepth()
        };
    }
}
