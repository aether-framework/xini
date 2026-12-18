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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.DeclarationChain;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import de.splatgames.aether.xini.syntax.view.value.ComputedValueView;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.item.ScriptBodyView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes quantity printing, context-free classification, declarations, and script token boundaries.
 *
 * <p>The script parser represents a leading sign as its own token. The script lexer must nevertheless retain every
 * unsigned amount-and-unit sequence that {@link UnitLiteralShape} accepts as one literal token.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnitLiteralFuzzTest {

    /**
     * Maximum bytes consumed by one fuzz invocation.
     */
    private static final int MAX_INPUT_BYTES = 4_096;
    /**
     * Maximum generated declaration-body characters.
     */
    private static final int MAX_BODY_CHARS = 256;
    /**
     * Unit-looking scalar alphabet; its position is stable input data.
     */
    @NotNull
    private static final String LEXEME_ALPHABET = "0123456789tsechp._-+T";
    /**
     * Further characters of a unit-looking scalar that only stand for themselves.
     */
    @NotNull
    private static final String LEXEME_SUFFIXES = "Fd";
    /**
     * Declaration-body alphabet; its position is stable input data.
     */
    @NotNull
    private static final String BODY_ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789 =,._-";
    /**
     * Primitive integer types from which legal generated quantities are built.
     */
    @NotNull
    private static final List<XiniType> BASE_TYPES = List.of(
            XiniType.sized(8, true), XiniType.sized(16, true), XiniType.sized(32, true),
            XiniType.sized(64, true), XiniType.sized(8, false), XiniType.sized(16, false),
            XiniType.sized(32, false), XiniType.sized(64, false), XiniType.INT, XiniType.LONG);
    /**
     * Root directory of committed replay inputs.
     */
    @NotNull
    private static final Path INPUTS = Path.of(
            "src/test/resources/de/splatgames/aether/xini/model/value/UnitLiteralFuzzTestInputs");

    @Test
    @DisplayName("committed unit-literal fuzz seeds reach all named source shapes")
    void committedSeedsReachTheirNamedShapes() throws IOException {
        final QuantityCase signed = quantityCase(seed("printedCountRoundTrips", "signed-one-unit"));
        final QuantityCase unsigned = quantityCase(seed("printedCountRoundTrips", "unsigned-six-units"));
        final QuantityCase wide = quantityCase(seed("printedCountRoundTrips", "wide-three-units"));
        final String plain = lexeme(seed("untypedKindIsUnchanged", "plain"));
        final String compound = lexeme(seed("untypedKindIsUnchanged", "compound"));
        final String odd = lexeme(seed("untypedKindIsUnchanged", "odd"));
        final BodyInput valid = bodyInput(seed("declarationBodiesEndAsTypeOrDiagnostics", "valid"));
        final BodyInput compoundBody = bodyInput(seed(
                "declarationBodiesEndAsTypeOrDiagnostics", "compound"));
        final BodyInput malformed = bodyInput(seed(
                "declarationBodiesEndAsTypeOrDiagnostics", "malformed"));
        final String scalarScript = lexeme(seed("scriptLexerCutsLikeTheSplitter", "scalar"));
        final String compoundScript = lexeme(seed("scriptLexerCutsLikeTheSplitter", "compound"));
        final String negativeScript = lexeme(seed("scriptLexerCutsLikeTheSplitter", "negative"));
        final String scientificScript = lexeme(seed("scriptLexerCutsLikeTheSplitter", "scientific-unit"));
        final String suffixedScript = lexeme(seed("scriptLexerCutsLikeTheSplitter", "suffixed-exponent"));

        assertAll(
                () -> assertThat(signed.type().baseType().name()).isEqualTo("i8"),
                () -> assertThat(signed.type().units()).hasSize(1),
                () -> assertThat(unsigned.type().baseType().name()).isEqualTo("u16"),
                () -> assertThat(unsigned.type().units()).hasSize(6),
                () -> assertThat(wide.type().baseType().name()).isEqualTo("long"),
                () -> assertThat(wide.type().units()).hasSize(3),
                () -> assertThat(plain).isEqualTo("60t"),
                () -> assertThat(compound).isEqualTo("1t20sec"),
                () -> assertThat(odd).isEqualTo("2e8"),
                () -> assertThat(valid.body()).isEqualTo("t = 1"),
                () -> assertThat(valid.lexeme()).isEqualTo("60t"),
                () -> assertThat(compoundBody.body()).isEqualTo("t = 1, sec = 20t"),
                () -> assertThat(compoundBody.lexeme()).isEqualTo("1sec20t"),
                () -> assertThat(malformed.body()).isEqualTo("t = 2"),
                () -> assertThat(malformed.lexeme()).isEqualTo("20t"),
                () -> assertThat(scalarScript).isEqualTo("60t"),
                () -> assertThat(compoundScript).isEqualTo("1t20sec"),
                () -> assertThat(negativeScript).isEqualTo("-1_000t"),
                () -> assertThat(scientificScript).isEqualTo("2e8t"),
                () -> assertThat(suffixedScript).isEqualTo("2e8F"),
                () -> assertThat(UnitLiteralShape.split(scalarScript)).isNotNull(),
                () -> assertThat(UnitLiteralShape.split(compoundScript)).isNotNull(),
                () -> assertThat(UnitLiteralShape.split(negativeScript)).isNotNull());
    }

    @Test
    @DisplayName("generated quantity factors stay inside the chosen base type")
    void boundsGeneratedQuantityFactors() {
        final QuantityCase generated = quantityCase(new byte[]{0, 5, 1, 1, 1, 1, 1});
        final BigInteger maximum = Objects.requireNonNull(generated.type().baseType().maxValue(), "base maximum");

        assertThat(generated.type().units()).allSatisfy(unit ->
                assertThat(unit.factor()).isLessThanOrEqualTo(maximum));
    }

    @FuzzTest
    @Timeout(60)
    void printedCountRoundTrips(@NotNull final FuzzedDataProvider data) {
        final QuantityCase input = quantityCase(data.consumeBytes(MAX_INPUT_BYTES));
        final XiniQuantity quantity = XiniQuantity.of(input.type(), input.count());
        final String text = quantity.text();
        final UnitLiteralShape shape = Objects.requireNonNull(UnitLiteralShape.split(text), "printed shape");
        XiniUnit expected = input.type().units().getFirst();
        if (input.count().signum() != 0) {
            for (final XiniUnit unit : input.type().units()) {
                if (input.count().remainder(unit.factor()).signum() == 0
                        && unit.factor().compareTo(expected.factor()) > 0) {
                    expected = unit;
                }
            }
        }

        final XiniUnit expectedUnit = expected;
        assertAll(
                () -> assertThat(XiniQuantity.parse(input.type(), text)).isEqualTo(quantity),
                () -> assertThat(shape.size()).isEqualTo(1),
                () -> assertThat(quantity.unit()).isEqualTo(expectedUnit));
    }

    @FuzzTest
    @Timeout(60)
    void untypedKindIsUnchanged(@NotNull final FuzzedDataProvider data) {
        final String lexeme = lexeme(data.consumeBytes(MAX_INPUT_BYTES));
        final XiniValue plain = chainValue("#xini 1\nx = " + lexeme + '\n');
        final XiniValue declaredElsewhere = chainValue(
                "#xini 1\nunit Ticks { t = 1, sec = 20t }\nx = " + lexeme + '\n');

        assertAll(
                () -> assertThat(declaredElsewhere.kind()).isEqualTo(plain.kind()),
                () -> assertThat(declaredElsewhere.type()).isEqualTo(plain.type()),
                () -> assertThat(declaredElsewhere.text()).isEqualTo(plain.text()));
    }

    @FuzzTest
    @Timeout(60)
    void declarationBodiesEndAsTypeOrDiagnostics(@NotNull final FuzzedDataProvider data) {
        final BodyInput input = bodyInput(data.consumeBytes(MAX_INPUT_BYTES));
        final Fixture fixture = load("#xini 1\nunit T { " + input.body() + " }\nx: T = "
                + input.lexeme() + '\n');
        final List<Diagnostic> diagnostics = fixture.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, fixture.key(), Accumulator.DIAGNOSTICS);
        final FileKey file = new FileKey(fixture.key(), fixture.key().root());
        final QuantityTypes types = fixture.evaluator().get(XiniModelQueries.QUANTITY_TYPES, file);
        final QuantityDeclaration declaration = types.find("T");
        if (declaration != null && declaration.type() != null) {
            assertThat(declaration.isPoisoned()).isFalse();
        }
        final DeclarationChain chain = fixture.evaluator().get(
                XiniModelQueries.DECLARATION_CHAIN, new KeyRef(fixture.key(), XiniPath.of("x")));
        final Declaration winner = chain.winner();
        if (declaration != null && declaration.type() != null && winner != null && winner.value() != null) {
            if (winner.value() instanceof final XiniValue.Quantity quantity) {
                assertThat(quantity.type()).isEqualTo(declaration.type());
            } else {
                assertThat(diagnostics).isNotEmpty();
            }
        }
        assertThat(diagnostics).allSatisfy(diagnostic -> assertThat(diagnostic.code().id()).startsWith("XINI"));
    }

    @FuzzTest
    @Timeout(60)
    void scriptLexerCutsLikeTheSplitter(@NotNull final FuzzedDataProvider data) {
        final String lexeme = lexeme(data.consumeBytes(MAX_INPUT_BYTES));
        final UnitLiteralShape shape = UnitLiteralShape.split(lexeme);
        if (shape == null) {
            return;
        }
        final boolean exponentShape = isExponentShape(shape);
        final XiniKind expectedKind = exponentShape ? XiniKind.FLOAT_LITERAL : scriptLiteralKind(shape);
        final SourceUnit unit = SourceUnit.standalone(SourceText.of(
                "test.xini", "#xini 1\nx = ${ " + lexeme + " }\n"));
        final var parse = XiniLanguage.xini().parse(unit);
        final FileView file = new FileView(parse.tree().root());
        final ComputedValueView computed = (ComputedValueView) Objects.requireNonNull(
                Objects.requireNonNull(file.rootSection(), "root section").entries().getFirst().value(), "value");
        final ScriptBodyView body = Objects.requireNonNull(computed.body(), "computed body");
        final int signLength = lexeme.startsWith("+") || lexeme.startsWith("-") ? 1 : 0;
        final int unsignedStart = body.syntax().range().start() + signLength;
        final String unsigned = lexeme.substring(signLength);
        final List<SyntaxToken> literal = new ArrayList<>();
        for (final SyntaxToken token : body.syntax().descendantTokens()) {
            if (token.range().start() == unsignedStart && token.range().end() == body.syntax().range().end()
                    && token.kind().equals(expectedKind.kind())) {
                literal.add(token);
            }
        }

        final boolean malformedExponent = exponentShape && !isFloatSuffixShape(shape);
        assertAll(
                () -> assertThat(body.sourceText()).isEqualTo(lexeme),
                () -> assertThat(literal).singleElement().extracting(SyntaxToken::text).isEqualTo(unsigned),
                () -> assertThat(parse.diagnostics().stream().anyMatch(
                        diagnostic -> diagnostic.code().id().equals("XINI2010"))).isEqualTo(malformedExponent));
    }

    @Test
    @DisplayName("a decimal exponent with a unit tail is a malformed float, not a unit literal")
    void exponentWithUnitTailIsMalformedFloat() {
        final UnitLiteralShape shape = Objects.requireNonNull(UnitLiteralShape.split("2e8t"), "shape");
        final var parse = XiniLanguage.xini().parse(SourceUnit.standalone(SourceText.of(
                "test.xini", "#xini 1\nx = ${ 2e8t }\n")));
        final List<SyntaxToken> tokens = new ArrayList<>();
        for (final SyntaxToken token : parse.tree().root().descendantTokens()) {
            if (token.text().equals("2e8t")) {
                tokens.add(token);
            }
        }

        assertAll(
                () -> assertThat(isExponentShape(shape)).isTrue(),
                () -> assertThat(tokens).singleElement()
                        .satisfies(token -> assertThat(token.kind()).isEqualTo(XiniKind.FLOAT_LITERAL.kind())),
                () -> assertThat(parse.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI2010"));
    }

    /**
     * Tests whether a unit shape is a decimal number, an exponent and one letter run, as {@code 2e8t}.
     *
     * @param shape complete amount-and-unit shape
     * @return whether the script lexer reads the shape as an exponent number
     */
    private static boolean isExponentShape(@NotNull final UnitLiteralShape shape) {
        return shape.category() == UnitLiteralShape.Category.OTHER && shape.size() == 2
                && shape.unit(0).equalsIgnoreCase("e") && !shape.hasFraction(1);
    }

    /**
     * Tests whether an exponent shape ends in a floating-point suffix and is therefore a valid float.
     *
     * @param shape exponent shape
     * @return whether the letter run behind the exponent is one of {@code fFdD}
     */
    private static boolean isFloatSuffixShape(@NotNull final UnitLiteralShape shape) {
        return shape.text().matches("[+-]?[0-9][0-9_]*([.][0-9][0-9_]*)?[eE][0-9][0-9_]*[fFdD]");
    }

    /**
     * Returns the script literal token kind corresponding to one complete unit shape.
     *
     * <p>An exponent with a floating-point suffix, as in {@code 2e8F}, has the shape of two units and is a number.
     *
     * @param shape complete amount-and-unit shape
     * @return expected script lexer kind
     */
    @NotNull
    private static XiniKind scriptLiteralKind(@NotNull final UnitLiteralShape shape) {
        return switch (shape.category()) {
            case SUFFIXED_NUMBER -> shape.unit(0).equalsIgnoreCase("L")
                    ? XiniKind.INT_LITERAL : XiniKind.FLOAT_LITERAL;
            case DURATION -> XiniKind.DURATION_LITERAL;
            case SIZE -> XiniKind.SIZE_LITERAL;
            case OTHER -> shape.text().matches("[+-]?[0-9][0-9_]*([.][0-9][0-9_]*)?[eE][0-9][0-9_]*[fFdD]")
                    ? XiniKind.FLOAT_LITERAL : XiniKind.UNIT_LITERAL;
        };
    }

    /**
     * Constructs a legal bounded quantity type and an in-range count from bytes.
     *
     * @param bytes bounded fuzz bytes
     * @return generated case
     */
    @NotNull
    private static QuantityCase quantityCase(@NotNull final byte[] bytes) {
        final int baseSelector = unsigned(bytes, 0) % BASE_TYPES.size();
        final XiniType base = BASE_TYPES.get(baseSelector);
        final int unitCount = 1 + unsigned(bytes, 1) % 6;
        final List<XiniUnit> units = new ArrayList<>(unitCount);
        final BigInteger maximum = Objects.requireNonNull(base.maxValue(), "base maximum");
        BigInteger factor = BigInteger.ONE;
        units.add(XiniUnit.of("ua", factor));
        for (int index = 1; index < unitCount; index++) {
            final BigInteger doubled = factor.multiply(BigInteger.TWO);
            if (doubled.compareTo(maximum) > 0) {
                break;
            }
            final BigInteger tripled = factor.multiply(BigInteger.valueOf(3L));
            final int multiplier = tripled.compareTo(maximum) <= 0 && unsigned(bytes, index + 1) % 2 != 0 ? 3 : 2;
            factor = factor.multiply(BigInteger.valueOf(multiplier));
            units.add(XiniUnit.of("u" + (char) ('a' + index), factor));
        }
        final XiniType type = XiniType.quantity("Q", base, units);
        final byte[] magnitude = new byte[8];
        for (int index = 0; index < magnitude.length; index++) {
            magnitude[index] = (byte) unsigned(bytes, index + 8);
        }
        final BigInteger minimum = Objects.requireNonNull(base.minValue(), "base minimum");
        final BigInteger width = maximum.subtract(minimum).add(BigInteger.ONE);
        final BigInteger count = new BigInteger(1, magnitude).mod(width).add(minimum);
        return new QuantityCase(type, count);
    }

    /**
     * Maps bounded bytes to a non-empty unit-looking lexeme.
     *
     * @param bytes bounded fuzz bytes
     * @return one to twenty-four alphabet characters
     */
    @NotNull
    private static String lexeme(@NotNull final byte[] bytes) {
        final int length = Math.max(1, Math.min(24, bytes.length));
        final StringBuilder result = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            final int value = unsigned(bytes, index);
            final char direct = (char) value;
            result.append((LEXEME_ALPHABET + LEXEME_SUFFIXES).indexOf(direct) >= 0
                    ? direct : LEXEME_ALPHABET.charAt(value % LEXEME_ALPHABET.length()));
        }
        return result.toString();
    }

    /**
     * Splits one fuzz byte sequence into a bounded unit body and scalar lexeme.
     *
     * @param bytes bounded fuzz bytes
     * @return generated body and lexeme
     */
    @NotNull
    private static BodyInput bodyInput(@NotNull final byte[] bytes) {
        int separator = -1;
        for (int index = 0; index < bytes.length; index++) {
            if (bytes[index] == '\n') {
                separator = index;
                break;
            }
        }
        final int bodyEnd = separator < 0 ? Math.min(bytes.length, MAX_BODY_CHARS) : separator;
        final int valueStart = separator < 0 ? bodyEnd : separator + 1;
        final String body = mapped(bytes, 0, Math.min(bodyEnd, MAX_BODY_CHARS), BODY_ALPHABET);
        final int remaining = Math.min(24, Math.max(0, bytes.length - valueStart));
        final byte[] valueBytes = new byte[remaining];
        System.arraycopy(bytes, valueStart, valueBytes, 0, remaining);
        return new BodyInput(body, lexeme(valueBytes));
    }

    /**
     * Maps a byte slice through one positional alphabet while retaining characters already in it.
     *
     * @param bytes source bytes
     * @param start inclusive start
     * @param end exclusive end
     * @param alphabet positional alphabet
     * @return mapped text
     */
    @NotNull
    private static String mapped(@NotNull final byte[] bytes, final int start, final int end,
                                 @NotNull final String alphabet) {
        final StringBuilder result = new StringBuilder(Math.max(0, end - start));
        for (int index = start; index < end; index++) {
            final int value = unsigned(bytes, index);
            final char direct = (char) value;
            result.append(alphabet.indexOf(direct) >= 0
                    ? direct : alphabet.charAt(value % alphabet.length()));
        }
        return result.toString();
    }

    /**
     * Reads one byte as unsigned and returns zero beyond the supplied input.
     *
     * @param bytes source bytes
     * @param index requested index
     * @return unsigned byte or zero
     */
    private static int unsigned(@NotNull final byte[] bytes, final int index) {
        return index < bytes.length ? Byte.toUnsignedInt(bytes[index]) : 0;
    }

    /**
     * Returns the winner value of path {@code x} from one in-memory load.
     *
     * @param source complete source
     * @return non-null winner value
     */
    @NotNull
    private static XiniValue chainValue(@NotNull final String source) {
        final Fixture fixture = load(source);
        final DeclarationChain chain = fixture.evaluator().get(
                XiniModelQueries.DECLARATION_CHAIN, new KeyRef(fixture.key(), XiniPath.of("x")));
        return Objects.requireNonNull(Objects.requireNonNull(chain.winner(), "winner").value(), "winner value");
    }

    /**
     * Builds a bounded UTF-8 in-memory model load.
     *
     * @param source complete source
     * @return load key and query evaluator
     */
    @NotNull
    private static Fixture load(@NotNull final String source) {
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceResolver resolver = XiniResolvers.memory(
                Map.of("test.xini", source.getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("test.xini", null);
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = XiniLoadOptions.of(resources);
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options).build();
        return new Fixture(key, evaluator);
    }

    /**
     * Reads one exact committed seed.
     *
     * @param method fuzz method directory
     * @param name seed file name
     * @return exact bytes
     * @throws IOException if the seed cannot be read
     */
    @NotNull
    private static byte[] seed(@NotNull final String method, @NotNull final String name) throws IOException {
        return Files.readAllBytes(INPUTS.resolve(method).resolve(name));
    }

    /**
     * Holds one generated legal quantity case.
     *
     * @param type generated quantity type
     * @param count in-range base-unit count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record QuantityCase(@NotNull XiniType type, @NotNull BigInteger count) {
    }

    /**
     * Holds one generated quantity declaration body and candidate value.
     *
     * @param body text inside braces
     * @param lexeme candidate scalar text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record BodyInput(@NotNull String body, @NotNull String lexeme) {
    }

    /**
     * Holds one in-memory model query environment.
     *
     * @param key load key
     * @param evaluator query evaluator
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Fixture(@NotNull LoadKey key, @NotNull QueryEvaluator evaluator) {
    }
}
