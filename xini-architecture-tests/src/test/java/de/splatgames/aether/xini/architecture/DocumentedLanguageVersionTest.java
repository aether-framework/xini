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


package de.splatgames.aether.xini.architecture;

import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Ties the language versions that the documentation names to the newest version the language supports.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class DocumentedLanguageVersionTest {

    /**
     * The newest supported marker, as the pages write it.
     */
    private static final String NEWEST = "#xini " + XiniLanguage.versionMajor() + '.' + XiniLanguage.versionMinor();

    @Test
    @DisplayName("the page about language levels lists the supported versions up to the newest one")
    void supportedVersions() throws IOException {
        final String page = page("language/language-levels.topic");

        assertThat(page).contains("Versions <code>1</code>, <code>1.0</code> and <code>1."
                + XiniLanguage.versionMinor() + "</code> are supported");
    }

    @Test
    @DisplayName("the symbol table tells the value of xini.minor for the newest supported version")
    void minorSymbol() throws IOException {
        final String page = page("language/conditionals.topic");

        assertThat(page).contains("<code>" + XiniLanguage.versionMinor() + "</code> for <code>" + NEWEST + "</code>");
    }

    /**
     * Reads a page of the documentation.
     *
     * @param name the path below the topics directory
     * @return the text of the page
     * @throws IOException if the page cannot be read
     */
    @NotNull
    private static String page(@NotNull final String name) throws IOException {
        return Files.readString(Repository.current().root().resolve("docs/topics").resolve(name));
    }
}
