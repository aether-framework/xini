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

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.ActiveLevels;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that an environment which does not support key writes refuses them and reports none.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EnvironmentWriteDefaultsTest {

    @Test
    @DisplayName("an environment without a write log refuses a write and reports no writes")
    void defaultsRefuseWrites() {
        final RunEnvironment environment = new ReadOnly();

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> environment.write(ExecutionContext.create(), XiniPath.parse("pool.current"),
                                XiniValue.of(32)))
                        .withMessage("this run cannot write keys"),
                () -> assertThat(environment.writes()).isEmpty());
    }

    /**
     * Run environment that only implements what every environment must.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReadOnly implements RunEnvironment {

        /**
         * Counter of active levels.
         */
        @NotNull
        private final ActiveLevels levels = new ActiveLevels();

        /**
         * Reads nothing.
         *
         * @param context active evaluation context
         * @param path absolute path
         * @param definingFile file whose definition is read, or {@code null} for the winner
         * @return always {@code null}
         */
        @Nullable
        @Override
        public XiniValue read(@NotNull final ExecutionContext context, @NotNull final XiniPath path,
                              @Nullable final ResourceId definingFile) {
            return null;
        }

        /**
         * Returns the counter of active levels.
         *
         * @return the counter
         */
        @NotNull
        @Override
        public ActiveLevels levels() {
            return this.levels;
        }

        /**
         * Returns a small length cap.
         *
         * @return sixteen
         */
        @Override
        public int maxLength() {
            return 16;
        }

        /**
         * Returns no reads.
         *
         * @return an empty list
         */
        @NotNull
        @Override
        public List<XiniPath> reads() {
            return List.of();
        }
    }
}
