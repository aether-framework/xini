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

package de.splatgames.aether.xini.store.export;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.internal.TypeSpelling;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies how quantity types are declared and named in flattened XINI when several files declare types of one name.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QuantityNamingTest {

    @NotNull
    private static XiniResolvedSnapshot load(@NotNull final String... files) {
        final Map<String, String> sources = new LinkedHashMap<>();
        final StringBuilder includes = new StringBuilder("#xini 1\n");
        for (int index = 1; index < files.length; index++) {
            includes.append("#include \"f").append(index).append(".xini\"\n");
        }
        sources.put("app.xini", includes + files[0]);
        for (int index = 1; index < files.length; index++) {
            sources.put("f" + index + ".xini", "#xini 1\n" + files[index]);
        }
        return ExportFixtures.load(sources, "app.xini", ScriptCeiling.silent());
    }

    @Test
    @DisplayName("two different types of one name become Ticks and Ticks2")
    void differentTypesOfOneName() {
        final XiniResolvedSnapshot snapshot = load(
                "unit Ticks: long { t = 1, sec = 20t }\na: Ticks = 3sec\n",
                "unit Ticks: long { t = 1, sec = 10t }\nb: Ticks = 3sec\n");
        final ExportResult result = ExportFixtures.export(snapshot, XiniExport.flatXini());
        assertAll(
                () -> assertThat(result.text()).isEqualTo("#xini 1\n\nunit Ticks: long { t = 1, sec = 20 }\n"
                        + "unit Ticks2: long { t = 1, sec = 10 }\n\na: Ticks = 3sec\nb: Ticks2 = 3sec\n"),
                () -> assertThat(ExportFixtures.export(snapshot, XiniExport.json().withIndent(0)).text())
                        .isEqualTo("{\"a\":{\"value\":3,\"unit\":\"sec\"},\"b\":{\"value\":3,\"unit\":\"sec\"}}\n"));
    }

    @Test
    @DisplayName("a renamed type skips a number that another type already uses as its own name")
    void renamedTypeSkipsAnOriginalName() {
        final XiniResolvedSnapshot snapshot = load(
                "unit Ticks: long { t = 1, sec = 20t }\na: Ticks = 3sec\n",
                "unit Ticks: long { t = 1, sec = 10t }\nb: Ticks = 3sec\n",
                "unit Ticks2: long { t = 1, sec = 5t }\nc: Ticks2 = 3sec\n");
        assertThat(ExportFixtures.export(snapshot, XiniExport.flatXini()).text()).isEqualTo(
                "#xini 1\n\nunit Ticks: long { t = 1, sec = 20 }\nunit Ticks2: long { t = 1, sec = 5 }\n"
                        + "unit Ticks3: long { t = 1, sec = 10 }\n\na: Ticks = 3sec\nc: Ticks2 = 3sec\n"
                        + "b: Ticks3 = 3sec\n");
    }

    @Test
    @DisplayName("two equal types are declared once")
    void equalTypesAreDeclaredOnce() {
        final XiniResolvedSnapshot snapshot = load(
                "unit Ticks: long { t = 1, sec = 20t }\na: Ticks = 3sec\n",
                "unit Ticks: long { t = 1, sec = 20t }\nb: Ticks = 4sec\n");
        assertThat(ExportFixtures.export(snapshot, XiniExport.flatXini()).text()).isEqualTo(
                "#xini 1\n\nunit Ticks: long { t = 1, sec = 20 }\n\na: Ticks = 3sec\nb: Ticks = 4sec\n");
    }

    @Test
    @DisplayName("the renamed text reloads with the same counts")
    void renamedExportReloads() {
        final XiniResolvedSnapshot snapshot = load(
                "unit Ticks: long { t = 1, sec = 20t }\na: Ticks = 3sec\n",
                "unit Ticks: long { t = 1, sec = 10t }\nb: Ticks = 3sec\n");
        final XiniResolvedSnapshot reloaded = ExportFixtures.load(
                ExportFixtures.export(snapshot, XiniExport.flatXini()).text());
        assertAll(
                () -> assertThat(count(reloaded, "a")).isEqualTo(60L),
                () -> assertThat(count(reloaded, "b")).isEqualTo(30L),
                () -> assertThat(ExportFixtures.export(reloaded, XiniExport.json().withIndent(0)).text())
                        .isEqualTo("{\"a\":{\"value\":3,\"unit\":\"sec\"},\"b\":{\"value\":3,\"unit\":\"sec\"}}\n"));
    }

    /**
     * Reads the base-unit count of a quantity key.
     */
    private static long count(@NotNull final XiniResolvedSnapshot snapshot, @NotNull final String key) {
        final ResolvedEntry entry = Objects.requireNonNull(snapshot.find(XiniPath.of(key)), key);
        return ((XiniValue.Quantity) Objects.requireNonNull(entry.value(), key)).value().count();
    }

    @Test
    @DisplayName("the document lists quantity types in order of first use, type annotations included")
    void documentListsTypesInOrderOfFirstUse() {
        final XiniResolvedSnapshot snapshot = ExportFixtures.load(
                "#xini 1\nunit B: long { t = 1, x = 2t }\nunit A: long { t = 1, y = 3t }\n"
                        + "first: List<A> = []\nsecond: B? = 4t\nthird: Map<string, A> = {k = 3t}\n");
        final AtomicReference<ExportDocument> captured = new AtomicReference<>();
        XiniExporter.export(snapshot, ExportValues.NONE, XiniExport.flatXini(), (document, cancellation) -> {
            captured.set(document);
            return ExportResult.written("x");
        }, Cancellation.NONE);
        final ExportDocument document = captured.get();
        final XiniType foreign = XiniType.quantity("C", XiniType.LONG, List.of(XiniUnit.of("t", 1)));
        final XiniType namesake = XiniType.quantity("A", XiniType.LONG, List.of(XiniUnit.of("t", 1)));
        assertAll(
                () -> assertThat(document.quantityTypes()).extracting(XiniType::name).containsExactly("A", "B"),
                () -> assertThat(document.quantityName(document.quantityTypes().get(1))).isEqualTo("B"),
                () -> assertThat(document.quantityName(document.quantityTypes().get(1).optional())).isEqualTo("B"),
                () -> assertThatThrownBy(() -> document.quantityName(XiniType.INT))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> document.quantityName(foreign))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> document.quantityName(namesake))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> TypeSpelling.spell(XiniType.listOf(foreign), document::quantityName))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> document.quantityName(null))
                        .isInstanceOf(NullPointerException.class));
    }
}
