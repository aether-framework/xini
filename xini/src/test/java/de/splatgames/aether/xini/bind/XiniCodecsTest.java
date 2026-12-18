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

package de.splatgames.aether.xini.bind;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies scalar, composite, enum, record and mapping codec behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniCodecsTest {

    @Test
    void allScalarConstantsDecodeTheirGetterRows() {
        assertAll(
                () -> assertThat(decode("a", XiniCodecs.STRING)).isEqualTo("a"),
                () -> assertThat(decode("true", XiniCodecs.BOOLEAN)).isEqualTo(true),
                () -> assertThat(decode("8080", XiniCodecs.INT)).isEqualTo(8080),
                () -> assertThat(decode("5L", XiniCodecs.LONG)).isEqualTo(5L),
                () -> assertThat(decode("0.5F", XiniCodecs.FLOAT)).isEqualTo(0.5F),
                () -> assertThat(decode("0.5D", XiniCodecs.DOUBLE)).isEqualTo(0.5D),
                () -> assertThat(decode("8080", XiniCodecs.BIGINT)).isEqualTo(new BigInteger("8080")),
                () -> assertThat(decode("0.10", XiniCodecs.DECIMAL)).isEqualTo(new BigDecimal("0.10")),
                () -> assertThat(decode("30s", XiniCodecs.DURATION)).isEqualTo(Duration.ofSeconds(30)),
                () -> assertThat(decode("10MB", XiniCodecs.SIZE)).isEqualTo(10_000_000L),
                () -> assertThat(decode("2026-10-14", XiniCodecs.DATE))
                        .isEqualTo(LocalDate.of(2026, 10, 14)),
                () -> assertThat(decode("12:30:00", XiniCodecs.TIME)).isEqualTo(LocalTime.of(12, 30)),
                () -> assertThat(decode("2026-10-14T12:30:00", XiniCodecs.DATETIME))
                        .isEqualTo(LocalDateTime.of(2026, 10, 14, 12, 30)),
                () -> assertThat(decode("2026-10-14T12:30:00Z", XiniCodecs.OFFSET_DATETIME))
                        .isEqualTo(OffsetDateTime.parse("2026-10-14T12:30:00Z")),
                () -> assertThat(decode("2026-10-14T12:30:00Z", XiniCodecs.INSTANT))
                        .isEqualTo(Instant.parse("2026-10-14T12:30:00Z")),
                () -> assertThat(decode("'tmp/file'", XiniCodecs.PATH)).isEqualTo(Path.of("tmp/file")),
                () -> assertThat(decode("'https://example.test/a'", XiniCodecs.URI))
                        .isEqualTo(URI.create("https://example.test/a")),
                () -> assertThat(decode("'123e4567-e89b-12d3-a456-426614174000'", XiniCodecs.UUID))
                        .isEqualTo(UUID.fromString("123e4567-e89b-12d3-a456-426614174000")));
    }

    @Test
    void scalarMismatchKeepsTheGetterCode() {
        final XiniBindException failure = assertThrows(
                XiniBindException.class, () -> decode("wrong", XiniCodecs.INT));
        assertThat(failure.diagnostics()).extracting(diagnostic -> diagnostic.code())
                .containsExactly("XINI5001");
    }

    @Test
    void listCodecPreservesOrderAndElementPosition() {
        assertAll(
                () -> assertThat(decode("[1, 2, 3]", XiniCodecs.listOf(XiniCodecs.INT)))
                        .isEqualTo(List.of(1, 2, 3)),
                () -> assertThatThrownBy(() -> decode("[1, 3000000000, 3]", XiniCodecs.listOf(XiniCodecs.INT)))
                        .isInstanceOf(XiniBindException.class)
                        .hasMessageContaining("at `[1]`"),
                () -> assertThat(XiniCodecs.listOf(XiniCodecs.INT).toString())
                        .isEqualTo("XiniCodecs.listOf(XiniCodecs.INT)"));
    }

    @Test
    @DisplayName("names the owning section and read path for composite decoder faults")
    void compositeDecoderFaultsNameTheOwningSectionAndReadPath() {
        final XiniBindException failure = assertThrows(
                XiniBindException.class, () -> decode("['1', '<x>']", XiniCodecs.listOf(XiniCodecs.INT)));
        assertThat(failure.render()).contains("read by decode(\"value\") on section `s`");
    }

    @Test
    void mapCodecReadsMapValuesAndSectionOwnKeysInOrder() {
        final Map<String, Integer> literal = castMap(decode("{b = 2, a = 1}", XiniCodecs.mapOf(XiniCodecs.INT)));
        final XiniConfig config = Xini.parse("""
                #xini 1
                [s.value]
                b = 2
                a = 1
                """);
        final BoxHolder section = config.section("s").bind(BoxHolder.class,
                options(XiniCodecs.mapOf(XiniCodecs.INT)));
        final Map<String, Integer> sectionMap = castMap(section.value().value());
        assertAll(
                () -> assertThat(literal.keySet()).containsExactly("b", "a"),
                () -> assertThat(literal.values()).containsExactly(2, 1),
                () -> assertThat(sectionMap.keySet()).containsExactly("b", "a"),
                () -> assertThat(sectionMap.values()).containsExactly(2, 1),
                () -> assertThat(XiniCodecs.mapOf(XiniCodecs.INT).toString())
                        .isEqualTo("XiniCodecs.mapOf(XiniCodecs.INT)"));
    }

    @Test
    @DisplayName("uses child sections only for direct record map codecs")
    void onlyDirectRecordCodecsReadChildSectionsAsMapEntries() {
        final XiniConfig config = Xini.parse("""
                #xini 1
                [s.value.a]
                enabled = true
                cert = cert.pem
                """);
        final XiniCodec<Map<String, Tls>> direct = XiniCodecs.mapOf(XiniCodecs.recordOf(Tls.class));
        final XiniCodec<Map<String, Tls>> transformed = XiniCodecs.mapOf(
                XiniCodecs.recordOf(Tls.class).map(value -> value, value -> value));
        final Object directResult = config.section("s").bind(BoxHolder.class, options(direct)).value().value();
        final Object transformedResult = config.section("s").bind(BoxHolder.class,
                options(transformed)).value().value();
        assertAll(
                () -> assertThat(directResult).isEqualTo(Map.of("a", new Tls(true, "cert.pem"))),
                () -> assertThat(transformedResult).isEqualTo(Map.of()));
    }

    @Test
    void enumAndRecordFactoriesDecodeExactTypes() {
        final Level level = (Level) decode("HIGH", XiniCodecs.enumOf(Level.class));
        final XiniConfig config = Xini.parse("""
                #xini 1
                [s.value]
                enabled = true
                cert = cert.pem
                """);
        final BoxHolder holder = config.section("s").bind(
                BoxHolder.class, options(XiniCodecs.recordOf(Tls.class)));
        assertAll(
                () -> assertThat(level).isEqualTo(Level.HIGH),
                () -> assertThat(holder.value().value()).isEqualTo(new Tls(true, "cert.pem")),
                () -> assertThat(XiniCodecs.enumOf(Level.class).toString())
                        .isEqualTo("XiniCodecs.enumOf(" + Level.class.getName() + ')'),
                () -> assertThat(XiniCodecs.recordOf(Tls.class).toString())
                        .isEqualTo("XiniCodecs.recordOf(" + Tls.class.getName() + ')'));
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void enumAndRecordFactoriesRejectWrongRawClasses() {
        assertAll(
                () -> assertThatThrownBy(() -> XiniCodecs.enumOf((Class) String.class))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniCodecs.recordOf((Class) String.class))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniCodecs.recordOf(null))
                        .isInstanceOf(NullPointerException.class));
    }

    @Test
    void factoryAndMappedCodecsEnforceNullAndReadOnlyContracts() {
        final XiniCodec<Tls> codec = XiniCodec.of(
                section -> new Tls(section.getBoolean("enabled"), section.getString("cert")),
                (value, out) -> out.set("enabled", value.enabled()).set("cert", value.cert()));
        final XiniCodec<Tls> readOnly = XiniCodec.readOnly(
                section -> new Tls(section.getBoolean("enabled"), section.getString("cert")));
        final XiniCodec<Integer> nullDecode = XiniCodecs.INT.map(value -> null, value -> value);
        final XiniCodec<Integer> nullEncode = XiniCodecs.INT.map(value -> value, value -> null);
        final XiniNode sectionNode = node("""
                #xini 1
                [s.value]
                enabled = true
                cert = cert.pem
                """);
        assertAll(
                () -> assertThat(codec.decode(sectionNode)).isEqualTo(new Tls(true, "cert.pem")),
                () -> assertThatThrownBy(() -> readOnly.encode(new Tls(true, "x"), new RefusingWriter()))
                        .isInstanceOf(UnsupportedOperationException.class)
                        .hasMessage("this codec only decodes"),
                () -> assertThatThrownBy(() -> nullDecode.decode(node("#xini 1\n[s]\nvalue = 1\n")))
                        .isInstanceOf(XiniDecodeException.class)
                        .hasMessage("the conversion returned no value"),
                () -> assertThatThrownBy(() -> nullEncode.encode(1, new RefusingWriter()))
                        .isInstanceOf(NullPointerException.class)
                        .hasMessage("the conversion returned no value"),
                () -> assertThatThrownBy(() -> XiniCodec.of(null, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("reader"),
                () -> assertThatThrownBy(() -> XiniCodec.readOnly(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("reader"));
    }

    @Test
    void builtInsRefuseForeignNodes() {
        assertThatThrownBy(() -> XiniCodecs.STRING.decode(new ForeignNode()))
                .isInstanceOf(XiniDecodeException.class)
                .hasMessage("built-in codecs decode only nodes created by XINI");
    }

    @Test
    void constantsHaveStableNames() {
        assertAll(
                () -> assertThat(XiniCodecs.STRING.toString()).isEqualTo("XiniCodecs.STRING"),
                () -> assertThat(XiniCodecs.BOOLEAN.toString()).isEqualTo("XiniCodecs.BOOLEAN"),
                () -> assertThat(XiniCodecs.INT.toString()).isEqualTo("XiniCodecs.INT"),
                () -> assertThat(XiniCodecs.LONG.toString()).isEqualTo("XiniCodecs.LONG"),
                () -> assertThat(XiniCodecs.FLOAT.toString()).isEqualTo("XiniCodecs.FLOAT"),
                () -> assertThat(XiniCodecs.DOUBLE.toString()).isEqualTo("XiniCodecs.DOUBLE"),
                () -> assertThat(XiniCodecs.BIGINT.toString()).isEqualTo("XiniCodecs.BIGINT"),
                () -> assertThat(XiniCodecs.DECIMAL.toString()).isEqualTo("XiniCodecs.DECIMAL"),
                () -> assertThat(XiniCodecs.DURATION.toString()).isEqualTo("XiniCodecs.DURATION"),
                () -> assertThat(XiniCodecs.SIZE.toString()).isEqualTo("XiniCodecs.SIZE"));
    }

    @NotNull
    private static Object decode(@NotNull final String literal, @NotNull final XiniCodec<?> codec) {
        final XiniConfig config = Xini.parse("#xini 1\n[s]\nvalue = " + literal + '\n');
        return config.section("s").bind(BoxHolder.class, options(codec)).value().value();
    }

    @NotNull
    private static BindOptions options(@NotNull final XiniCodec<?> codec) {
        return BindOptions.defaults().withCodec(Box.class, boxed(codec));
    }

    @NotNull
    @SuppressWarnings("unchecked")
    private static XiniCodec<Box> boxed(@NotNull final XiniCodec<?> codec) {
        return ((XiniCodec<Object>) codec).map(Box::new, Box::value);
    }

    @NotNull
    private static XiniNode node(@NotNull final String source) {
        return (XiniNode) Xini.parse(source).section("s").bind(
                BoxHolder.class, BindOptions.defaults().withCodec(Box.class, new CaptureCodec())).value().value();
    }

    @NotNull
    @SuppressWarnings("unchecked")
    private static Map<String, Integer> castMap(@NotNull final Object value) {
        return (Map<String, Integer>) value;
    }

    /**
     * Erased test carrier for arbitrary codec values.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Box {

        /**
         * Stored value.
         */
        @NotNull
        private final Object value;

        /**
         * Stores one non-null codec value.
         *
         * @param value codec value
         */
        public Box(@NotNull final Object value) {
            this.value = value;
        }

        /**
         * Returns the stored value.
         *
         * @return codec value
         */
        @NotNull
        public Object value() {
            return this.value;
        }
    }

    /**
     * Holds the codec test carrier.
     *
     * @param value carrier
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record BoxHolder(@NotNull Box value) {
    }

    /**
     * Record codec fixture.
     *
     * @param enabled enabled flag
     * @param cert certificate
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Tls(boolean enabled, @NotNull String cert) {
    }

    /**
     * Enum codec fixture.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Level {
        /**
         * Low setting.
         */
        LOW,
        /**
         * High setting.
         */
        HIGH
    }

    /**
     * Captures a stable XINI-created node in the erased test carrier.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CaptureCodec implements XiniCodec<Box> {

        /**
         * Retains the stable captured node.
         *
         * @param node source node
         * @return node box
         */
        @NotNull
        @Override
        public Box decode(@NotNull final XiniNode node) {
            return new Box(node);
        }

        /**
         * Refuses the unused encode direction.
         *
         * @param value node box
         * @param out destination writer
         * @throws UnsupportedOperationException always
         */
        @Override
        public void encode(@NotNull final Box value, @NotNull final XiniNodeWriter out) {
            throw new UnsupportedOperationException();
        }
    }

    /**
     * Public foreign-node implementation used to verify provenance checks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ForeignNode implements XiniNode {

        /**
         * Reports a value.
         *
         * @return always true
         */
        @Override
        public boolean isValue() {
            return true;
        }

        /**
         * Returns a harmless text value.
         *
         * @return text value
         */
        @NotNull
        @Override
        public XiniValue value() {
            return XiniValue.of("foreign");
        }

        /**
         * Returns the same harmless text value.
         *
         * @return text value
         */
        @NotNull
        @Override
        public XiniValue revealedValue() {
            return this.value();
        }

        /**
         * Returns no section.
         *
         * @return never returns
         * @throws UnsupportedOperationException always
         */
        @NotNull
        @Override
        public XiniSection section() {
            throw new UnsupportedOperationException();
        }

        /**
         * Returns the root path.
         *
         * @return root path
         */
        @NotNull
        @Override
        public XiniPath path() {
            return XiniPath.root();
        }
    }

    /**
     * Writer that fails if a mapped encoder reaches it after a null conversion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RefusingWriter implements XiniNodeWriter {

        /**
         * Refuses a value.
         *
         * @param value unexpected value
         * @throws AssertionError always
         */
        @Override
        public void value(@NotNull final Object value) {
            throw new AssertionError("writer reached");
        }

        /**
         * Refuses a key.
         *
         * @param key unexpected key
         * @param value unexpected value
         * @return never returns
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public XiniNodeWriter set(@NotNull final String key, @NotNull final Object value) {
            throw new AssertionError("writer reached");
        }

        /**
         * Refuses a codec key.
         *
         * @param <T> unexpected value type
         * @param key unexpected key
         * @param value unexpected value
         * @param codec unexpected codec
         * @return never returns
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public <T> XiniNodeWriter set(@NotNull final String key, @NotNull final T value,
                                     @NotNull final XiniCodec<T> codec) {
            throw new AssertionError("writer reached");
        }
    }
}
