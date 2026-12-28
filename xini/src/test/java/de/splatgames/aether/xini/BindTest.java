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

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniCodecs;
import de.splatgames.aether.xini.bind.XiniDecodeException;
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniResult;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies record binding, name selection, component strategies and generic getter dispatch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BindTest {

    @Test
    void bindsTheRepresentativeNestedRecordWithRelaxedNames() {
        final XiniConfig config = Xini.parse("""
                #xini 1
                [server]
                host = localhost
                port = 25565
                max_players = 100
                [server.tls]
                enabled = true
                cert = server.pem
                """);
        final Server expected = new Server("localhost", 25565, 100,
                new Tls(true, "server.pem"), Optional.empty());
        assertAll(
                () -> assertThat(config.bind("server", Server.class)).isEqualTo(expected),
                () -> assertThat(config.section("server").bind(Server.class)).isEqualTo(expected),
                () -> assertThat(config.snapshot().section("server").bind(Server.class)).isEqualTo(expected),
                () -> assertThat(config.get("server", Server.class)).isEqualTo(expected),
                () -> assertThat(config.tryGet("server", Server.class).valueOrThrow()).isEqualTo(expected));
    }

    @Test
    void claimsAllAmbiguousCandidatesAndReportsTheirLocations() {
        final XiniConfig config = Xini.parse("""
                #xini 1
                [server]
                maxPlayers = 1
                max_players = 2
                """);
        final XiniBindException failure = assertThrows(
                XiniBindException.class, () -> config.section("server").bind(MaxPlayers.class));
        assertAll(
                () -> assertThat(codes(failure)).containsExactly("XINI5052"),
                () -> assertThat(failure.getMessage()).contains("maxPlayers", "max_players"),
                () -> assertThat(failure.diagnostics().getFirst().line()).isPositive(),
                () -> assertThat(failure.target()).isEqualTo(MaxPlayers.class));
    }

    @Test
    void exactNamesSeparateMissingAndUnknownDiagnostics() {
        final XiniResult<MaxPlayers> result = Xini.parse("""
                #xini 1
                [server]
                max_players = 2
                """).section("server").tryBind(MaxPlayers.class, BindOptions.defaults().exactNames());
        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.codes()).containsExactly("XINI5051", "XINI5053"),
                () -> assertThat(result.render()).contains("maxPlayers", "max_players"));
    }

    @Test
    void accumulatesIndependentRequiredAndTypeProblems() {
        final XiniConfig config = Xini.parse("""
                #xini 1
                [server]
                [server.tls]
                enabled = wrong
                """);
        final XiniBindException failure = assertThrows(
                XiniBindException.class, () -> config.section("server").bind(BrokenServer.class));
        assertAll(
                () -> assertThat(codes(failure)).containsExactly("XINI5051", "XINI5001"),
                () -> assertThat(failure.code()).isEqualTo("XINI5051"),
                () -> assertThat(failure.target()).isEqualTo(BrokenServer.class));
    }

    @Test
    void optionalWrongValuesStillFailAndComputedValuesRemainDenied() {
        final XiniConfig wrong = Xini.parse("""
                #xini 1
                [s]
                motd = wrong
                """);
        final XiniConfig computed = Xini.parse("""
                #xini 1
                [s]
                motd = ${ name }
                """);
        assertAll(
                () -> assertThat(wrong.section("s").tryBind(OptionalText.class).codes())
                        .containsExactly("XINI5001"),
                () -> assertThat(computed.section("s").tryBind(OptionalText.class).codes())
                        .containsExactly("XINI5004"),
                () -> assertThat(Xini.parse("#xini 1\n[s]\n").section("s").bind(OptionalText.class).motd())
                        .isEmpty());
    }

    @Test
    void bindsScalarMapsAndMapsOfRecordsFromSectionsInSourceOrder() {
        final XiniConfig config = Xini.parse("""
                #xini 1
                [s]
                [s.limits]
                a = 1
                b = 2
                [s.limits.x]
                c = 3
                [s.tlsByName.a]
                enabled = true
                cert = a.pem
                [s.tlsByName.b]
                enabled = false
                cert = b.pem
                """);
        final XiniResult<CollectionsRecord> result = config.section("s")
                .tryBind(CollectionsRecord.class, BindOptions.defaults().warnUnknownKeys());
        final CollectionsRecord value = result.valueOrThrow();
        assertAll(
                () -> assertThat(value.limits()).isEqualTo(Map.of("a", 1, "b", 2)),
                () -> assertThat(value.limits().keySet()).containsExactly("a", "b"),
                () -> assertThat(value.tlsByName().keySet()).containsExactly("a", "b"),
                () -> assertThat(value.tlsByName().get("a")).isEqualTo(new Tls(true, "a.pem")),
                () -> assertThat(result.codes()).containsExactly("XINI5053"));
    }

    @Test
    void unknownKeysAreErrorsByDefaultAndWarningsOrSilenceOnlyWhenAsked() {
        final XiniSection section = Xini.parse("""
                #xini 1
                [s]
                value = 1
                extra = 2
                """).section("s");
        final XiniResult<One> byDefault = section.tryBind(One.class);
        final XiniResult<One> warning = section.tryBind(One.class, BindOptions.defaults().warnUnknownKeys());
        final XiniResult<One> strict = section.tryBind(One.class, BindOptions.defaults().strict());
        final XiniResult<One> ignored = section.tryBind(
                One.class, BindOptions.defaults().strict().ignoreUnknownKeys());
        final XiniResult<One> strictLast = section.tryBind(
                One.class, BindOptions.defaults().ignoreUnknownKeys().strict());
        final XiniResult<One> warnLast = section.tryBind(
                One.class, BindOptions.defaults().ignoreUnknownKeys().warnUnknownKeys());
        assertAll(
                () -> assertThat(byDefault.hasErrors()).isTrue(),
                () -> assertThat(byDefault.codes()).containsExactly("XINI5053"),
                () -> assertThat(byDefault.diagnostics().getFirst().severity())
                        .isEqualTo(XiniDiagnostic.Severity.ERROR),
                () -> assertThat(section.bind(One.class, BindOptions.defaults().warnUnknownKeys()))
                        .isEqualTo(new One(1)),
                () -> assertThat(section.bind(One.class, BindOptions.defaults().ignoreUnknownKeys()))
                        .isEqualTo(new One(1)),
                () -> assertThat(warning.hasErrors()).isFalse(),
                () -> assertThat(warning.codes()).containsExactly("XINI5053"),
                () -> assertThat(warning.diagnostics().getFirst().severity())
                        .isEqualTo(XiniDiagnostic.Severity.WARNING),
                () -> assertThat(warning.render()).isNotEmpty(),
                () -> assertThat(strict.hasErrors()).isTrue(),
                () -> assertThat(strict.diagnostics().getFirst().severity())
                        .isEqualTo(XiniDiagnostic.Severity.ERROR),
                () -> assertThat(ignored.codes()).isEmpty(),
                () -> assertThat(strictLast.codes()).containsExactly("XINI5053"),
                () -> assertThat(warnLast.hasErrors()).isFalse(),
                () -> assertThat(warnLast.codes()).containsExactly("XINI5053"));
    }

    @Test
    void throwingBindFailsOnATypoNextToAKnownKey() {
        final XiniConfig config = Xini.parse("""
                #xini 1
                [s]
                host = "h"
                port = 1
                prot = 2
                """);
        final XiniBindException sectionFailure = assertThrows(
                XiniBindException.class, () -> config.section("s").bind(HostPort.class));
        final XiniBindException configFailure = assertThrows(
                XiniBindException.class, () -> config.bind("s", HostPort.class));
        assertAll(
                () -> assertThat(codes(sectionFailure)).containsExactly("XINI5053"),
                () -> assertThat(sectionFailure.getMessage()).contains("s.prot"),
                () -> assertThat(codes(configFailure)).containsExactly("XINI5053"),
                () -> assertThat(config.section("s").bind(HostPort.class, BindOptions.defaults().ignoreUnknownKeys()))
                        .isEqualTo(new HostPort("h", 1)));
    }

    @Test
    void optionQueriesNameTheEffectiveUnknownKeyPolicy() {
        final BindOptions defaults = BindOptions.defaults();
        final BindOptions warn = defaults.warnUnknownKeys();
        assertAll(
                () -> assertThat(defaults.isStrict()).isTrue(),
                () -> assertThat(defaults.warnsUnknownKeys()).isFalse(),
                () -> assertThat(defaults.ignoresUnknownKeys()).isFalse(),
                () -> assertThat(defaults.toString()).contains("enums=exact", "unknownKeys=error"),
                () -> assertThat(defaults.relaxedEnums().toString()).contains("enums=relaxed"),
                () -> assertThat(warn.isStrict()).isFalse(),
                () -> assertThat(warn.warnsUnknownKeys()).isTrue(),
                () -> assertThat(warn.ignoresUnknownKeys()).isFalse(),
                () -> assertThat(warn.toString()).contains("unknownKeys=warn"),
                () -> assertThat(warn.strict()).isEqualTo(defaults),
                () -> assertThat(defaults.ignoreUnknownKeys().warnsUnknownKeys()).isFalse());
    }

    @Test
    void unknownKeysInNestedOptionalAndMapRecordsAreReportedAtTheirPaths() {
        final XiniResult<Server> nested = Xini.parse("""
                #xini 1
                [s]
                host = h
                port = 1
                maxPlayers = 2
                [s.tls]
                enabled = true
                cert = c
                extra = 3
                """).section("s").tryBind(Server.class);
        final XiniResult<OptionalTls> optional = Xini.parse("""
                #xini 1
                [s.tls]
                enabled = true
                cert = c
                extra = 3
                """).section("s").tryBind(OptionalTls.class);
        final XiniResult<TlsMap> childExtra = Xini.parse("""
                #xini 1
                [s.byName.a]
                enabled = true
                cert = c
                extra = 3
                """).section("s").tryBind(TlsMap.class);
        final XiniResult<TlsMap> strayKey = Xini.parse("""
                #xini 1
                [s.byName]
                stray = 3
                [s.byName.a]
                enabled = true
                cert = c
                """).section("s").tryBind(TlsMap.class);
        final XiniResult<Labels> labels = Xini.parse("""
                #xini 1
                [s.labels]
                a = x
                [s.labels.sub]
                b = y
                c = z
                """).section("s").tryBind(Labels.class);
        assertAll(
                () -> assertThat(nested.codes()).containsExactly("XINI5053"),
                () -> assertThat(nested.render()).contains("s.tls.extra"),
                () -> assertThat(optional.codes()).containsExactly("XINI5053"),
                () -> assertThat(optional.render()).contains("s.tls.extra"),
                () -> assertThat(childExtra.codes()).containsExactly("XINI5053"),
                () -> assertThat(childExtra.render()).contains("s.byName.a.extra"),
                () -> assertThat(strayKey.hasErrors()).isTrue(),
                () -> assertThat(strayKey.render()).contains("s.byName.stray"),
                () -> assertThat(labels.codes()).containsExactly("XINI5053"),
                () -> assertThat(labels.render()).contains("s.labels.sub", "2 keys below `s.labels.sub`"));
    }

    @Test
    void aTypoKeyHasNoKeysBelowNoteAndAPathWithoutOptionsNamesTheOverloadThatTakesThem() {
        final XiniConfig config = Xini.parse("""
                #xini 1
                [s]
                host = "h"
                port = 1
                prot = 2
                [s.extra]
                a = 1
                """);
        final XiniResult<HostPort> withOptions = config.section("s")
                .tryBind(HostPort.class, BindOptions.defaults().relaxedEnums());
        final XiniBindException viaGet = assertThrows(
                XiniBindException.class, () -> config.get("s", HostPort.class));
        final XiniBindException viaFind = assertThrows(
                XiniBindException.class, () -> config.find("s", HostPort.class));
        final XiniBindException viaFallback = assertThrows(
                XiniBindException.class, () -> config.get("s", HostPort.class, new HostPort("x", 2)));
        final XiniBindException viaBind = assertThrows(
                XiniBindException.class, () -> config.bind("s", HostPort.class));
        assertAll(
                () -> assertThat(withOptions.render()).contains("s.prot", "s.extra", "1 keys below `s.extra`")
                        .doesNotContain("keys below `s.prot`"),
                () -> assertThat(withOptions.render()).contains("bind with ignoreUnknownKeys()"),
                () -> assertThat(codes(viaGet)).containsExactly("XINI5053", "XINI5053"),
                () -> assertThat(codes(viaFind)).containsExactly("XINI5053", "XINI5053"),
                () -> assertThat(codes(viaFallback)).containsExactly("XINI5053", "XINI5053"),
                () -> assertThat(viaGet.getMessage())
                        .contains("use bind(path, type, BindOptions.defaults().ignoreUnknownKeys())"),
                () -> assertThat(viaBind.getMessage())
                        .contains("use bind(path, type, BindOptions.defaults().ignoreUnknownKeys())"));
    }

    @Test
    void computedAndIncludedKeysAreUnknownButALocalKeyIsNot() {
        final XiniResult<One> computed = Xini.parse("""
                #xini 1
                [s]
                value = 1
                extra = ${ 1 + 1 }
                """).section("s").tryBind(One.class);
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("more.xini", "#xini 1\n[s]\nextra = 2\n");
        final XiniConfig included = Xini.loader().files(files).build()
                .load(XiniSource.text("root.xini", "#xini 1\n#include 'more.xini'\n[s]\nvalue = 1\n"));
        final XiniResult<One> fromInclude = included.section("s").tryBind(One.class);
        final XiniMemoryFiles base = XiniMemoryFiles.create().put("base.xini", "#xini 1\n[s]\nvalue = 1\n");
        final XiniConfig local = Xini.loader().files(base).build()
                .load(XiniSource.text("root.xini", "#xini 1\n#include 'base.xini'\n[s]\nlocal helper = 2\n"));
        assertAll(
                () -> assertThat(computed.codes()).containsExactly("XINI5053"),
                () -> assertThat(computed.render()).contains("s.extra"),
                () -> assertThat(fromInclude.codes()).containsExactly("XINI5053"),
                () -> assertThat(fromInclude.render()).contains("more.xini", "in file included from"),
                () -> assertThat(local.section("s").tryBind(One.class).codes()).isEmpty());
    }

    @Test
    void anUnknownSecretKeyIsMaskedInTheRenderingAndTheMessage() {
        final String marker = "s3cr3t-unknown";
        final XiniConfig single = Xini.parse("#xini 1\n[s]\nvalue = 1\nsecret token = \"" + marker + "\"\n");
        final XiniConfig multi = Xini.parse("#xini 1\n[s]\nvalue = 1\nsecret tokens = [\n  \"" + marker
                + "-a\",\n  \"" + marker + "-b\"\n]\n");
        final XiniBindException singleFailure = assertThrows(
                XiniBindException.class, () -> single.section("s").bind(One.class));
        final XiniBindException multiFailure = assertThrows(
                XiniBindException.class, () -> multi.section("s").bind(One.class));
        assertAll(
                () -> assertThat(codes(singleFailure)).containsExactly("XINI5053"),
                () -> assertThat(single.section("s").tryBind(One.class).render()).contains("s.token")
                        .doesNotContain(marker),
                () -> assertThat(singleFailure.getMessage()).contains("s.token").doesNotContain(marker),
                () -> assertThat(codes(multiFailure)).containsExactly("XINI5053"),
                () -> assertThat(multi.section("s").tryBind(One.class).render()).contains("s.tokens")
                        .doesNotContain(marker),
                () -> assertThat(multiFailure.getMessage()).contains("s.tokens").doesNotContain(marker));
    }

    @Test
    void genericGetFindAndFallbackUseSectionPresence() {
        final XiniConfig config = Xini.parse("""
                #xini 1
                [present]
                value = 3
                """);
        final One fallback = new One(9);
        assertAll(
                () -> assertThat(config.get("present", One.class)).isEqualTo(new One(3)),
                () -> assertThat(config.find("present", One.class)).isEqualTo(new One(3)),
                () -> assertThat(config.find("missing", One.class)).isNull(),
                () -> assertThat(config.get("missing", One.class, fallback)).isSameAs(fallback),
                () -> assertThat(config.tryGet("missing", One.class).codes()).containsExactly("XINI5051"),
                () -> assertThat(config.get("present.value", Integer.class)).isEqualTo(3));
    }

    @Test
    void callerLookupUnlocksPackagePrivateRecords() {
        final XiniSection section = Xini.parse("#xini 1\n[s]\nvalue = 4\n").section("s");
        assertAll(
                () -> assertThat(section.tryBind(LocalOne.class).codes()).containsExactly("XINI5050"),
                () -> assertThat(section.bind(LocalOne.class, MethodHandles.lookup())).isEqualTo(new LocalOne(4)),
                () -> assertThat(section.bind(LocalOne.class,
                        BindOptions.defaults().withLookup(MethodHandles.lookup()))).isEqualTo(new LocalOne(4)));
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void reportsNonRecordsAndUnsupportedGenericShapes() {
        final XiniSection section = Xini.parse("#xini 1\n[s]\nvalue = 1\n").section("s");
        final Class rawRecord = Record.class;
        final Class rawEnum = Mode.class;
        assertAll(
                () -> assertThat(section.tryBind(rawRecord).codes()).containsExactly("XINI5050"),
                () -> assertThat(section.tryBind(rawEnum).codes()).containsExactly("XINI5050"),
                () -> assertThat(section.tryBind(GenericBox.class, BindOptions.defaults()
                        .withLookup(MethodHandles.lookup())).codes()).containsExactly("XINI5054"),
                () -> assertThat(section.tryBind(WildList.class, BindOptions.defaults()
                        .withLookup(MethodHandles.lookup())).codes()).containsExactly("XINI5054"));
    }

    @Test
    void explicitCodecOverridesPrimitiveAndExposesNodeShapes() {
        final XiniCodec<Integer> doubled = XiniCodecs.INT.map(value -> value * 2, value -> value / 2);
        final XiniCodec<NodeKinds> nodeKinds = new NodeKindsCodec();
        final BindOptions options = BindOptions.defaults()
                .withCodec(int.class, doubled)
                .withCodec(NodeKinds.class, nodeKinds);
        final XiniSection section = Xini.parse("#xini 1\n[s]\nnumber = 5\nnode = text\n").section("s");
        final WithCodecs bound = section.bind(WithCodecs.class, options);
        assertAll(
                () -> assertThat(bound.number()).isEqualTo(10),
                () -> assertThat(bound.node().value().text()).isEqualTo("text"),
                () -> assertThat(bound.node().summary()).isEqualTo("XiniNode[s.node]"));
    }

    @Test
    void nodeValueAndSectionContractsDistinguishAllThreeShapes() {
        final XiniCodec<NodeState> codec = new NodeStateCodec();
        final BindOptions options = BindOptions.defaults().withCodec(NodeState.class, codec);
        final XiniConfig config = Xini.parse("""
                #xini 1
                [valueOnly]
                node = one
                [sectionOnly.node]
                child = two
                [both]
                node = three
                [both.node]
                child = four
                """);
        assertAll(
                () -> assertThat(config.section("valueOnly").bind(NodeHolder.class, options).node())
                        .isEqualTo(new NodeState(true, true, false)),
                () -> assertThat(config.section("sectionOnly").bind(NodeHolder.class, options).node())
                        .isEqualTo(new NodeState(false, false, true)),
                () -> assertThat(config.section("both").bind(NodeHolder.class, options).node())
                        .isEqualTo(new NodeState(true, true, true)));
    }

    private static boolean succeeds(@NotNull final Runnable action) {
        try {
            action.run();
            return true;
        } catch (final XiniDecodeException failure) {
            return false;
        }
    }

    @NotNull
    private static List<String> codes(@NotNull final XiniException failure) {
        return failure.diagnostics().stream().map(XiniDiagnostic::code).toList();
    }

    /**
     * Representative nested TLS settings.
     *
     * @param enabled enabled flag
     * @param cert certificate path
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Tls(boolean enabled, String cert) {
    }

    /**
     * Representative server settings.
     *
     * @param host host name
     * @param port listener port
     * @param maxPlayers player limit
     * @param tls TLS settings
     * @param motd optional message
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Server(String host, int port, int maxPlayers, Tls tls, Optional<String> motd) {
    }

    /**
     * One relaxed-name component.
     *
     * @param maxPlayers player limit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record MaxPlayers(int maxPlayers) {
    }

    /**
     * Two independently failing components.
     *
     * @param port required port
     * @param tls nested settings
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record BrokenServer(int port, BrokenTls tls) {
    }

    /**
     * Nested fixture with one independently failing component.
     *
     * @param enabled enabled flag
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record BrokenTls(boolean enabled) {
    }

    /**
     * One optional component.
     *
     * @param motd optional text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record OptionalText(Optional<Integer> motd) {
    }

    /**
     * Section-backed collection components.
     *
     * @param limits scalar map
     * @param tlsByName record map
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record CollectionsRecord(Map<String, Integer> limits, Map<String, Tls> tlsByName) {
    }

    /**
     * Optional nested TLS settings.
     *
     * @param tls optional TLS settings
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record OptionalTls(Optional<Tls> tls) {
    }

    /**
     * TLS settings by name.
     *
     * @param byName TLS settings per name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record TlsMap(Map<String, Tls> byName) {
    }

    /**
     * Free text labels.
     *
     * @param labels labels per name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Labels(Map<String, String> labels) {
    }

    /**
     * One required scalar component.
     *
     * @param value scalar value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record One(int value) {
    }

    /**
     * Host and port of a server, for the typo case.
     *
     * @param host host name
     * @param port port number
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record HostPort(String host, int port) {
    }

    /**
     * Package-private record requiring a caller lookup.
     *
     * @param value scalar value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record LocalOne(int value) {
    }

    /**
     * Generic unsupported record.
     *
     * @param <T> component type
     * @param value generic value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record GenericBox<T>(T value) {
    }

    /**
     * Wildcard-list unsupported record.
     *
     * @param value wildcard list
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record WildList(List<? extends String> value) {
    }

    /**
     * Simple enum fixture.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Mode {
        /**
         * First fixture value.
         */
        FIRST
    }

    /**
     * Captures observable node behavior without retaining the node.
     *
     * @param valuePresence value-presence flag
     * @param value masked value
     * @param summary value-free summary
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record NodeKinds(boolean valuePresence, XiniValue value, String summary) {
    }

    /**
     * Record using explicit codecs.
     *
     * @param number codec-backed number
     * @param node codec-backed node observation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record WithCodecs(int number, NodeKinds node) {
    }

    /**
     * Captures value and section availability.
     *
     * @param valuePresence {@code isValue} result
     * @param valueWorks whether value access worked
     * @param sectionWorks whether section access worked
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record NodeState(boolean valuePresence, boolean valueWorks, boolean sectionWorks) {
    }

    /**
     * Holds a node-state codec component.
     *
     * @param node observed node
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record NodeHolder(NodeState node) {
    }

    /**
     * Captures path-node observations for explicit-codec assertions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NodeKindsCodec implements XiniCodec<NodeKinds> {

        /**
         * Captures the tested node views.
         *
         * @param node source node
         * @return captured state
         */
        @NotNull
        @Override
        public NodeKinds decode(@NotNull final de.splatgames.aether.xini.bind.XiniNode node) {
            return new NodeKinds(node.isValue(), node.value(), node.toString());
        }

        /**
         * Refuses the unused encode direction.
         *
         * @param value captured state
         * @param out destination writer
         * @throws UnsupportedOperationException always
         */
        @Override
        public void encode(@NotNull final NodeKinds value,
                           @NotNull final de.splatgames.aether.xini.bind.XiniNodeWriter out) {
            throw new UnsupportedOperationException();
        }
    }

    /**
     * Probes the value and section sides of one node.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NodeStateCodec implements XiniCodec<NodeState> {

        /**
         * Probes value and section availability.
         *
         * @param node source node
         * @return availability state
         */
        @NotNull
        @Override
        public NodeState decode(@NotNull final de.splatgames.aether.xini.bind.XiniNode node) {
            final boolean value = node.isValue();
            final boolean valueWorks = succeeds(node::value);
            final boolean sectionWorks = succeeds(node::section);
            return new NodeState(value, valueWorks, sectionWorks);
        }

        /**
         * Refuses the unused encode direction.
         *
         * @param value availability state
         * @param out destination writer
         * @throws UnsupportedOperationException always
         */
        @Override
        public void encode(@NotNull final NodeState value,
                           @NotNull final de.splatgames.aether.xini.bind.XiniNodeWriter out) {
            throw new UnsupportedOperationException();
        }
    }
}
