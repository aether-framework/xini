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
import de.splatgames.aether.xini.model.document.DocumentNames;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import de.splatgames.aether.xini.syntax.view.FileView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies generated item names and their parser-backed read-back check.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ItemNamesTest {

    @ParameterizedTest
    @DisplayName("XINI segment spellings round-trip decoded names")
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            `a`|`a`
            `a-b`|`a-b`
            `1a`|`1a`
            `a b`|`"a b"`
            `a.b`|`"a.b"`
            `q"t`|`"q\\\"t"`
            `true`|`true`
            `read-only`|`read-only`
            `a\\b`|`"a\\\\b"`
            `😀`|`"😀"`
            """)
    void spellsXiniSegments(@org.jetbrains.annotations.NotNull final String name,
                            @org.jetbrains.annotations.NotNull final String expected) {
        assertThat(ItemNames.key(name, XiniLevel.XINI)).isEqualTo(expected);
    }

    @Test
    @DisplayName("INI keys stay opaque and section joins require a separator")
    void spellsIniNamesWithoutDottedInterpretation() {
        assertAll(
                () -> assertThat(ItemNames.key("a.b", XiniLevel.INI)).isEqualTo("a.b"),
                () -> assertThat(ItemNames.section(XiniPath.parse("a.b"), XiniLevel.INI, '.'))
                        .isEqualTo("a.b"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ItemNames.section(
                        XiniPath.parse("a.b"), XiniLevel.INI, XiniLoadOptions.NO_INI_SECTION_SEPARATOR))
                        .withMessage("a multi-segment INI section needs a separator"));
    }

    @ParameterizedTest
    @DisplayName("INI name read-back distinguishes exact and consumed spellings")
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            `plain`|`plain`|true
            ` a`|` a`|false
            `a `|`a `|false
            `a=b`|`a=b`|false
            `;a`|`;a`|false
            `#a`|`#a`|false
            `a]b`|`a]b`|true
            `a;b`|`a;b`|true
            `a.b`|`a.b`|true
            """)
    void selfChecksIniNames(@org.jetbrains.annotations.NotNull final String source,
                            @org.jetbrains.annotations.NotNull final String expected,
                            final boolean representable) {
        final XiniLanguage language = XiniLanguage.of(XiniLevel.INI, XiniParseOptions.defaults());
        assertThat(ItemNames.readsBack(null, source + "=1", XiniPath.of(), expected, language, names("", language),
                XiniLoadOptions.NO_INI_SECTION_SEPARATOR, XiniPath.MAX_LENGTH, Cancellation.NONE))
                .isEqualTo(representable);
    }

    @Test
    @DisplayName("generated XINI names read back to their decoded paths")
    void selfChecksXiniPaths() {
        final XiniLanguage language = XiniLanguage.of(XiniLevel.XINI, XiniParseOptions.defaults());
        assertThat(ItemNames.readsBack("[sec.\"a b\"]", "\"q.t\" = 1", XiniPath.parse("sec.\"a b\""),
                "q.t", language, names("", language), XiniLoadOptions.NO_INI_SECTION_SEPARATOR, XiniPath.MAX_LENGTH,
                Cancellation.NONE)).isTrue();
    }

    @ParameterizedTest
    @DisplayName("INI read-back uses the names of the target file")
    @CsvSource({
            "WINDOWS, Net, Port, true",
            "WINDOWS, Net, PORT, false",
            "WINDOWS, NET, Host, false",
            "WINDOWS, Other, PORT, true",
            "CONFIGPARSER, Net, port, true",
            "CONFIGPARSER, Net, Port, false",
            "INI_1, NET, PORT, true"
    })
    void readsBackWithTargetNames(@org.jetbrains.annotations.NotNull final XiniProfile profile,
                                  @org.jetbrains.annotations.NotNull final String section,
                                  @org.jetbrains.annotations.NotNull final String key, final boolean same) {
        final XiniLanguage language = XiniLanguage.of(XiniLevel.INI, XiniParseOptions.defaults().withProfile(profile));
        assertThat(ItemNames.readsBack('[' + section + ']', key + "=1", XiniPath.of(section), key, language,
                names("[Net]\nPort=1\n", language), XiniLoadOptions.NO_INI_SECTION_SEPARATOR, XiniPath.MAX_LENGTH,
                Cancellation.NONE)).isEqualTo(same);
    }

    @ParameterizedTest
    @DisplayName("a root key reads back below a header without a name only under the windows profile")
    @CsvSource({
            "WINDOWS, [], true",
            "WINDOWS, , false",
            "CONFIGPARSER, , false",
            "INI_1, , true"
    })
    void readsBackRootKeys(@org.jetbrains.annotations.NotNull final XiniProfile profile,
                           @org.jetbrains.annotations.Nullable final String header, final boolean same) {
        final XiniLanguage language = XiniLanguage.of(XiniLevel.INI, XiniParseOptions.defaults().withProfile(profile));
        assertThat(ItemNames.readsBack(header, "k=1", XiniPath.of(), "k", language, names("[]\na=1\n", language),
                XiniLoadOptions.NO_INI_SECTION_SEPARATOR, XiniPath.MAX_LENGTH, Cancellation.NONE)).isEqualTo(same);
    }

    @ParameterizedTest
    @DisplayName("the other profiles take no header for a root key")
    @CsvSource({"CONFIGPARSER", "INI_1"})
    void refusesRootHeader(@org.jetbrains.annotations.NotNull final XiniProfile profile) {
        final XiniLanguage language = XiniLanguage.of(XiniLevel.INI, XiniParseOptions.defaults().withProfile(profile));
        final DocumentNames names = names("", language);

        assertThatIllegalArgumentException().isThrownBy(() -> ItemNames.readsBack("[]", "k=1", XiniPath.of(), "k",
                language, names, XiniLoadOptions.NO_INI_SECTION_SEPARATOR, XiniPath.MAX_LENGTH, Cancellation.NONE));
    }

    /**
     * Builds the names of one file.
     *
     * @param text complete file text
     * @param language configured parser and profile
     * @return names the file is read by
     */
    @org.jetbrains.annotations.NotNull
    private static DocumentNames names(@org.jetbrains.annotations.NotNull final String text,
                                       @org.jetbrains.annotations.NotNull final XiniLanguage language) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("app.ini", text));
        return DocumentNames.of(new FileView(language.parse(unit, Cancellation.NONE).tree().root()), language,
                XiniLoadOptions.NO_INI_SECTION_SEPARATOR, Cancellation.NONE);
    }
}
