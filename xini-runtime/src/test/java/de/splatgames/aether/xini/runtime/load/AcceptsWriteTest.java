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

package de.splatgames.aether.xini.runtime.load;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.eval.ConfigurationView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies which keys the view of a load accepts writes for.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AcceptsWriteTest {

    /**
     * A section with one volatile and one ordinary data key.
     */
    @NotNull
    private static final String POOL = LoadFixture.ALLOW + "\n[pool]\nvolatile hits = 0\ncurrent: int = 4\n";

    @Test
    @DisplayName("without a writable file only a volatile key accepts a write")
    void onlyVolatileByDefault() {
        try (LoadFixture load = LoadFixture.of("app.xini", POOL)) {
            final ConfigurationView view = load.scripts.view(load.queries, load.snapshot);

            assertAll(
                    () -> assertThat(view.acceptsWrite(XiniPath.parse("pool.hits"))).isTrue(),
                    () -> assertThat(view.acceptsWrite(XiniPath.parse("pool.current"))).isFalse(),
                    () -> assertThat(view.acceptsWrite(XiniPath.parse("pool.absent"))).isFalse());
        }
    }

    @Test
    @DisplayName("a key of a writable file accepts a write, of another file it does not")
    void writableFile() {
        try (LoadFixture load = LoadFixture.of("app.xini", POOL)) {
            final ResourceId app = load.resource("app.xini");
            final ConfigurationView writable = load.scripts.view(load.queries, load.snapshot, app::equals);
            final ConfigurationView other = load.scripts.view(load.queries, load.snapshot,
                    file -> !file.equals(app));

            assertAll(
                    () -> assertThat(writable.acceptsWrite(XiniPath.parse("pool.current"))).isTrue(),
                    () -> assertThat(other.acceptsWrite(XiniPath.parse("pool.current"))).isFalse(),
                    () -> assertThat(other.acceptsWrite(XiniPath.parse("pool.hits"))).isTrue());
        }
    }
}
