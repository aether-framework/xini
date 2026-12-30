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
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.load.XiniSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests the presence predicates and string getter triad.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniSectionTest {

    @Test
    void presenceAndTriadDistinguishSectionsValuelessKeysAndAbsence() {
        final XiniConfig config = Xini.load(XiniSource.text("app.ini",
                "top = 1\n[server]\nhost = example.org\nflag\n[server.tls]\ncert = c\n"));
        assertAll(
                () -> assertThat(config.has("")).isTrue(),
                () -> assertThat(config.has("top")).isTrue(),
                () -> assertThat(config.hasKey("top")).isTrue(),
                () -> assertThat(config.hasSection("top")).isFalse(),
                () -> assertThat(config.hasSection("")).isTrue(),
                () -> assertThat(config.hasKey("")).isFalse(),
                () -> assertThat(config.has("server")).isTrue(),
                () -> assertThat(config.hasSection("server")).isTrue(),
                () -> assertThat(config.hasKey("server")).isFalse(),
                () -> assertThat(config.has("server.host")).isTrue(),
                () -> assertThat(config.hasKey("server.host")).isTrue(),
                () -> assertThat(config.hasSection("server.host")).isFalse(),
                () -> assertThat(config.has("server.flag")).isTrue(),
                () -> assertThat(config.hasKey("server.flag")).isFalse(),
                () -> assertThat(config.findString("server.flag")).isEmpty(),
                () -> assertThat(config.getString("server.flag", "fallback")).isEmpty(),
                () -> assertThat(config.has("server.tls")).isFalse(),
                () -> assertThat(config.hasSection("\"server.tls\"")).isTrue(),
                () -> assertThat(config.hasKey("\"server.tls\".cert")).isTrue(),
                () -> assertThat(config.findString("absent")).isNull(),
                () -> assertThat(config.getString("absent", "fallback")).isEqualTo("fallback"));
    }

    @Test
    void declaredPathHasDecodedStringViewAndOptionalDeclarationIsAbsent() {
        final XiniConfig config = Xini.load(XiniSource.text("app.xini", """
                #xini 1
                path: path = 'C:\\x'
                optional: path?
                """));
        assertAll(
                () -> assertThat(config.getString("path")).isEqualTo("C:\\x"),
                () -> assertThat(config.findString("optional")).isNull(),
                () -> assertThat(config.getString("optional", "fallback")).isEqualTo("fallback"));
    }

    @Test
    void missingKeyNamesASimilarKeyAndSections() {
        final XiniConfig config = Xini.load(XiniSource.text("app.xini", "[server]\nhost = localhost\n"));
        assertThatThrownBy(() -> config.getString("server.hots"))
                .isInstanceOf(XiniMissingKeyException.class)
                .satisfies(exception -> assertThat(((XiniMissingKeyException) exception).suggestion())
                        .isEqualTo("server.host"))
                .hasMessageContaining("mem:/app.xini:2:1");
        assertThatThrownBy(() -> config.getString("server")).isInstanceOf(XiniMissingKeyException.class)
                .hasMessageContaining("`server` is a section");
        assertThatThrownBy(() -> config.getString("")).isInstanceOf(XiniMissingKeyException.class)
                .hasMessageContaining("the empty path names the configuration itself");
    }

    @Test
    void dottedIniSectionsSuggestTheQuotedPath() {
        final XiniConfig config = Xini.load(XiniSource.text("app.ini", "[server.tls]\ncert = c\n"));
        final XiniMissingKeyException exception = assertThrows(
                XiniMissingKeyException.class, () -> config.getString("server.tls.cert"));
        assertAll(
                () -> assertThat(exception.code()).isEqualTo("XINI5000"),
                () -> assertThat(exception.suggestion()).isEqualTo("\"server.tls\".cert"));
    }

    @Test
    void unrelatedAndLongMissingPathsAreSafe() {
        final XiniConfig config = Xini.parse("server.host = localhost\n");
        final XiniMissingKeyException unrelated = assertThrows(
                XiniMissingKeyException.class, () -> config.getString("database.port"));
        assertThat(unrelated.suggestion()).isNull();
        final String path = "x".repeat(300);
        final XiniMissingKeyException longPath = assertThrows(
                XiniMissingKeyException.class, () -> config.getString(path));
        assertThat(longPath.path().toString()).isEqualTo(path);
        assertThat(longPath.getMessage()).contains("x".repeat(60) + "...").doesNotContain("x".repeat(61));
    }

    @Test
    void malformedPathsAndNullFallbackAreApiMisuse() {
        final XiniConfig config = Xini.parse("a = b\n");
        final String[] malformed = {"a..b", "a.\"b"};
        for (final String path : malformed) {
            assertAll(
                    () -> assertThatThrownBy(() -> config.has(path)).isInstanceOf(IllegalArgumentException.class),
                    () -> assertThatThrownBy(() -> config.hasKey(path)).isInstanceOf(IllegalArgumentException.class),
                    () -> assertThatThrownBy(() -> config.hasSection(path)).isInstanceOf(
                            IllegalArgumentException.class),
                    () -> assertThatThrownBy(() -> config.getString(path)).isInstanceOf(
                            IllegalArgumentException.class),
                    () -> assertThatThrownBy(() -> config.getString(path, "x")).isInstanceOf(
                            IllegalArgumentException.class),
                    () -> assertThatThrownBy(() -> config.findString(path)).isInstanceOf(
                            IllegalArgumentException.class));
        }
        assertThatThrownBy(() -> config.getString("a", null)).isInstanceOf(NullPointerException.class)
                .hasMessage("fallback");
    }

    @Test
    void preservesUnicodeAndMixedLineEndings() {
        final String marker = "😀é界";
        final XiniConfig config = Xini.parse("a = one\rb = two\r\nc = " + marker + "\n");
        assertAll(
                () -> assertThat(config.getString("a")).isEqualTo("one"),
                () -> assertThat(config.getString("b")).isEqualTo("two"),
                () -> assertThat(config.getString("c")).isEqualTo(marker));
    }

    @Test
    @DisplayName("bind with a path and options reads the subsection with those options")
    void bindWithPathAndOptionsReadsTheSubsection() {
        final XiniConfig config = Xini.parse("#xini 1\n[server]\nhost = a\nprot = 1\n");
        final BindOptions defaults = BindOptions.defaults();

        assertAll(
                () -> assertThat(config.bind("server", HostOnly.class, defaults.ignoreUnknownKeys()).host())
                        .isEqualTo("a"),
                () -> assertThatThrownBy(() -> config.bind("server", HostOnly.class, defaults))
                        .isInstanceOfSatisfying(XiniBindException.class,
                                failure -> assertThat(failure.code()).isEqualTo("XINI5053")),
                () -> assertThatThrownBy(() -> config.bind("absent", HostOnly.class, defaults))
                        .isInstanceOfSatisfying(XiniBindException.class,
                                failure -> assertThat(failure.code()).isEqualTo("XINI5051")),
                () -> assertThatThrownBy(() -> config.bind("server", HostOnly.class, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("options"),
                () -> assertThatThrownBy(() -> config.bind("..", null, defaults))
                        .isInstanceOf(NullPointerException.class).hasMessage("type"),
                () -> assertThatThrownBy(() -> config.bind(null, HostOnly.class, defaults))
                        .isInstanceOf(NullPointerException.class).hasMessage("path"));
    }

    /**
     * Binding target with one component.
     *
     * @param host host name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record HostOnly(@NotNull String host) {
    }
}
