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

package de.splatgames.aether.xini.model.document;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.support.ProcessorTime;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import de.splatgames.aether.xini.syntax.view.FileView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies which written names of one document the model treats as one name.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DocumentNamesTest {

    @Test
    @DisplayName("configparser keys become lower case and sections keep their spelling")
    void configparserNames() {
        final DocumentNames names = names("[Server]\nPORT = 1\n", XiniProfile.CONFIGPARSER, -1);
        final XiniPath section = XiniPath.of("Server");

        assertAll(
                () -> assertThat(names.key(section, XiniPath.of("PORT"))).isEqualTo(XiniPath.of("port")),
                () -> assertThat(names.key(section, XiniPath.of("Straße"))).isEqualTo(XiniPath.of("straße")),
                () -> assertThat(names.key(section, XiniPath.of("A.B"))).isEqualTo(XiniPath.of("a.b")),
                () -> assertThat(names.key(section, XiniPath.of("Unknown"))).isEqualTo(XiniPath.of("unknown")),
                () -> assertThat(names.section(XiniPath.of("SERVER"))).isEqualTo(XiniPath.of("SERVER")));
    }

    @Test
    @DisplayName("windows names take their first spelling in the file")
    void windowsFirstSpelling() {
        final DocumentNames names = names(
                "TOP = 0\n[]\nTop = 1\ntop = 2\n[Server]\nPort = 1\nport = 2\nNew = 4\n[other]\nPORT = 2\n"
                        + "[SERVER]\nport = 3\nNEW = 4\nLast = 1\n",
                XiniProfile.WINDOWS, -1);
        final XiniPath server = XiniPath.of("Server");

        assertAll(
                () -> assertThat(names.section(XiniPath.of("SERVER"))).isEqualTo(server),
                () -> assertThat(names.key(XiniPath.root(), XiniPath.of("tOP"))).isEqualTo(XiniPath.of("Top")),
                () -> assertThat(names.key(server, XiniPath.of("port"))).isEqualTo(XiniPath.of("Port")),
                () -> assertThat(names.key(XiniPath.of("SERVER"), XiniPath.of("port")))
                        .isEqualTo(XiniPath.of("Port")),
                () -> assertThat(names.key(server, XiniPath.of("new"))).isEqualTo(XiniPath.of("New")),
                () -> assertThat(names.key(server, XiniPath.of("LAST"))).isEqualTo(XiniPath.of("LAST")),
                () -> assertThat(names.key(XiniPath.of("other"), XiniPath.of("Port")))
                        .isEqualTo(XiniPath.of("PORT")));
    }

    @Test
    @DisplayName("windows ignores leading entries and every section that repeats a whole name")
    void windowsIgnoredSections() {
        final String text = "a = 0\n[]\nb = 0\n[a.b]\n[A]\n[A.B] x\n[ ]\n[a\n[c]\n";
        final XiniLanguage language = XiniLanguage.ini(XiniParseOptions.defaults().withProfile(XiniProfile.WINDOWS));
        final FileView view = view(text, language);

        assertThat(defining(view, language, -1)).containsExactly("", "a.b", "A", "c");
        assertThat(defining(view, language, '.')).containsExactly("", "a.b", "A", "c");
        assertThat(DocumentNames.of(view, language, -1, Cancellation.NONE).defines(view.rootSection())).isFalse();
    }

    @Test
    @DisplayName("every section counts under the other profiles and at the XINI level")
    void otherProfilesIgnoreNoSection() {
        for (final XiniLanguage language : List.of(XiniLanguage.ini(),
                XiniLanguage.ini(XiniParseOptions.defaults().withProfile(XiniProfile.CONFIGPARSER)),
                XiniLanguage.xini(XiniParseOptions.defaults().withProfile(XiniProfile.WINDOWS)))) {
            final FileView view = view("a = 0\n[s]\nb = 0\n[s]\nc = 0\n", language);

            assertThat(defining(view, language, -1)).hasSize(2);
            assertThat(DocumentNames.of(view, language, -1, Cancellation.NONE).defines(view.rootSection())).isTrue();
        }
    }

    @Test
    @DisplayName("windows returns a name the file does not contain as it is")
    void windowsUnknownNames() {
        final DocumentNames names = names("[Server]\nPort = 1\n", XiniProfile.WINDOWS, '.');
        final XiniPath unknown = XiniPath.of("CLIENT");
        final XiniPath key = XiniPath.of("PORT");

        assertAll(
                () -> assertThat(names.section(unknown)).isSameAs(unknown),
                () -> assertThat(names.key(unknown, key)).isSameAs(key),
                () -> assertThat(names.key(XiniPath.root(), key)).isSameAs(key),
                () -> assertThat(names.section(XiniPath.of("SERVER", "Http")))
                        .isEqualTo(XiniPath.of("Server", "Http")));
    }

    @Test
    @DisplayName("a section separator gives one tree for differently spelled parents")
    void separatorBuildsOneTree() {
        final DocumentNames names = names("[Server.A]\nx = 1\n[server.b]\ny = 2\n[SERVER]\nz = 3\n",
                XiniProfile.WINDOWS, '.');
        final DocumentNames opaque = names("[Server.A]\nx = 1\n[server.b]\ny = 2\n", XiniProfile.WINDOWS, -1);

        assertAll(
                () -> assertThat(names.section(XiniPath.of("server", "b"))).isEqualTo(XiniPath.of("Server", "b")),
                () -> assertThat(names.section(XiniPath.of("SERVER"))).isEqualTo(XiniPath.of("Server")),
                () -> assertThat(names.section(XiniPath.of("SERVER", "a"))).isEqualTo(XiniPath.of("Server", "A")),
                () -> assertThat(opaque.section(XiniPath.of("server.b"))).isEqualTo(XiniPath.of("server.b")));
    }

    @Test
    @DisplayName("mapping a mapped name changes nothing and two mappings of one document agree")
    void mappingIsStable() {
        final String text = "[Sect]\nKey = 1\n[SECT]\nKEY = 2\n";
        for (final XiniProfile profile : XiniProfile.values()) {
            final DocumentNames first = names(text, profile, -1);
            final DocumentNames second = names(text, profile, -1);
            final XiniPath section = first.section(XiniPath.of("SECT"));
            final XiniPath key = first.key(section, XiniPath.of("KEY"));

            assertAll(profile.id(),
                    () -> assertThat(first.section(section)).isSameAs(section),
                    () -> assertThat(first.key(section, key)).isSameAs(key),
                    () -> assertThat(second.section(XiniPath.of("SECT"))).isEqualTo(section),
                    () -> assertThat(second.key(XiniPath.of("SECT"), XiniPath.of("KEY"))).isEqualTo(key));
        }
    }

    @Test
    @DisplayName("the reference profile and the XINI level return their argument")
    void referenceNamesStandForThemselves() {
        final DocumentNames reference = names("[S]\nKey = 1\n[s]\nkey = 2\n", XiniProfile.INI_1, -1);
        final XiniLanguage xini = XiniLanguage.xini(
                XiniParseOptions.defaults().withProfile(XiniProfile.WINDOWS));
        final DocumentNames extended = DocumentNames.of(view("#xini 1\n[S]\nKey = 1\n[s]\nkey = 2\n", xini), xini,
                -1, Cancellation.NONE);
        final XiniPath section = XiniPath.of("s");
        final XiniPath key = XiniPath.of("key");

        assertAll(
                () -> assertThat(reference.section(section)).isSameAs(section),
                () -> assertThat(reference.key(section, key)).isSameAs(key),
                () -> assertThat(extended.section(section)).isSameAs(section),
                () -> assertThat(extended.key(section, key)).isSameAs(key));
    }

    @Test
    @DisplayName("names the loader cannot read set no spelling")
    void unreadableNamesAreSkipped() {
        final String deep = "[A" + ".A".repeat(1_100) + "]\nKEY = 1\n[a]\nkey = 2\n";
        final DocumentNames tooDeep = names(deep, XiniProfile.WINDOWS, '.');
        final DocumentNames surrogate = names("[S\uD800]\nA = 1\n[ok]\nK\uDC00 = 1\nkey = 2\nKEY = 3\n",
                XiniProfile.WINDOWS, -1);
        final DocumentNames recovered = names("[]\nKey = 1\n[\nOther = 1\n[Open\nX = 1\n]\n", XiniProfile.WINDOWS, -1);

        assertAll(
                () -> assertThat(tooDeep.section(XiniPath.of("A"))).isEqualTo(XiniPath.of("a")),
                () -> assertThat(tooDeep.key(XiniPath.of("a"), XiniPath.of("KEY"))).isEqualTo(XiniPath.of("key")),
                () -> assertThat(surrogate.key(XiniPath.of("OK"), XiniPath.of("KEY"))).isEqualTo(XiniPath.of("key")),
                () -> assertThat(recovered.key(XiniPath.root(), XiniPath.of("KEY"))).isEqualTo(XiniPath.of("Key")));
    }

    @Test
    @DisplayName("an empty file gives names that return their argument")
    void emptyFile() {
        final DocumentNames names = names("", XiniProfile.WINDOWS, -1);
        final XiniPath path = XiniPath.of("Any");

        assertAll(
                () -> assertThat(names.section(path)).isSameAs(path),
                () -> assertThat(names.section(XiniPath.root())).isSameAs(XiniPath.root()),
                () -> assertThat(names.key(XiniPath.root(), path)).isSameAs(path),
                () -> assertThat(names.key(path, XiniPath.root())).isSameAs(XiniPath.root()));
    }

    @Test
    @DisplayName("missing arguments and invalid separators are rejected")
    void rejectsInvalidArguments() {
        final XiniLanguage language = XiniLanguage.ini();
        final FileView view = view("a = 1\n", language);
        final DocumentNames names = DocumentNames.of(view, language, -1, Cancellation.NONE);

        assertAll(
                () -> assertThatThrownBy(() -> DocumentNames.of(null, language, -1, Cancellation.NONE))
                        .isInstanceOf(NullPointerException.class).hasMessage("view"),
                () -> assertThatThrownBy(() -> DocumentNames.of(view, null, -1, Cancellation.NONE))
                        .isInstanceOf(NullPointerException.class).hasMessage("language"),
                () -> assertThatThrownBy(() -> DocumentNames.of(view, language, -1, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("cancellation"),
                () -> assertThatThrownBy(() -> DocumentNames.of(view, language, ' ', Cancellation.NONE))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> names.defines(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("section"),
                () -> assertThatThrownBy(() -> names.section(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("written"),
                () -> assertThatThrownBy(() -> names.key(null, XiniPath.of("a")))
                        .isInstanceOf(NullPointerException.class).hasMessage("section"),
                () -> assertThatThrownBy(() -> names.key(XiniPath.root(), null))
                        .isInstanceOf(NullPointerException.class).hasMessage("written"));
    }

    @Test
    @DisplayName("cancellation stops the walk before and inside a long section")
    void cancellationStopsTheWalk() {
        final XiniLanguage language = XiniLanguage.ini(
                XiniParseOptions.defaults().withProfile(XiniProfile.WINDOWS));
        final FileView view = view("[s]\n" + "k = 1\n".repeat(5_000), language);
        final AtomicInteger polls = new AtomicInteger();

        assertAll(
                () -> assertThatThrownBy(() -> DocumentNames.of(view, language, -1, () -> true))
                        .isInstanceOf(CancelledException.class),
                () -> assertThatThrownBy(() -> DocumentNames.of(view, language, -1,
                        () -> polls.incrementAndGet() >= 5))
                        .isInstanceOf(CancelledException.class));
    }

    @Test
    @DisplayName("one hundred thousand keys in one section are mapped in linear time")
    void manyKeys() {
        final StringBuilder text = new StringBuilder("[s]\n");
        for (int index = 0; index < 100_000; index++) {
            text.append("Key").append(index).append(" = 1\n");
        }

        ProcessorTime.within(Duration.ofSeconds(30), () -> {
            final DocumentNames names = names(text.toString(), XiniProfile.WINDOWS, -1);

            assertThat(names.key(XiniPath.of("S"), XiniPath.of("KEY99999"))).isEqualTo(XiniPath.of("Key99999"));
        });
    }

    /**
     * Returns the names of the headers whose sections define something.
     *
     * @param view parsed file
     * @param language language of the file
     * @param separator section-name separator or {@code -1}
     * @return header names in source order, empty for a header without a name
     */
    @NotNull
    private static List<String> defining(@NotNull final FileView view, @NotNull final XiniLanguage language,
                                         final int separator) {
        final DocumentNames names = DocumentNames.of(view, language, separator, Cancellation.NONE);
        return view.sections().stream().filter(names::defines)
                .map(section -> Objects.requireNonNullElse(section.name(), "")).toList();
    }

    /**
     * Parses INI text under one profile and reads its names.
     *
     * @param text INI text
     * @param profile INI profile
     * @param separator section-name separator or {@code -1}
     * @return name mapping of the text
     */
    @NotNull
    private static DocumentNames names(@NotNull final String text, @NotNull final XiniProfile profile,
                                       final int separator) {
        final XiniLanguage language = XiniLanguage.ini(XiniParseOptions.defaults().withProfile(profile));
        return DocumentNames.of(view(text, language), language, separator, Cancellation.NONE);
    }

    /**
     * Parses text to its typed root view.
     *
     * @param text source text
     * @param language language to parse with
     * @return root view
     */
    @NotNull
    private static FileView view(@NotNull final String text, @NotNull final XiniLanguage language) {
        return new FileView(language.parse(SourceUnit.standalone(SourceText.of("app.ini", text))).tree().root());
    }
}
