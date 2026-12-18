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

package de.splatgames.aether.xini.internal.view;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.internal.live.LiveConfig;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniEntry;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests relative section views, identity and path edge cases.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SectionViewTest {

    @Test
    void rootAndSubsectionExposeIdentityAndPresence() {
        final XiniConfig empty = Xini.parse("");
        final XiniConfig config = Xini.parse("#xini 1\n[server]\nhost = \"localhost\"\n[empty]\n");
        final XiniSection server = config.section("server");
        final XiniSection missing = config.section("missing");
        assertAll(
                () -> assertThat(config.path()).isEqualTo(XiniPath.root()),
                () -> assertThat(config.name()).isEmpty(),
                () -> assertThat(config.exists()).isTrue(),
                () -> assertThat(empty.exists()).isTrue(),
                () -> assertThat(empty.isEmpty()).isTrue(),
                () -> assertThat(server.path()).isEqualTo(XiniPath.of("server")),
                () -> assertThat(server.name()).isEqualTo("server"),
                () -> assertThat(server.exists()).isTrue(),
                () -> assertThat(server.isEmpty()).isFalse(),
                () -> assertThat(config.section("empty").exists()).isTrue(),
                () -> assertThat(config.section("empty").isEmpty()).isTrue(),
                () -> assertThat(missing.exists()).isFalse(),
                () -> assertThat(missing.isEmpty()).isTrue());
    }

    @Test
    void emptyRelativePathNamesViewInsteadOfItsOwnValue() {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\n[a]\nb = 2\n");
        final XiniSection section = config.section("a");
        final XiniMissingKeyException exception = assertThrows(
                XiniMissingKeyException.class, () -> section.getInt(""));
        assertAll(
                () -> assertThat(config.getInt("a")).isEqualTo(1),
                () -> assertThat(section.getInt("b")).isEqualTo(2),
                () -> assertThat(section.findInt("")).isNull(),
                () -> assertThat(section.getInt("", 7)).isEqualTo(7),
                () -> assertThat(section.has("")).isTrue(),
                () -> assertThat(section.hasKey("")).isFalse(),
                () -> assertThat(section.hasSection("")).isTrue(),
                () -> assertSame(section, section.requireSection("")),
                () -> assertThat(section.keys()).containsExactly("b"),
                () -> assertThat(exception.path()).isEqualTo(XiniPath.of("a")),
                () -> assertThat(exception.getMessage()).contains("key `a` does not exist")
                        .contains("read by getInt(\"\") on section `a`")
                        .contains("`a` is a section")
                        .contains("the empty path names the section itself"));
    }

    @Test
    void requiringASectionExplainsKeysAndMissingPaths() {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\n[s]\nk = 2\n");
        final XiniSection keyView = config.section("a");
        final XiniMissingKeyException key = assertThrows(
                XiniMissingKeyException.class, () -> config.requireSection("a"));
        final XiniMissingKeyException absent = assertThrows(
                XiniMissingKeyException.class, () -> config.requireSection("nope"));
        assertAll(
                () -> assertThat(config.requireSection("s")).isEqualTo(config.section("s")),
                () -> assertThat(keyView.exists()).isFalse(),
                () -> assertThat(keyView.isEmpty()).isTrue(),
                () -> assertThat(keyView.has("")).isFalse(),
                () -> assertThat(keyView.keys()).isEmpty(),
                () -> assertThat(key.code()).isEqualTo("XINI5000"),
                () -> assertThat(key.path()).isEqualTo(XiniPath.of("a")),
                () -> assertThat(key.suggestion()).isNull(),
                () -> assertThat(key.getMessage()).contains("`a` is a key, not a section; read it with a getter"),
                () -> assertThat(absent.code()).isEqualTo("XINI5000"),
                () -> assertThat(absent.path()).isEqualTo(XiniPath.of("nope")),
                () -> assertThat(absent.suggestion()).isNull(),
                () -> assertThat(absent.getMessage())
                        .contains("no header names `nope` and no key lies below it"));
    }

    @Test
    void requiringASectionDoesNotMisdescribeAValuelessXiniDeclarationAsAKey() {
        final XiniConfig config = Xini.parse("#xini 1\n[s]\nlog: path?\n");
        final XiniMissingKeyException exception = assertThrows(
                XiniMissingKeyException.class, () -> config.requireSection("s.log"));
        assertAll(
                () -> assertThat(config.section("s").findValue("log")).isNull(),
                () -> assertThat(exception.getMessage()).contains("no header names `s.log` and no key lies below it"),
                () -> assertThat(exception.getMessage()).doesNotContain("is a key, not a section")
                        .doesNotContain("read it with a getter"));
    }

    @Test
    void segmentPrefixesDoNotCreateSections() {
        final XiniConfig config = Xini.parse("#xini 1\nserver.port = 1\nab.c = 2\na-b = 3\n");
        assertAll(
                () -> assertThat(config.section("serv").exists()).isFalse(),
                () -> assertThat(config.section("serv").keys()).isEmpty(),
                () -> assertThat(config.section("a").exists()).isFalse(),
                () -> assertThat(config.section("a").keys()).isEmpty());
    }

    @Test
    void opaqueIniSectionNamesUseQuotedCanonicalPaths() {
        final XiniConfig opaque = Xini.load(XiniSource.text("app.ini", "[server.tls]\ncert = a.pem\n"));
        final XiniSection parsed = opaque.section("\"server.tls\"");
        final XiniSection literal = opaque.section(XiniPath.of("server.tls"));
        final XiniConfig separated = Xini.loader().iniSectionSeparator('.')
                .load(XiniSource.text("app.ini", "[server.tls]\ncert = a.pem\n"));
        assertAll(
                () -> assertThat(opaque.keys()).containsExactly("\"server.tls\".cert"),
                () -> assertThat(opaque.section("server").exists()).isFalse(),
                () -> assertThat(literal.getString("cert")).isEqualTo("a.pem"),
                () -> assertThat(parsed).isEqualTo(literal),
                () -> assertThat(parsed.name()).isEqualTo("server.tls"),
                () -> assertThat(parsed.path().toString()).isEqualTo("\"server.tls\""),
                () -> assertThat(separated.keys()).containsExactly("server.tls.cert"));
    }

    @Test
    void relativeGettersCoverStrictGenericUntypedEntryAndLenientForms() {
        final XiniConfig config = Xini.parse("""
                #xini 1
                [s]
                text = "value"
                count = 4
                values = [1, 2]
                loose = "007"
                "nested.value" = "opaque"
                """
        );
        final XiniSection section = config.section("s");
        final XiniEntry entry = section.entry("count");
        final XiniValue value = section.getValue("count");
        assertAll(
                () -> assertThat(section.getString("text")).isEqualTo("value"),
                () -> assertThat(section.getInt("count")).isEqualTo(4),
                () -> assertThat(section.getList("values", Integer.class)).containsExactly(1, 2),
                () -> assertThat(value.toJava()).isEqualTo(4),
                () -> assertThat(entry.path()).isEqualTo(XiniPath.of("s", "count")),
                () -> assertThat(section.get(XiniPath.of("count"), Integer.class)).isEqualTo(4),
                () -> assertThat(section.lenient().getInt("loose")).isEqualTo(7),
                () -> assertThat(section.getString("\"nested.value\"")).isEqualTo("opaque"));
    }

    @Test
    void typedFailuresNameAbsolutePathAndRelativeCall() {
        final XiniConfig config = Xini.parse("#xini 1\n[s]\np = \"x\"\n");
        final XiniTypeException viewFailure = assertThrows(
                XiniTypeException.class, () -> config.section("s").getInt("p"));
        final XiniTypeException rootFailure = assertThrows(
                XiniTypeException.class, () -> config.getInt("s.p"));
        assertAll(
                () -> assertThat(viewFailure.code()).isEqualTo("XINI5001"),
                () -> assertThat(viewFailure.path()).isEqualTo(XiniPath.of("s", "p")),
                () -> assertThat(viewFailure.getMessage()).contains("`s.p`")
                        .contains("read by getInt(\"p\") on section `s`"),
                () -> assertThat(rootFailure.getMessage()).contains("read by getInt(\"s.p\")")
                        .doesNotContain("on section"));
    }

    @Test
    void unicodeNormalizesAndDescriptionsStayBoundedAndSingleLine() {
        final XiniConfig config = Xini.parse("#xini 1\n[server]\nk = 1\n");
        final XiniSection server = config.section("server");
        final XiniSection longName = config.section(XiniPath.of("x".repeat(10_000)));
        final XiniSection lineName = config.section(XiniPath.of("a\nb"));
        assertAll(
                () -> assertThat(config.section("é")).isEqualTo(config.section("é")),
                () -> assertThat(config.section(XiniPath.of("😀")).path().toString()).isEqualTo("\"😀\""),
                () -> assertThat(server.toString()).startsWith("XiniSection[server in mem:/"),
                () -> assertThat(server.toString()).doesNotContain("\n").doesNotContain("\r"),
                () -> assertThat(longName.toString()).hasSizeLessThan(600),
                () -> assertThat(lineName.toString()).contains("\\n").doesNotContain("\n").doesNotContain("\r"));
    }

    @Test
    void pathDepthLimitAppliesAfterResolution() {
        final String[] names = new String[XiniPath.MAX_LENGTH];
        Arrays.fill(names, "a");
        final XiniSection limit = Xini.parse("").section(XiniPath.of(names));
        assertAll(
                () -> assertThat(limit.exists()).isFalse(),
                () -> assertThat(limit.keys()).isEmpty(),
                () -> assertThatThrownBy(() -> limit.getString("x"))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("a path has at most 1024 segments, got 1025"),
                () -> assertThatThrownBy(() -> limit.section("x"))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("a path has at most 1024 segments, got 1025"));
    }

    @Test
    void malformedPathsAreRejectedRelativeToViews() {
        final XiniSection view = Xini.parse("#xini 1\n[a]\nk = 1\n").section("a");
        assertAll(
                () -> assertThatThrownBy(() -> view.section("a..b"))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("malformed path at offset 2: empty segment"),
                () -> assertThatThrownBy(() -> view.getInt("a..b"))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("malformed path at offset 2: empty segment"));
    }

    @Test
    void sectionIdentityCombinesRootIdentityAndAbsolutePath() {
        final XiniConfig config = Xini.parse("#xini 1\n[a.b]\nk = 1\n");
        final XiniSection chained = config.section("a").section("b");
        final XiniSection direct = config.section("a.b");
        assertAll(
                () -> assertThat(chained).isEqualTo(direct),
                () -> assertThat(chained.hashCode()).isEqualTo(direct.hashCode()),
                () -> assertThat(config.section("a")).isNotEqualTo(config.snapshot().section("a")),
                () -> assertSame(config, config.section("")),
                () -> assertSame(chained, chained.section("")));
    }

    @Test
    void chainedViewsRetainOnlyTheRootStateSource() {
        final String path = String.join(".", java.util.Collections.nCopies(1_000, "s"));
        final SnapshotView snapshot = TextModeStates.pathDepth(
                "deep.xini", "#xini 1\n" + path + ".k = 1\n", 1_001);
        final XiniConfig config = new LiveConfig(snapshot.state());
        XiniSection view = config;
        for (int depth = 0; depth < 1_000; depth++) {
            view = view.section("s");
        }
        final XiniSection deepest = view;
        assertAll(
                () -> assertThat(deepest.getInt("k")).isEqualTo(1),
                () -> assertSame(config, ((ReadView) deepest).root()));
    }

    @Test
    void distinctPathsHaveDistinctExpectedHashes() {
        final XiniConfig config = Xini.parse("");
        final HashSet<Integer> hashes = new HashSet<>();
        XiniSection view = config;
        for (int depth = 0; depth < 100; depth++) {
            view = view.section("a");
            hashes.add(view.hashCode());
        }
        assertThat(hashes).hasSize(100);
    }
}
