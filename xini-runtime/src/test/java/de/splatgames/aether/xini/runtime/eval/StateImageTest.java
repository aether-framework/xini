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

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Tests the image of a configuration state and its files.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StateImageTest {

    /**
     * Resource of the one file of the tests.
     */
    private static final ResourceId APP = ResourceId.parse("mem:/app.xini");

    /**
     * A script value, which no image may hold.
     */
    private static final XiniValue SCRIPT = new XiniValue.Script(ScriptText.of("1", "test.xini", 1, 1));

    @Test
    @DisplayName("an image keeps the order of changes, sorts computed keys, asks a type once and names counts only")
    void ordersAndSummarises() {
        final Map<XiniPath, XiniValue> changes = new LinkedHashMap<>();
        changes.put(XiniPath.parse("z"), XiniValue.of("hidden-marker"));
        changes.put(XiniPath.parse("a"), XiniValue.of("x"));
        final AtomicInteger asked = new AtomicInteger();

        final ImageFile file = new ImageFile(APP, unit("z = hidden-marker\n"), ScriptMode.TEXT);
        final StateImage image = StateImage.of(List.of(file),
                changes, List.of(QuantityTypes.empty(APP)), Set.of(XiniPath.parse("q"), XiniPath.parse("b")),
                path -> {
                    asked.incrementAndGet();
                    return path.equals(XiniPath.parse("a")) ? XiniType.INT : null;
                });

        assertThat(image.changes().keySet()).containsExactly(XiniPath.parse("z"), XiniPath.parse("a"));
        assertThat(image.computedKeys()).containsExactly(XiniPath.parse("b"), XiniPath.parse("q"));
        assertThat(image.declaredType(XiniPath.parse("a"))).isSameAs(XiniType.INT);
        assertThat(image.declaredType(XiniPath.parse("a"))).isSameAs(XiniType.INT);
        assertThat(image.declaredType(XiniPath.parse("n"))).isNull();
        assertThat(image.declaredType(XiniPath.parse("n"))).isNull();
        assertThat(asked).hasValue(2);
        assertThat(image.toString()).isEqualTo("StateImage[files=1, changes=2, computed=2]");
        assertThat(image.files().getFirst().toString()).isEqualTo("ImageFile[mem:/app.xini, TEXT, chars=18]");
        assertThat(image).isNotEqualTo(StateImage.of(image.files(), changes, image.quantityTypes(),
                image.computedKeys(), _ -> null));
    }

    @Test
    @DisplayName("an image keeps its removed keys in path order and refuses the root or a key that is also changed")
    void keepsRemovedKeys() {
        final ImageFile file = new ImageFile(APP, unit(""), ScriptMode.DENY);
        final Map<XiniPath, XiniValue> changes = Map.of(XiniPath.parse("c"), XiniValue.of("v"));

        final StateImage image = StateImage.of(List.of(file), changes,
                Set.of(XiniPath.parse("z"), XiniPath.parse("a")), List.of(), Set.of(), _ -> null, Map.of());

        assertThat(image.removed()).containsExactly(XiniPath.parse("a"), XiniPath.parse("z"));
        assertThatIllegalArgumentException().isThrownBy(() -> StateImage.of(List.of(file), Map.of(),
                Set.of(XiniPath.root()), List.of(), Set.of(), _ -> null, Map.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> StateImage.of(List.of(file), changes,
                Set.of(XiniPath.parse("c")), List.of(), Set.of(), _ -> null, Map.of()));
    }

    @Test
    @DisplayName("an image refuses a duplicate file, the root and a script value, masked or not")
    void refusesMalformedParts() {
        final ImageFile file = new ImageFile(APP, unit(""), ScriptMode.DENY);
        final XiniValue text = XiniValue.of("v");

        assertThatIllegalArgumentException().isThrownBy(() -> StateImage.of(List.of(file, file), Map.of(),
                List.of(), Set.of(), _ -> null)).withMessage("a file occurs twice in a state image");
        assertThatIllegalArgumentException().isThrownBy(() -> StateImage.of(List.of(), Map.of(XiniPath.root(), text),
                List.of(), Set.of(), _ -> null)).withMessage("a change never names the root");
        for (final XiniValue refused : List.of(SCRIPT, XiniValue.secret(SCRIPT))) {
            assertThatIllegalArgumentException().isThrownBy(() -> StateImage.of(List.of(),
                    Map.of(XiniPath.parse("k"), refused), List.of(), Set.of(), _ -> null))
                    .withMessage("a change holds a data value");
        }
        assertThat(StateImage.of(List.of(), Map.of(XiniPath.parse("k"), XiniValue.secret(text)), List.of(), Set.of(),
                _ -> null).changes().get(XiniPath.parse("k"))).isInstanceOf(XiniValue.Secret.class);
        assertThatIllegalArgumentException().isThrownBy(() -> StateImage.of(List.of(), Map.of(), List.of(),
                Set.of(XiniPath.root()), _ -> null)).withMessage("a computed key is never the root");
        assertThatNullPointerException().isThrownBy(() -> new ImageFile(APP, null, ScriptMode.DENY))
                .withMessage("unit");
    }

    /**
     * Creates a standalone unit holding a text.
     *
     * @param text the text
     * @return a new unit
     */
    @NotNull
    private static SourceUnit unit(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("app.xini", text));
    }
}
