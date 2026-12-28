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

package de.splatgames.aether.xini.internal.bind;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniCodecs;
import de.splatgames.aether.xini.bind.XiniNode;
import de.splatgames.aether.xini.bind.XiniNodeWriter;
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.read.XiniResult;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Pins binding behavior at codec, normalization, mapper, and configuration boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BindRegressionTest {

    @Test
    void doesNotExposeSecretCompositePositionsThroughCodecNodes() {
        final String key = "hunter2user";
        final List<String> summaries = new ArrayList<>();
        final XiniCodec<Integer> observing = new XiniCodec<>() {
            /*
             * Observes a nested node before converting it.
             *
             * @param node source node
             * @return converted integer
             */
            @SuppressWarnings("RequireJavadocPresent")
            @NotNull
            @Override
            public Integer decode(@NotNull final XiniNode node) {
                summaries.add(node.toString());
                return XiniCodecs.INT.decode(node);
            }

            /*
             * Writes the observed integer value.
             *
             * @param value integer value
             * @param out destination writer
             */
            @SuppressWarnings("RequireJavadocPresent")
            @Override
            public void encode(@NotNull final Integer value, @NotNull final XiniNodeWriter out) {
                out.value(value);
            }
        };
        final XiniCodec<IntegerMap> codec = XiniCodecs.mapOf(observing).map(IntegerMap::new, IntegerMap::values);
        final XiniResult<SecretMap> result = Xini.parse("""
                #xini 1
                [s]
                secret creds = {hunter2user = "notanint"}
                """).section("s").tryBind(SecretMap.class,
                BindOptions.defaults().withCodec(IntegerMap.class, codec));
        assertAll(
                () -> assertThat(result.render()).doesNotContain(key),
                () -> assertThat(result.toString()).doesNotContain(key),
                () -> assertThat(summaries).allSatisfy(summary -> assertThat(summary).doesNotContain(key)));
    }

    @Test
    @DisplayName("allows a codec to recover from a rejected nested record")
    void codecCanRecoverFromARejectedNestedRecord() {
        final XiniCodec<Tls> recovering = nodeCodec(node -> {
            try {
                return XiniCodecs.recordOf(Tls.class).decode(node);
            } catch (final XiniBindException failure) {
                return new Tls(false, "fallback");
            }
        });
        final XiniResult<TlsHolder> result = Xini.parse("""
                #xini 1
                [s.tls]
                enabled = "yes"
                """).section("s").tryBind(TlsHolder.class,
                BindOptions.defaults().withCodec(Tls.class, recovering));
        assertAll(
                () -> assertThat(result.valueOrThrow()).isEqualTo(new TlsHolder(new Tls(false, "fallback"))),
                () -> assertThat(result.codes()).isEmpty());
    }

    @Test
    @DisplayName("a string target refuses a list with XINI5001, in binding, findString and the fallback getter")
    void stringTargetRefusesComposites() {
        final XiniSection section = Xini.parse("#xini 1\n[s]\nvalues = [\"a\", \"b\"]\n").section("s");
        assertAll(
                () -> assertThatThrownBy(() -> section.bind(StringHolder.class))
                        .isInstanceOf(XiniBindException.class).hasMessageContaining("XINI5001"),
                () -> assertThatThrownBy(() -> section.findString("values"))
                        .isInstanceOf(XiniTypeException.class).hasMessageContaining("XINI5001"),
                () -> assertThatThrownBy(() -> section.getString("values", "fallback"))
                        .isInstanceOf(XiniTypeException.class).hasMessageContaining("XINI5001"));
    }

    /**
     * Binding target with one string component.
     *
     * @param values the component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record StringHolder(@NotNull String values) {
    }

    @Test
    @DisplayName("reports a binding failure from a retained node")
    void retainedNodeReportsANormalBindingFailureAfterItsBindingReturns() {
        final XiniNode[] retained = {null};
        final XiniCodec<Captured> capture = nodeCodec(node -> {
            retained[0] = node;
            return new Captured();
        });
        Xini.parse("""
                #xini 1
                [s.value]
                enabled = "yes"
                """).section("s").bind(CapturedHolder.class, BindOptions.defaults().withCodec(Captured.class, capture));
        assertThatThrownBy(() -> XiniCodecs.recordOf(Tls.class).decode(retained[0]))
                .isInstanceOf(XiniBindException.class)
                .hasMessageContaining("XINI5001");
    }

    @Test
    @DisplayName("turns a retained-node failure into a local codec rejection")
    void foreignRetainedNodeFailureBecomesALocalCodecRejection() {
        final XiniNode[] retained = {null};
        final XiniCodec<Captured> capture = nodeCodec(node -> {
            retained[0] = node;
            return new Captured();
        });
        Xini.parse("""
                #xini 1
                [s.value]
                enabled = "yes"
                """).section("s").bind(CapturedHolder.class, BindOptions.defaults().withCodec(Captured.class, capture));
        final XiniCodec<Tls> reuse = nodeCodec(ignored -> XiniCodecs.recordOf(Tls.class).decode(retained[0]));
        final XiniResult<TlsHolder> result = Xini.parse("#xini 1\n[s]\ntls = value\n").section("s")
                .tryBind(TlsHolder.class, BindOptions.defaults().withCodec(Tls.class, reuse));
        assertThat(result.codes()).containsExactly("XINI5055");
    }

    @Test
    @DisplayName("reports an inaccessible nested record with outer failures")
    void reportsNestedInaccessibleRecordsAlongsideOtherOuterFailures() {
        final XiniResult<PublicOuter> result = Xini.parse("""
                #xini 1
                [s.nested]
                number = 2
                """).section("s").tryBind(PublicOuter.class);
        assertThat(result.codes()).containsExactly("XINI5051", "XINI5050");
    }

    @Test
    @DisplayName("reports a codec that returns no value")
    void reportsACodecThatReturnsNoValue() {
        final XiniCodec<String> empty = nodeCodec(node -> null);
        final XiniResult<NullCodecHolder> result = Xini.parse("#xini 1\n[s]\nvalue = present\n").section("s")
                .tryBind(NullCodecHolder.class, BindOptions.defaults().withCodec(String.class, empty));
        assertAll(
                () -> assertThat(result.codes()).containsExactly("XINI5055"),
                () -> assertThat(result.render()).contains("the codec returned no value"));
    }

    @Test
    @DisplayName("applies scalar registrations only to matching components")
    void appliesScalarRegistrationsToComponentsButNotScalarListElements() {
        final XiniCodec<Integer> plusOneThousand = XiniCodecs.INT.map(value -> value + 1_000, value -> value - 1_000);
        final Ints result = Xini.parse("#xini 1\n[s]\nxs = [1, 2]\none = 1\n").section("s")
                .bind(Ints.class, BindOptions.defaults().withCodec(Integer.class, plusOneThousand));
        assertThat(result).isEqualTo(new Ints(List.of(1, 2), 1_001));
    }

    @Test
    void claimsTheNormalizedComponentName() {
        final XiniResult<Nfd> result = Xini.parse("""
                #xini 1
                [s]
                café = 3
                """).section("s").tryBind(Nfd.class);
        assertAll(
                () -> assertThat(result.valueOrThrow()).isEqualTo(new Nfd(3)),
                () -> assertThat(result.codes()).isEmpty());
    }

    @Test
    void leavesNonThrowingResultsInsideTryMapUntouched() {
        final XiniResult<Integer> result = Xini.parse("#xini 1\n[s]\n").section("s").tryMap(
                section -> section.tryGet("missing", Integer.class).hasErrors() ? 7 : 9);
        assertAll(
                () -> assertThat(result.valueOrThrow()).isEqualTo(7),
                () -> assertThat(result.codes()).isEmpty());
    }

    @Test
    void givesNestedTryMapItsOwnFailureScope() {
        @SuppressWarnings({"unchecked", "rawtypes"})
        final XiniResult<Integer>[] nested = new XiniResult[1];
        final XiniResult<Integer> outer = Xini.parse("#xini 1\n[s]\nport = 80\n").section("s").tryMap(section -> {
            section.getInt("missing");
            nested[0] = section.tryMap(inner -> inner.getInt("port"));
            return 0;
        });
        assertAll(
                () -> assertThat(outer.codes()).containsExactly("XINI5000"),
                () -> assertThat(nested[0].valueOrThrow()).isEqualTo(80),
                () -> assertThat(nested[0].codes()).isEmpty());
    }

    @Test
    void recordCodecRejectsCompositeElementsAsNonSections() {
        final XiniCodec<Tls> codec = XiniCodecs.recordOf(Tls.class);
        final XiniResult<ListHolder> result = Xini.parse("""
                #xini 1
                [s]
                items = [1, 2]
                """).section("s").tryBind(ListHolder.class, BindOptions.defaults().withCodec(Tls.class, codec));
        assertThat(result.codes()).containsExactly("XINI5055");
    }

    @Test
    void recordCodecInheritsTheUnknownKeyPolicyOfTheEnclosingBind() {
        final XiniSection section = Xini.parse("""
                #xini 1
                [s]
                [s.tls]
                enabled = true
                cert = cert.pem
                extra = 2
                """).section("s");
        final XiniCodec<Tls> codec = XiniCodecs.recordOf(Tls.class);
        final XiniResult<TlsHolder> ignored = section.tryBind(
                TlsHolder.class, BindOptions.defaults().ignoreUnknownKeys().withCodec(Tls.class, codec));
        final XiniResult<TlsHolder> warned = section.tryBind(
                TlsHolder.class, BindOptions.defaults().warnUnknownKeys().withCodec(Tls.class, codec));
        final XiniResult<TlsHolder> strict = section.tryBind(
                TlsHolder.class, BindOptions.defaults().withCodec(Tls.class, codec));
        assertAll(
                () -> assertThat(ignored.valueOrThrow()).isEqualTo(new TlsHolder(new Tls(true, "cert.pem"))),
                () -> assertThat(ignored.codes()).isEmpty(),
                () -> assertThat(warned.hasErrors()).isFalse(),
                () -> assertThat(warned.codes()).containsExactly("XINI5053"),
                () -> assertThat(strict.hasErrors()).isTrue(),
                () -> assertThat(strict.render()).contains("XINI5053", "s.tls.extra"));
    }

    @Test
    void mapOfRecordCodecReadsChildSections() {
        final XiniCodec<TlsMap> codec = XiniCodecs.mapOf(XiniCodecs.recordOf(Tls.class))
                .map(TlsMap::new, TlsMap::values);
        final XiniResult<MapHolder> result = Xini.parse("""
                #xini 1
                [s.items.a]
                enabled = true
                cert = cert.pem
                """).section("s").tryBind(MapHolder.class, BindOptions.defaults().withCodec(TlsMap.class, codec));
        assertAll(
                () -> assertThat(result.valueOrThrow().items().values())
                        .containsExactlyEntriesOf(Map.of("a", new Tls(true, "cert.pem"))),
                () -> assertThat(result.codes()).isEmpty());
    }

    @Test
    void recordCodecWritesDeclaredNonPathComponentNames() {
        final Encoded.Keys encoded = (Encoded.Keys) NodeWriter.encode(XiniCodecs.recordOf(Dollar.class), new Dollar(4));
        assertThat(encoded.keys()).containsEntry("$x", new Encoded.Value(4));
    }

    @Test
    void acceptsClassKeysAndDollarComponentNames() {
        final XiniSection section = Xini.parse("#xini 1\n[s]\nclass = 3\n\"$x\" = 4\n").section("s");
        assertAll(
                () -> assertThat(section.getInt("class")).isEqualTo(3),
                () -> assertThat(section.bind(Dollar.class, BindOptions.defaults().ignoreUnknownKeys()))
                        .isEqualTo(new Dollar(4)),
                () -> assertThat(section.tryBind(Dollar.class).codes()).containsExactly("XINI5053"));
    }

    @Test
    void foreignConfigurationFailuresBecomeLocalCodecRejections() {
        final XiniConfig other = Xini.parse("#xini 1\n[q]\nvalue = OTHERTEXT\n");
        final XiniCodec<Integer> codec = new XiniCodec<>() {
            /*
             * Raises an access failure from another configuration.
             *
             * @param node unused source node
             * @return never returns
             */
            @SuppressWarnings("RequireJavadocPresent")
            @NotNull
            @Override
            public Integer decode(@NotNull final XiniNode node) {
                return other.section("q").getInt("value");
            }

            /*
             * Writes the scalar value for the unused encode direction.
             *
             * @param value scalar value
             * @param out destination writer
             */
            @SuppressWarnings("RequireJavadocPresent")
            @Override
            public void encode(@NotNull final Integer value, @NotNull final XiniNodeWriter out) {
                out.value(value);
            }
        };
        final XiniResult<ForeignCodec> result = Xini.parse("""
                #xini 1
                [s]
                secret value = 1
                """).section("s").tryBind(ForeignCodec.class, BindOptions.defaults().withCodec(int.class, codec));
        assertAll(
                () -> assertThat(result.codes()).containsExactly("XINI5055"),
                () -> assertThat(result.render()).doesNotContain("OTHERTEXT", "[q]"),
                () -> assertThat(result.render()).contains("reason is not shown"));
    }

    @Test
    void recordValuesInMapsUseRecordBindingBeforeARegistration() {
        final XiniCodec<Tls> replacement = XiniCodecs.STRING.map(text -> new Tls(false, text), Tls::cert);
        final MapByName value = Xini.parse("""
                #xini 1
                [s.values.a]
                enabled = true
                cert = cert.pem
                """).section("s").bind(MapByName.class, BindOptions.defaults().withCodec(Tls.class, replacement));
        assertThat(value.values()).containsExactlyEntriesOf(Map.of("a", new Tls(true, "cert.pem")));
    }

    @Test
    void reportsManyUnknownKeysWithoutRepeatedSectionScans() {
        final StringBuilder source = new StringBuilder("#xini 1\n[s]\n");
        for (int index = 0; index < 16_000; index++) {
            source.append("unknown").append(index).append(" = ").append(index).append('\n');
        }
        final XiniSection section = Xini.parse(source.toString()).section("s");
        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
            final XiniResult<OnlyOptional> result = section.tryBind(OnlyOptional.class);
            assertThat(result.codes()).hasSize(101);
            assertThat(result.codes().subList(0, 100)).allMatch("XINI5053"::equals);
            assertThat(result.codes().getLast()).isEqualTo("XINI5010");
        });
    }

    @Test
    void recordCodecCreationDefersReachabilityToUse() {
        final XiniCodec<Hidden> codec = assertDoesNotThrow(() -> XiniCodecs.recordOf(Hidden.class));
        final XiniResult<HiddenHolder> result = Xini.parse("#xini 1\n[s.value]\nnumber = 2\n")
                .section("s").tryBind(HiddenHolder.class, BindOptions.defaults().withCodec(Hidden.class, codec));
        assertAll(
                () -> assertThat(result.codes()).containsExactly("XINI5050"),
                () -> assertThatThrownBy(() -> NodeWriter.encode(codec, new Hidden(2)))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("not reachable with the lookup"));
    }

    /**
     * Creates a decode-only codec whose function receives the supplied node directly.
     *
     * @param <T> decoded type
     * @param decoder node decoder
     * @return decode-only node codec
     */
    @NotNull
    private static <T> XiniCodec<T> nodeCodec(@NotNull final Function<? super XiniNode, ? extends T> decoder) {
        return new XiniCodec<>() {
            /*
             * Decodes the node through the supplied test function.
             */
            @SuppressWarnings("RequireJavadocPresent")
            @NotNull
            @Override
            public T decode(@NotNull final XiniNode node) {
                return decoder.apply(node);
            }

            /*
             * Rejects the unused test codec encode direction.
             */
            @SuppressWarnings("RequireJavadocPresent")
            @Override
            public void encode(@NotNull final T value, @NotNull final XiniNodeWriter out) {
                throw new UnsupportedOperationException("test codec only decodes");
            }
        };
    }

    /**
     * Holds a codec-decoded TLS value.
     *
     * @param tls decoded TLS value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record TlsHolder(@NotNull Tls tls) {
    }

    /**
     * Captures a codec node without reading it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Captured() {
    }

    /**
     * Holds the captured codec value.
     *
     * @param value captured value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record CapturedHolder(@NotNull Captured value) {
    }

    /**
     * Exercises a reachable outer record with an inaccessible nested record component.
     *
     * @param port required outer scalar
     * @param nested inaccessible nested record
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record PublicOuter(int port, @NotNull HiddenNested nested) {
    }

    /**
     * Is inaccessible to the public lookup used by default binding.
     *
     * @param number nested scalar
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record HiddenNested(int number) {
    }

    /**
     * Holds a value whose registered codec returns {@code null}.
     *
     * @param value codec value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record NullCodecHolder(@NotNull String value) {
    }

    /**
     * Holds a scalar list and one scalar component.
     *
     * @param xs built-in scalar list
     * @param one registered scalar component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Ints(@NotNull List<Integer> xs, @NotNull Integer one) {
    }

    /**
     * Wraps a map decoded through a codec.
     *
     * @param values wrapped values
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record IntegerMap(@NotNull Map<String, Integer> values) {
    }

    /**
     * Holds a codec-backed secret map.
     *
     * @param creds secret map
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record SecretMap(@NotNull IntegerMap creds) {
    }

    /**
     * Wraps a map of record codec values.
     *
     * @param values wrapped TLS values
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record TlsMap(@NotNull Map<String, Tls> values) {
    }

    /**
     * Uses a decomposed Unicode record component name.
     *
     * @param café cafe count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings({"InvalidParam", "UnicodeInCode"})
    public record Nfd(int café) {
    }

    /**
     * Codec record fixture.
     *
     * @param enabled enabled flag
     * @param cert certificate name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Tls(boolean enabled, @NotNull String cert) {
    }

    /**
     * Holds codec-backed list elements.
     *
     * @param items TLS values
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ListHolder(@NotNull List<Tls> items) {
    }

    /**
     * Holds a codec-backed map.
     *
     * @param items decoded map
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record MapHolder(@NotNull TlsMap items) {
    }

    /**
     * Uses a component name that is valid in Java but not a path grammar segment.
     *
     * @param $x scalar value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Dollar(int $x) {
    }

    /**
     * Holds one scalar encoded by a foreign configuration.
     *
     * @param value codec value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ForeignCodec(int value) {
    }

    /**
     * Holds a map whose record values have a conflicting registration.
     *
     * @param values record map
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record MapByName(@NotNull Map<String, Tls> values) {
    }

    /**
     * Has only an optional component so all unknown keys remain warnings.
     *
     * @param declared optional declared key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record OnlyOptional(@NotNull java.util.Optional<String> declared) {
    }

    /**
     * Package-private record that the public lookup cannot access.
     *
     * @param number scalar value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Hidden(int number) {
    }

    /**
     * Holds the inaccessible codec record.
     *
     * @param value hidden value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record HiddenHolder(@NotNull Hidden value) {
    }
}
