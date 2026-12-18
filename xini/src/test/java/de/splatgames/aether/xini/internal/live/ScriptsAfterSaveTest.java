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

package de.splatgames.aether.xini.internal.live;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.internal.failure.AccessFailures;
import de.splatgames.aether.xini.internal.session.LoadSession;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.internal.load.ConfiguredLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.EffectiveScriptMode;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import de.splatgames.aether.xini.store.XiniStore;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests what a computed read reports when a save wrote scripts that do not load, and the script mode of a path that no
 * file defines.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class ScriptsAfterSaveTest {

    /**
     * Header of a file that asks to run its scripts.
     */
    private static final String ALLOW = "#xini 1\n#scripts allow\n";

    @Test
    @DisplayName("after a save of ill-typed scripts a computed read reports the error of the check, never XINI5004")
    void illTypedScriptsAfterSave() {
        final XiniConfig after = afterSave(ALLOW + "[s]\na = 1\nb = ${ self.a + \"x\" }\n");

        final XiniScriptFailedException failed = assertThrows(XiniScriptFailedException.class,
                () -> after.getInt("s.b"));

        assertAll(
                () -> assertThat(failed.code()).isEqualTo("XINI2307"),
                () -> assertThat(failed.render()).doesNotContain("XINI5004"));
    }

    @Test
    @DisplayName("after a save a failing constant is reported as at load")
    void failingConstantAfterSave() {
        final XiniConfig after = afterSave(ALLOW + "script {\n  const D: int = 0;\n  const Z: int = 10 / D;\n}\n"
                + "[s]\nb: int = ${ Z }\n");

        final XiniScriptFailedException failed = assertThrows(XiniScriptFailedException.class,
                () -> after.getInt("s.b"));

        assertThat(failed.code()).isEqualTo("XINI3024");
    }

    @Test
    @DisplayName("a listing read before a save gives the order of the saved file, as a fresh load does")
    void listingAfterSaveFollowsTheFile(@NotNull @TempDir final Path directory) throws IOException {
        final Path base = directory.resolve("base.xini");
        final Path root = directory.resolve("app.xini");
        Files.writeString(base, ALLOW + "[s]\nx = 1\nnames = ${ self.keys() }\n", StandardCharsets.UTF_8);
        Files.writeString(root, ALLOW + "#include 'base.xini'\n[s]\ntop = 1\n", StandardCharsets.UTF_8);
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.file(root));
        config.set("s.n", 1);
        assertThat(config.getList("s.names", String.class)).containsExactly("top", "x", "names", "n");

        config.save();

        assertThat(config.getList("s.names", String.class)).containsExactly("top", "n", "x", "names");
        assertThat(Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.file(root))
                .getList("s.names", String.class)).containsExactly("top", "n", "x", "names");
    }

    /**
     * Builds the configuration that continues after a save which wrote the given text over a loaded file.
     *
     * @param text text of the saved file
     * @return configuration of the state that follows the save
     */
    @NotNull
    private static XiniConfig afterSave(@NotNull final String text) {
        final ConfiguredLoader loader = (ConfiguredLoader) Xini.loader().scripts(ScriptMode.ALLOW).build();
        final LiveConfig config = (LiveConfig) loader.load(XiniSource.text("app.xini",
                ALLOW + "[s]\na = 1\nb = ${ self.a + 1 }\n"));
        final PublishedState state = config.state();
        final LoadKey load = state.snapshot().load();
        final ResourceId resource = state.snapshot().resource(state.snapshot().files().getFirst());
        final XiniFileImage image = state.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load).find(resource).image();
        final XiniFileImage other = XiniFileImage.ofText(resource, image.origin(), new LoadResult.Loaded(
                SourceText.of(image.text().name(), text, image.bomLength()), image.charset(), false));
        final PublishedState saved = LoadSession.afterSave(loader.settings(), XiniStore.prospect(state.evaluator(),
                load, loader.settings().loadLimits(), Map.of(resource, other), Cancellation.NONE,
                LoadSession.scriptInputs(loader.settings(), load)), load, state.revision(), state.scripts());
        return new LiveConfig(saved, loader.settings());
    }

    @Test
    @DisplayName("a merging save onto a file whose constant fails reports the constant as a load does")
    void constantAfterMergingSave() {
        final String good = ALLOW + "script {\n  const D: int = 1;\n  const Z: int = 10 / D;\n}\n"
                + "[s]\nx: int = ${ Z }\ny = 1\n";
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", good);
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.memory(files, "app.xini"));
        assertThat(config.getInt("s.x")).isEqualTo(10);
        config.set("s.y", 2);
        files.put("app.xini", good.replace("D: int = 1", "D: int = 0"));

        final XiniSaveResult result = config.trySave(XiniSaveOptions.defaults().withConflict(
                XiniSaveOptions.Conflict.MERGE));

        assertThat(result.render() + stateOf(config)).contains("XINI3024");
    }

    @Test
    @DisplayName("the script mode of a path that no file defines is deny and never throws")
    void scriptModeOfUnknownPath() {
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW)
                .load(XiniSource.text("app.xini", ALLOW + "[s]\na = 1\n"));

        final EffectiveScriptMode mode = AccessFailures.scriptMode(((LiveConfig) config).state(),
                XiniPath.parse("nowhere.key"));

        assertThat(mode.effective()).isEqualTo(ScriptMode.DENY);
    }

    /**
     * Describes what a computed read of the configuration reports.
     *
     * @param config the configuration
     * @return the rendered failure, or an empty text if the read succeeds
     */
    @NotNull
    private static String stateOf(@NotNull final XiniConfig config) {
        try {
            config.getInt("s.x");
            return "";
        } catch (final XiniScriptFailedException failed) {
            return failed.render();
        }
    }
}
