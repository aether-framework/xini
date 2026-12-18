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

package de.splatgames.aether.xini.read;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.internal.view.EntryView;
import de.splatgames.aether.xini.internal.view.ReadView;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests immutable entry metadata and its masked value view.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniEntryTest {

    @Test
    void exposesPlainDeclaredAndIniEntryMetadata() {
        final XiniConfig xini = Xini.load(XiniSource.text("a.xini", """
                #xini 1
                [s]
                port: int = 8080
                """));
        final XiniEntry entry = xini.entry("s.port");
        final XiniEntry iniFlag = Xini.load(XiniSource.text("a.ini", "[s]\nflag\n")).entry("s.flag");
        assertAll(
                () -> assertThat(entry.path().toString()).isEqualTo("s.port"),
                () -> assertThat(entry.key()).isEqualTo("port"),
                () -> assertThat(entry.value().text()).isEqualTo("8080"),
                () -> assertThat(entry.type().name()).isEqualTo("int"),
                () -> assertThat(entry.isComputed()).isFalse(),
                () -> assertThat(entry.origin().line()).isEqualTo(3),
                () -> assertThat(entry.overridden()).isEmpty(),
                () -> assertThat(entry.toString()).isEqualTo("s.port = 8080 (mem:/a.xini:3:1)"),
                () -> assertThat(iniFlag.value()).isEqualTo(XiniValue.of("")),
                () -> assertThat(iniFlag.type().name()).isEqualTo("string"));
    }

    @Test
    void returnsOverriddenOriginsNearestFirst() {
        final XiniEntry entry = Xini.load(XiniSource.text("a.ini", "[s]\nk = 1\nk = 2\nk = 3\n"))
                .entry("s.k");
        assertThat(entry.overridden()).extracting(origin -> origin.line()).containsExactly(3, 2);
    }

    @Test
    void secretEntryDescriptionAlwaysUsesTheMask() {
        final String marker = "zQ7vK9mR2pL4";
        final XiniConfig config = Xini.load(XiniSource.text("a.xini", "#xini 1\nsecret = text\n"));
        final ReadView view = (ReadView) config;
        final XiniEntry secret = new EntryView(view.state(),
                java.util.Objects.requireNonNull(view.state().snapshot().find(
                        de.splatgames.aether.xini.model.path.XiniPath.parse("secret")), "entry"),
                XiniValue.secret(XiniValue.of(marker)));
        assertThat(secret.toString()).contains("***").doesNotContain(marker);
    }

    @Test
    void computedEntryDefersDenialToValueAndNeverRendersItsBody() {
        final XiniConfig config = Xini.load(XiniSource.text("a.xini", """
                #xini 1
                [s]
                workers = ${ cpus * 2 }
                optional: int?
                """));
        final XiniEntry entry = config.entry("s.workers");
        assertAll(
                () -> assertThat(entry.isComputed()).isTrue(),
                () -> assertThat(entry.type().name()).isEqualTo("string"),
                () -> assertThat(entry.toString()).contains("${...}").doesNotContain("cpus * 2"),
                () -> assertThat(assertThrows(XiniScriptDeniedException.class, entry::value).code())
                        .isEqualTo("XINI5004"),
                () -> assertThat(config.findEntry("s.optional")).isNull(),
                () -> assertThat(config.findEntry("missing")).isNull());
    }
}
