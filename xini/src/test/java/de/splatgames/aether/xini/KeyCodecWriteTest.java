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

import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniNode;
import de.splatgames.aether.xini.bind.XiniNodeWriter;
import de.splatgames.aether.xini.edit.XiniEditResult;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.read.XiniRender;
import de.splatgames.aether.xini.schema.XiniKey;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins how {@code set(XiniKey, value)} writes through codecs that throw and codecs that write keys.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class KeyCodecWriteTest {

    /**
     * Text that must not appear in any view of a secret.
     */
    private static final String MARKER = "987654321";

    /**
     * Server settings of mixed field types.
     *
     * @param host host name
     * @param port port number
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Server(@NotNull String host, int port) {
    }

    /**
     * Codec writing a server as two keys.
     */
    private static final XiniCodec<Server> SERVER = new XiniCodec<>() {
        /*
         * Reads the two keys.
         */
        @SuppressWarnings("RequireJavadocPresent")
        @NotNull
        @Override
        public Server decode(@NotNull final XiniNode node) {
            return new Server(node.section().getString("host"), node.section().getInt("port"));
        }

        /*
         * Writes the two keys.
         */
        @SuppressWarnings("RequireJavadocPresent")
        @Override
        public void encode(@NotNull final Server value, @NotNull final XiniNodeWriter out) {
            out.set("host", value.host()).set("port", value.port());
        }
    };

    /**
     * Codec writing nested keys.
     */
    private static final XiniCodec<Server> NESTED = new XiniCodec<>() {
        /*
         * Reads the nested keys.
         */
        @SuppressWarnings("RequireJavadocPresent")
        @NotNull
        @Override
        public Server decode(@NotNull final XiniNode node) {
            return new Server(node.section().getString("net.host"), node.section().getInt("net.port"));
        }

        /*
         * Writes the nested keys through a child codec.
         */
        @SuppressWarnings("RequireJavadocPresent")
        @Override
        public void encode(@NotNull final Server value, @NotNull final XiniNodeWriter out) {
            out.set("net", value, SERVER);
        }
    };

    /**
     * Codec that throws with the value in its message.
     */
    private static final XiniCodec<String> THROWING = new XiniCodec<>() {
        /*
         * Reads a string.
         */
        @SuppressWarnings("RequireJavadocPresent")
        @NotNull
        @Override
        public String decode(@NotNull final XiniNode node) {
            return node.value().toString();
        }

        /*
         * Refuses every value and quotes it.
         */
        @SuppressWarnings("RequireJavadocPresent")
        @Override
        public void encode(@NotNull final String value, @NotNull final XiniNodeWriter out) {
            throw new IllegalStateException("cannot write " + value);
        }
    };

    @Test
    @DisplayName("a codec that throws is XINI5061, shows its reason for an open key and keeps it as the cause")
    void aThrowingCodecIsRefusedForAnOpenKey() {
        final XiniConfig config = Xini.parse("#xini 1\nname = \"a\"\n");
        final XiniKey<String> key = XiniKey.of("name", THROWING);
        final XiniTypeException failure = assertThrows(XiniTypeException.class, () -> config.set(key, "bee"));
        assertAll(
                () -> assertThat(failure.code()).isEqualTo("XINI5061"),
                () -> assertThat(failure.render()).contains("cannot write bee"),
                () -> assertThat(failure.getCause()).isInstanceOf(IllegalStateException.class),
                () -> assertThat(config.getString("name")).isEqualTo("a"),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("a codec that throws with the value shows nothing of it for a secret key, also inside edit")
    void aThrowingCodecShowsNothingForASecretKey() {
        final XiniConfig config = Xini.parse("#xini 1\nsecret token = \"a\"\n");
        final XiniKey<String> key = XiniKey.of("token", THROWING);
        final List<Object> views = new ArrayList<>();
        final XiniTypeException direct = assertThrows(XiniTypeException.class, () -> config.set(key, MARKER));
        views.add(direct.getMessage());
        views.add(direct.render());
        views.add(direct.getCause());
        views.add(direct.code());
        final XiniTypeException[] inside = new XiniTypeException[1];
        final XiniEditResult result = config.tryEdit(transaction -> {
            try {
                transaction.set(key, MARKER);
            } catch (final XiniTypeException failure) {
                inside[0] = failure;
                throw failure;
            }
        });
        views.add(result);
        views.add(result.render(XiniRender.plain()));
        views.add(inside[0].getMessage());
        views.add(inside[0].render());
        views.add(inside[0].getCause());
        assertAll(
                () -> assertThat(direct.code()).isEqualTo("XINI5061"),
                () -> assertThat(inside[0].code()).isEqualTo("XINI5061"),
                () -> assertThat(direct.getCause()).isNull(),
                () -> assertThat(direct.render()).contains("the reason is not shown because the value is secret"),
                () -> assertThat(views.toString()).doesNotContain(MARKER),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("a codec that writes keys sets them below a section path and adds no map value beside it")
    void aKeysCodecSetsTheKeysOfASection() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini",
                "#xini 1\n[server]\nhost = \"old\"\nport = 80\nother = 1\n"));
        final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
        config.set(XiniKey.of("server", SERVER), new Server("new", 8080));
        config.save();
        final String text = files.text("app.xini");
        final XiniConfig again = Xini.load(XiniSource.memory(files, "app.xini"));
        assertAll(
                () -> assertThat(config.getString("server.host")).isEqualTo("new"),
                () -> assertThat(config.getInt("server.port")).isEqualTo(8080),
                () -> assertThat(config.getInt("server.other")).isEqualTo(1),
                () -> assertThat(text).doesNotContain("server =").doesNotContain("{"),
                () -> assertThat(again.getString("server.host")).isEqualTo("new"),
                () -> assertThat(again.get("server", SERVER)).isEqualTo(new Server("new", 8080)),
                () -> assertThat(again.getInt("server.other")).isEqualTo(1));
    }

    @Test
    @DisplayName("nested keys of a codec are set recursively, each with its own type")
    void nestedKeysAreSetRecursively() {
        final XiniConfig config = Xini.parse("#xini 1\n[app]\nname = \"x\"\n");
        config.set(XiniKey.of("app", NESTED), new Server("h", 9));
        assertAll(
                () -> assertThat(config.getString("app.net.host")).isEqualTo("h"),
                () -> assertThat(config.getInt("app.net.port")).isEqualTo(9),
                () -> assertThat(config.getString("app.name")).isEqualTo("x"));
    }

    @Test
    @DisplayName("keys written to a path that holds a plain value are XINI4001 and nothing changes")
    void keysOnAPlainValueAreRefused() {
        final XiniConfig config = Xini.parse("#xini 1\nserver = 1\n");
        final XiniTypeException failure = assertThrows(XiniTypeException.class,
                () -> config.set(XiniKey.of("server", SERVER), new Server("new", 8080)));
        assertAll(
                () -> assertThat(failure.code()).isEqualTo("XINI4001"),
                () -> assertThat(config.getInt("server")).isEqualTo(1),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("a refused read back of written keys leaves the earlier keys of the value unwritten, also in edit")
    void aRefusedKeysWriteLeavesNothing() {
        final XiniConfig config = Xini.parse("#xini 1\n[server]\nhost = \"old\"\nport = 80\n");
        final XiniCodec<Server> disagreeing = new XiniCodec<>() {
            /*
             * Reads a key nobody wrote.
             */
            @SuppressWarnings("RequireJavadocPresent")
            @NotNull
            @Override
            public Server decode(@NotNull final XiniNode node) {
                return new Server(node.section().getString("missing"), 1);
            }

            /*
             * Writes two keys.
             */
            @SuppressWarnings("RequireJavadocPresent")
            @Override
            public void encode(@NotNull final Server value, @NotNull final XiniNodeWriter out) {
                out.set("host", value.host()).set("port", value.port());
            }
        };
        final XiniTypeException failure = assertThrows(XiniTypeException.class,
                () -> config.edit(transaction -> {
                    try {
                        transaction.set(XiniKey.of("server", disagreeing), new Server("new", 1));
                    } catch (final XiniTypeException refused) {
                        assertThat(transaction.getString("server.host")).isEqualTo("old");
                        throw refused;
                    }
                }));
        assertAll(
                () -> assertThat(failure.code()).isEqualTo("XINI5061"),
                () -> assertThat(config.getString("server.host")).isEqualTo("old"),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }
}
