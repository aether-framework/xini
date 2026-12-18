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

package de.splatgames.aether.xini.schema;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.read.XiniResult;
import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniCodecs;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies schema construction, validation and relative section semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniSchemaTest {

    @Test
    @DisplayName("Construction preserves declaration and open-prefix order while rejecting duplicate paths.")
    void constructionIsOrderedImmutableAndDuplicateSafe() {
        final XiniKey<Integer> first = XiniKey.ofInt("a");
        final XiniKey<String> nested = XiniKey.ofString("name");
        final XiniSchema schema = XiniSchema.of(first)
                .nest("db", XiniSchema.of(nested).allowAnyBelow("extensions"))
                .allowAnyBelow("plugins")
                .allowAnyBelow("plugins");

        assertThat(schema.keys()).extracting(key -> key.path().toString()).containsExactly("a", "db.name");
        assertThat(schema.keys().get(1)).isNotSameAs(nested);
        assertThat(schema.openPrefixes()).containsExactly(
                XiniPath.parse("db.extensions"), XiniPath.parse("plugins"));
        assertThatThrownBy(() -> schema.keys().add(first)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> schema.openPrefixes().add(XiniPath.of("other")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(schema.toString()).isEqualTo("XiniSchema[2 keys, 2 open prefixes]");
        assertThatThrownBy(() -> XiniSchema.of(XiniKey.ofInt("a"), XiniKey.ofString("a")))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("duplicate key `a`");
        assertThatThrownBy(() -> XiniSchema.of(XiniKey.ofInt("x.a"))
                .nest("x", XiniSchema.of(XiniKey.ofInt("a"))))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("duplicate key `x.a`");
        assertThatThrownBy(() -> XiniSchema.of(XiniKey.ofInt("a")).and(XiniKey.ofLong("a")))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("duplicate key `a`");
    }

    @Test
    @DisplayName("Construction methods reject nulls before changing an existing immutable schema.")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void constructionNullContractsNameTheirArguments() {
        final XiniSchema schema = XiniSchema.of(XiniKey.ofInt("a"));
        assertThatThrownBy(() -> XiniSchema.of((XiniKey<?>[]) null)).hasMessage("keys");
        assertThatThrownBy(() -> XiniSchema.of(XiniKey.ofInt("a"), null)).hasMessage("keys[1]");
        assertThatThrownBy(() -> schema.and((XiniKey<?>[]) null)).hasMessage("keys");
        assertThatThrownBy(() -> schema.nest(null, XiniSchema.of())).hasMessage("prefix");
        assertThatThrownBy(() -> schema.nest("x", null)).hasMessage("schema");
        assertThatThrownBy(() -> schema.allowAnyBelow(null)).hasMessage("prefix");
    }

    @Test
    @DisplayName("Required, type, constraint and unknown diagnostics are collected in stable source order.")
    void validationCollectsIndependentProblems() {
        final XiniKey<Integer> port = XiniKey.ofInt("server.port")
                .check(value -> value >= 1 && value <= 65_535, "be between 1 and 65535");
        final XiniSchema schema = XiniSchema.of(port, XiniKey.ofEnum("log.level", Level.class));
        final XiniConfig config = Xini.parse("""
                #xini 1
                [server]
                port = 70000
                prot = 8080
                [log]
                level = "verbose"
                """);

        final XiniResult<de.splatgames.aether.xini.XiniSection> result =
                schema.validate(config, UnknownKeys.ERROR);
        assertThat(result.hasErrors()).isTrue();
        assertThat(result.codes()).containsExactly("XINI5062", "XINI5063", "XINI5061");
        assertThatThrownBy(result::valueOrThrow).isInstanceOf(XiniBindException.class)
                .satisfies(exception -> assertThat(((XiniBindException) exception).target()).isNull());
    }

    @Test
    @DisplayName("Missing keys honor required, optional and default absence policies.")
    void absencePolicyMatchesTypedGetters() {
        final XiniKey<Integer> required = XiniKey.ofInt("required");
        final XiniKey<Integer> optional = XiniKey.ofInt("optional").optional();
        final XiniKey<Integer> fallback = XiniKey.ofInt("fallback").withDefault(9);
        final XiniConfig config = Xini.parse("#xini 1\n");

        assertThat(XiniSchema.of(required, optional, fallback).validate(config).codes())
                .containsExactly("XINI5060");
        assertThat(config.get(fallback)).isEqualTo(9);
        assertThat(config.find(fallback)).isEqualTo(9);
        assertThat(config.get(fallback, 7)).isEqualTo(7);
        assertThat(config.find(optional)).isNull();
        assertThatThrownBy(() -> config.get(optional)).isInstanceOf(XiniMissingKeyException.class)
                .satisfies(exception -> assertThat(((XiniMissingKeyException) exception).code())
                        .isEqualTo("XINI5000"));
    }

    @Test
    @DisplayName("Schemas validate relative to a section view and missing views contain no unknown keys.")
    void sectionValidationUsesRelativePaths() {
        final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\nextra = 1\n");
        final XiniSchema schema = XiniSchema.of(XiniKey.ofInt("port"));

        assertThat(schema.validate(config.section("server"), UnknownKeys.ERROR).codes())
                .containsExactly("XINI5063");
        assertThat(config.section("server").get(XiniKey.ofInt("port"))).isEqualTo(8080);
        assertThat(schema.validate(config.section("missing"), UnknownKeys.ERROR).codes())
                .containsExactly("XINI5060");
    }

    @Test
    @DisplayName("Map codecs claim the keys and child sections they read.")
    void mapCodecsClaimTheirEntries() {
        final XiniConfig values = Xini.parse("#xini 1\n[limits]\na = 1\nb = 2\n");
        final XiniConfig sections = Xini.parse("#xini 1\n[servers.a]\nport = 1\nhost = \"h\"\n");

        assertThat(XiniSchema.of(XiniKey.of("limits", XiniCodecs.mapOf(XiniCodecs.INT)))
                .validate(values, UnknownKeys.ERROR).codes()).isEmpty();
        assertThat(XiniSchema.of(XiniKey.of("servers", XiniCodecs.mapOf(XiniCodecs.recordOf(Server.class))))
                .validate(sections, UnknownKeys.ERROR).codes()).isEmpty();
    }

    @Test
    @DisplayName("Codecs that enter sections claim descendants even when decoding fails.")
    void sectionNodesClaimDescendantsRegardlessOfCodecResult() {
        final XiniConfig section = Xini.parse("#xini 1\n[server]\nport = 1\nhost = \"h\"\n");
        final XiniConfig valueAndSection = Xini.parse("""
                #xini 1
                server = "x"
                server.port = 1
                server.host = "h"
                """);
        final XiniCodec<List<Object>> sectionCodec = XiniCodec.readOnly(node -> List.of(
                node.getInt("port"), node.getString("host")));
        final XiniKey<Server> record = XiniKey.of("server", XiniCodecs.recordOf(Server.class));

        assertThat(XiniSchema.of(XiniKey.of("server", sectionCodec))
                .validate(section, UnknownKeys.ERROR).codes()).isEmpty();
        assertThat(XiniSchema.of(record).validate(valueAndSection, UnknownKeys.ERROR).codes()).isEmpty();
        assertThat(XiniSchema.of(record).validate(Xini.parse("""
                #xini 1
                [server]
                port = "x"
                host = "h"
                """), UnknownKeys.ERROR).codes()).containsExactly("XINI5001");
        assertThat(XiniSchema.of(XiniKey.ofString("server"))
                .validate(section, UnknownKeys.ERROR).codes())
                .containsExactly("XINI5063", "XINI5063", "XINI5061");
    }

    @Test
    @DisplayName("Open prefixes accept only proper descendants and do not disable declared checks.")
    void openPrefixIsStrictAndDeclaredKeysRemainChecked() {
        final XiniConfig config = Xini.parse("""
                #xini 1
                plugins = 1
                plugins.x.y = 2
                plugins.enabled = "yes"
                """);
        final XiniSchema schema = XiniSchema.of(XiniKey.ofBoolean("plugins.enabled"))
                .allowAnyBelow("plugins");

        assertThat(schema.validate(config, UnknownKeys.ERROR).codes())
                .containsExactly("XINI5063", "XINI5061");
    }

    @Test
    @DisplayName("A declared scalar value does not claim descendants at the same path.")
    void valueAndSectionNodeClaimsOnlyItsDeclaredValue() {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\na.b = 2\n");
        assertThat(XiniSchema.of(XiniKey.ofInt("a")).validate(config, UnknownKeys.ERROR).codes())
                .containsExactly("XINI5063");
    }

    @Test
    @DisplayName("Nested schemas resolve declarations below their prefix without changing the original key.")
    void nestedSchemaValidatesAtItsResolvedPath() {
        final XiniKey<String> relative = XiniKey.ofString("url");
        final XiniSchema schema = XiniSchema.of().nest("db", XiniSchema.of(relative));
        final XiniConfig config = Xini.parse("#xini 1\n[db]\nurl = 'jdbc:test'\n");

        assertThat(schema.validate(config, UnknownKeys.ERROR).codes()).isEmpty();
        assertThat(config.getString("db.url")).isEqualTo("jdbc:test");
        assertThat(relative.path().toString()).isEqualTo("url");
    }

    @Test
    @DisplayName("Enum, size and list codecs retain their ordinary getter conversion behavior under schemas.")
    void specializedFactoriesUseTheirCodecSemantics() {
        final XiniSchema enumSchema = XiniSchema.of(XiniKey.ofEnum("level", Level.class));
        final XiniConfig bare = Xini.parse("#xini 1\nlevel = INFO\n");
        final XiniConfig quoted = Xini.parse("#xini 1\nlevel = \"INFO\"\n");
        final XiniConfig invalid = Xini.parse("#xini 1\nlevel = \"verbose\"\n");
        final XiniConfig composites = Xini.parse("#xini 1\nsize = 10KiB\nports = [\"x\"]\n");
        final XiniSchema compositeSchema = XiniSchema.of(
                XiniKey.ofSize("size"), XiniKey.ofList("ports", XiniCodecs.INT));

        assertThat(enumSchema.validate(bare).codes()).isEmpty();
        assertThat(enumSchema.validate(quoted).codes()).isEmpty();
        assertThat(enumSchema.validate(invalid).render()).contains("DEBUG", "INFO", "WARN");
        assertThat(compositeSchema.validate(composites).codes()).containsExactly("XINI5061");
        assertThat(composites.get(XiniKey.ofSize("size"))).isEqualTo(10_240L);
    }

    @Test
    @DisplayName("Warn mode succeeds and returns unknown diagnostics with the original section value.")
    void unknownWarningsDoNotFailValidation() {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\nb = 2\n");
        final XiniResult<de.splatgames.aether.xini.XiniSection> result =
                XiniSchema.of(XiniKey.ofInt("a")).validate(config, UnknownKeys.WARN);

        assertThat(result.hasErrors()).isFalse();
        assertThat(result.codes()).containsExactly("XINI5063");
        assertThat(result.valueOrThrow()).isSameAs(config);
    }

    @Test
    @DisplayName("Resolving a relative key against a deep section obeys the shared 1,024-segment path limit.")
    void deepSectionCannotOverflowResolvedSchemaPath() {
        final String base = String.join(".", java.util.Collections.nCopies(1_000, "s"));
        final String relative = String.join(".", java.util.Collections.nCopies(30, "k"));
        final XiniConfig config = Xini.loader().limits(
                de.splatgames.aether.xini.load.XiniLimits.defaults().withMaxPathDepth(1_024))
                .load(de.splatgames.aether.xini.load.XiniSource.text(
                        "#xini 1\n[" + base + "]\nvalue = 1\n"));
        final XiniSchema schema = XiniSchema.of(XiniKey.ofInt(relative));

        assertThatThrownBy(() -> schema.validate(config.section(base)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("1024");
    }

    /**
     * Record fixture decoded from one section.
     *
     * @param port listening port
     * @param host server host
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Server(int port, String host) {
    }

    /**
     * Enum fixture for exact-name decoding.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Level {
        /**
         * Debug level.
         */
        DEBUG,
        /**
         * Information level.
         */
        INFO,
        /**
         * Warning level.
         */
        WARN
    }
}
