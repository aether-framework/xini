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

package de.splatgames.aether.xini.store.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.value.InferredValue;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.LiteralStyle;
import de.splatgames.aether.xini.model.value.ValueInference;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.value.PlainValueView;
import de.splatgames.aether.xini.syntax.view.value.ValueView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Objects;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reparses seeded respellings through an independent inference oracle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiteralRespellerPropertyTest {

    /**
     * Seed printed by a failing generated case.
     */
    private static final long SEED = 0x4c_49_54_45_52_41_4cL;

    /**
     * Runs 500 deterministic old-form and target-value combinations.
     */
    @Test
    void respelledLiteralReadsBack() {
        final SplittableRandom random = new SplittableRandom(SEED);
        for (int sample = 0; sample < 500; sample++) {
            try {
                runCase(random, sample);
            } catch (final AssertionError error) {
                throw new AssertionError("seed=" + SEED + ", sample=" + sample, error);
            }
        }
    }

    /**
     * Generates, respells and independently reads one literal.
     *
     * @param random deterministic source
     * @param sample sample number
     */
    private static void runCase(@NotNull final SplittableRandom random, final int sample) {
        final int kind = sample % 5;
        final XiniLanguage language = sample % 11 == 0 ? XiniLanguage.ini() : XiniLanguage.xini();
        final XiniValue desired;
        final String old;
        if (language.level() == de.splatgames.aether.xini.syntax.XiniLevel.INI) {
            final String[] texts = {"5", "true", "10min", "plain", "leading ", ""};
            desired = XiniValue.of(texts[(sample / 5) % texts.length]);
            old = "old";
        } else if (kind == 0) {
            desired = XiniValue.of(random.nextInt(-1_000_000, 1_000_001));
            final String[] forms = {"0x00ff", "0XFF", "0b0011", "1_000_000", "+17", "1_00_00"};
            old = forms[(sample / 5) % forms.length];
        } else if (kind == 1) {
            desired = XiniValue.of(random.nextLong(-5_000_000_000L, 5_000_000_001L));
            final String[] forms = {"3", "5L", "5l", "0x1f"};
            old = forms[(sample / 5) % forms.length];
        } else if (kind == 2) {
            desired = XiniValue.of(random.nextDouble(-1.0e8, 1.0e8));
            final String[] forms = {"1.5", "1e3", "1E3", "1_000.5", "1.0d"};
            old = forms[(sample / 5) % forms.length];
        } else if (kind == 3) {
            desired = XiniValue.of(randomText(random,
                    language.level() == de.splatgames.aether.xini.syntax.XiniLevel.XINI));
            final String[] forms = {"old", "\"old\"", "'old'", "\"\"\"\n  old\n  \"\"\"",
                    "'''\n  old\n  '''", "[1, 2]", "{a = 1}", "${x + 1}"};
            old = forms[(sample / 5) % forms.length];
        } else {
            desired = XiniValue.of(Duration.ofSeconds(random.nextLong(0, 360_001)));
            final String[] forms = {"10min", "1h30min", "5s", "old"};
            old = forms[(sample / 5) % forms.length];
        }
        final Spelling spelling = LiteralRespeller.respell(old, desired, language);
        assertThat(spelling.isRepresentable()).as("representable").isTrue();
        final XiniValue actual = infer(spelling, language);
        assertContent(desired, actual);
        if (language.level() == de.splatgames.aether.xini.syntax.XiniLevel.XINI
                && desired instanceof XiniValue.Int && spelling.style() == SpellingStyle.KEPT) {
            final LiteralStyle before = LiteralClassifier.classify(old).style();
            final LiteralStyle after = LiteralClassifier.classify(spelling.text()).style();
            assertThat(after.radix()).isEqualTo(before.radix());
            if (before.suffix() == LiteralStyle.NO_SUFFIX) {
                assertThat(after.suffix()).isIn(LiteralStyle.NO_SUFFIX, 'L');
            } else {
                assertThat(after.suffix()).isEqualTo(before.suffix());
            }
            if (before.radix() == 16 && after.digitCase() != LiteralStyle.LetterCase.NONE) {
                assertThat(after.digitCase()).isEqualTo(before.digitCase());
            }
        }
        if (desired instanceof final XiniValue.Text text && text.value().length() > 8) {
            final String description = spelling.toString();
            for (int index = 0; index <= text.value().length() - 4; index++) {
                assertThat(description).doesNotContain(text.value().substring(index, index + 4));
            }
        }
    }

    /**
     * Generates bounded valid UTF-16 text including escapes and astral characters.
     *
     * @param random deterministic source
     * @param multiline whether line feeds are eligible
     * @return generated text
     */
    @NotNull
    private static String randomText(@NotNull final SplittableRandom random, final boolean multiline) {
        final String[] atoms = multiline
                ? new String[]{"a", "Z", "0", " ", "'", "\"", "\\", "\n", "\t", "\0", "\u202E", "😀"}
                : new String[]{"a", "Z", "0", " ", "'", "\"", "\\", "\t", "😀"};
        final int length = random.nextInt(24);
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < length; index++) {
            result.append(atoms[random.nextInt(atoms.length)]);
        }
        return result.toString();
    }

    /**
     * Parses and infers one checked spelling in an entry context.
     *
     * @param spelling checked spelling
     * @param language selected language level
     * @return inferred value
     */
    @NotNull
    private static XiniValue infer(@NotNull final Spelling spelling, @NotNull final XiniLanguage language) {
        final String literal = Objects.requireNonNull(spelling.text(), "spelling.text");
        final String source = language.level() == de.splatgames.aether.xini.syntax.XiniLevel.INI
                ? "k=" + literal + "\n" : "k = " + literal + "\n";
        final XiniParse parse = language.parse(SourceUnit.standalone(SourceText.of("property.xini", source)));
        assertThat(parse.diagnostics()).isEmpty();
        final EntryView entry = new EntryView(EditSupport.entry(parse.tree(), 0));
        final ValueView optionalView = entry.value();
        if (optionalView == null) {
            assertThat(literal).isEmpty();
            return XiniValue.of("");
        }
        final ValueView view = optionalView;
        if (language.level() == de.splatgames.aether.xini.syntax.XiniLevel.INI
                && view instanceof final PlainValueView plain) {
            final String content = plain.isQuoted() && language.options().profile().lexicalRules().stripQuotes()
                    ? plain.unquotedText() : literal;
            return XiniValue.of(content);
        }
        final InferredValue inferred = ValueInference.infer(view, Cancellation.NONE);
        assertThat(inferred.status()).isEqualTo(InferredValue.Status.VALUE);
        return Objects.requireNonNull(inferred.value(), "inferred.value");
    }

    /**
     * Compares one generated scalar with its inferred carrier and width.
     *
     * @param expected generated value
     * @param actual inferred value
     */
    private static void assertContent(@NotNull final XiniValue expected, @NotNull final XiniValue actual) {
        assertThat(actual.getClass()).isEqualTo(expected.getClass());
        switch (expected) {
            case XiniValue.Int integer -> {
                assertThat(((XiniValue.Int) actual).value()).isEqualTo(integer.value());
                assertThat(actual.type()).isEqualTo(integer.type());
            }
            case XiniValue.Real real -> {
                assertThat(((XiniValue.Real) actual).value()).isEqualTo(real.value());
                assertThat(actual.type()).isEqualTo(real.type());
            }
            case XiniValue.Text text -> assertThat(((XiniValue.Text) actual).value()).isEqualTo(text.value());
            case XiniValue.DurationValue duration ->
                    assertThat(((XiniValue.DurationValue) actual).value()).isEqualTo(duration.value());
            default -> throw new AssertionError("unexpected generated value kind " + expected.kind());
        }
    }
}
