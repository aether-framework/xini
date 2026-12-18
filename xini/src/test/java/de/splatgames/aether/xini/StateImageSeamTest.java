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

import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.eval.ExecutorSetup;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.eval.ScriptProgram;
import de.splatgames.aether.xini.runtime.eval.StateImage;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the image a loaded configuration hands to an executor that runs its scripts elsewhere.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StateImageSeamTest {

    /**
     * A file with a declared input, a computed key reading it, an undeclared key and a section.
     */
    private static final String FILE = "#xini 1\n#scripts allow\n[s]\na: int = 1\nb: int = ${ self.a + 1 }\nx = 3\n"
            + "[s.t]\nd: int = ${ 5 }\n";

    @Test
    @DisplayName("the image names the file, its mode, the computed keys and the declared types")
    void loadedStateImage() {
        final ImageFactory factory = new ImageFactory();
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).executor(factory)
                .load(XiniSource.text("app.xini", FILE));

        assertThat(config.getInt("s.b")).isEqualTo(2);

        final StateImage image = factory.images.getFirst().orElseThrow();
        assertThat(image.files()).hasSize(1);
        assertThat(image.files().getFirst().unit().text().asString()).isEqualTo(FILE);
        assertThat(image.files().getFirst().mode()).isEqualTo(ScriptMode.ALLOW);
        assertThat(image.files().getFirst().toString()).doesNotContain("self.a").endsWith(", ALLOW, chars=91]");
        assertThat(image.quantityTypes()).hasSize(1);
        assertThat(image.changes()).isEmpty();
        assertThat(image.computedKeys()).containsExactly(XiniPath.parse("s.b"), XiniPath.parse("s.t.d"));
        assertThat(image.declaredType(XiniPath.parse("s.a"))).isSameAs(XiniType.INT);
        assertThat(image.declaredType(XiniPath.parse("s.x"))).isNull();
        assertThat(image.toString()).isEqualTo("StateImage[files=1, changes=0, computed=2]");
        assertThat(config.getInt("s.t.d")).isEqualTo(5);
        assertThat(factory.images.get(1).orElseThrow()).isSameAs(image);
    }

    @Test
    @DisplayName("a live change appears revealed in the image of the next state")
    void liveChangeImage() {
        final ImageFactory factory = new ImageFactory();
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).executor(factory)
                .load(XiniSource.text("app.xini", FILE));
        assertThat(config.getInt("s.b")).isEqualTo(2);

        config.set("s.a", 10);
        config.set("s.y", 4);

        assertThat(config.getInt("s.b")).isEqualTo(11);
        final StateImage image = factory.images.getLast().orElseThrow();
        assertThat(image).isNotSameAs(factory.images.getFirst().orElseThrow());
        assertThat(image.changes().keySet()).containsExactly(XiniPath.parse("s.a"), XiniPath.parse("s.y"));
        assertThat(((XiniValue.Int) image.changes().get(XiniPath.parse("s.a"))).value()).isEqualTo(BigInteger.TEN);
        assertThat(image.toString()).isEqualTo("StateImage[files=1, changes=2, computed=2]");
    }

    @Test
    @DisplayName("a removed key is named in the image and a later read still runs")
    void removalIsShipped() {
        final ImageFactory factory = new ImageFactory();
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).executor(factory)
                .load(XiniSource.text("app.xini", FILE));

        config.remove("s.x");

        assertThat(config.getInt("s.t.d")).isEqualTo(5);
        final StateImage image = factory.images.getFirst().orElseThrow();
        assertThat(image.removed()).containsExactly(XiniPath.parse("s.x"));
        assertThat(image.changes()).isEmpty();
        assertThat(image.toString()).isEqualTo("StateImage[files=1, changes=0, computed=2]");
    }

    @Test
    @DisplayName("the image lists the files of an include with the root last")
    void filesListTheRootLast() {
        final ImageFactory factory = new ImageFactory();
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of(
                "app.xini", "#xini 1\n#scripts allow\n#include 'part.xini'\nb: int = ${ self.a + 1 }\n",
                "part.xini", "#xini 1\n#scripts allow\na: int = 1\n"));
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).executor(factory)
                .load(XiniSource.memory(files, "app.xini"));

        assertThat(config.getInt("b")).isEqualTo(2);

        final StateImage image = factory.images.getFirst().orElseThrow();
        assertThat(image.files()).hasSize(2);
        assertThat(image.files().getFirst().resource().canonical()).contains("part.xini");
        assertThat(image.files().getLast().resource().canonical()).contains("app.xini");
    }

    @Test
    @DisplayName("after a save the image holds the saved texts")
    void imageFilesEqualSavedTexts() {
        final ImageFactory factory = new ImageFactory();
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", FILE));
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).executor(factory)
                .load(XiniSource.memory(files, "app.xini"));
        config.set("s.a", 10);
        config.save();

        assertThat(config.getInt("s.b")).isEqualTo(11);

        final StateImage image = factory.images.getLast().orElseThrow();
        assertThat(image.files().getLast().unit().text().asString()).isEqualTo(files.text("app.xini"))
                .contains("10");
        assertThat(image.changes()).isEmpty();
    }

    /**
     * Factory whose executors run in the process and record the image of every request's state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ImageFactory implements ScriptExecutorFactory {

        /**
         * Images in request order; empty for a state without one.
         */
        @NotNull
        private final List<Optional<StateImage>> images = Collections.synchronizedList(new ArrayList<>());

        /**
         * Makes an in-process executor that records the image before each request.
         *
         * @param setup program and policy of the load
         * @return the recording executor
         */
        @NotNull
        @Override
        public ScriptExecutor create(@NotNull final ExecutorSetup setup) {
            final ScriptExecutor inner = ScriptExecutorFactory.inProcess().create(setup);
            final ScriptProgram program = setup.program();
            final List<Optional<StateImage>> seen = this.images;
            return new ScriptExecutor() {

                /**
                 * Records the image and runs the request in the process.
                 *
                 * @param request request of the run
                 * @return the in-process response
                 */
                @NotNull
                @Override
                public ExecutionResponse execute(@NotNull final ExecutionRequest request) {
                    seen.add(Optional.ofNullable(program.image()));
                    return inner.execute(request);
                }

                /**
                 * Closes the in-process executor.
                 */
                @Override
                public void close() {
                    inner.close();
                }
            };
        }
    }
}
