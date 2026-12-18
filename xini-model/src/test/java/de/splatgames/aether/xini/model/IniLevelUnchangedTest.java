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
package de.splatgames.aether.xini.model;

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Freezes INI-level storage while typed access classifies bare text on demand.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IniLevelUnchangedTest {

    @Test
    @DisplayName("INI entries retain text carriers, no-value keys and no declared type")
    void iniStorageRemainsText() {
        final ModelLoads.Load load = ModelLoads.load("app.ini",
                "port = 8080\nname = \"demo\"\nzip = 01234\nflag\ne =\n");
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final ResolvedEntry port = snapshot.find(XiniPath.of("port"));
        final ResolvedEntry name = snapshot.find(XiniPath.of("name"));
        final ResolvedEntry zip = snapshot.find(XiniPath.of("zip"));
        final ResolvedEntry flag = snapshot.find(XiniPath.of("flag"));
        final ResolvedEntry empty = snapshot.find(XiniPath.of("e"));
        assertThat(port.value()).isEqualTo(new XiniValue.Text("8080", XiniType.STRING, "8080"));
        assertThat(name.value()).isEqualTo(new XiniValue.Text("demo", XiniType.STRING, "\"demo\""));
        assertThat(zip.value()).isEqualTo(new XiniValue.Text("01234", XiniType.STRING, "01234"));
        assertThat(flag.value()).isNull();
        assertThat(empty.value()).isEqualTo(new XiniValue.Text("", XiniType.STRING, ""));
        assertThat(snapshot.entries()).allSatisfy(entry -> assertThat(entry.declaredType()).isNull());
        assertThat(load.evaluator().accumulated(
                        XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS))
                .extracting(diagnostic -> diagnostic.code().id()).contains("XINI0022");
        assertThat(LiteralClassifier.accessValue(port.value()).type()).isEqualTo(XiniType.INT);
        assertThat(LiteralClassifier.accessValue(name.value())).isSameAs(name.value());
    }

    @Test
    @DisplayName("a module-looking INI comment does not name the file")
    void moduleLookingLineDoesNotNameIniFile() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "#module app.base\nkey=value\n");
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        load.evaluator().get(XiniModelQueries.MODEL_CHECK, load.key());
        assertThat(snapshot.files()).singleElement().satisfies(file -> assertThat(file.module()).isNull());
        assertThat(load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS)).isEmpty();
    }
}
