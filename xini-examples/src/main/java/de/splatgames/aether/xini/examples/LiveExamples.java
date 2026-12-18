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

package de.splatgames.aether.xini.examples;

import de.splatgames.aether.xini.live.ReloadOptions;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.edit.XiniEditResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.exception.XiniReadOnlyException;
import de.splatgames.aether.xini.live.XiniReloadResult;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.event.XiniSubscription;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Provides compiled examples of immediate live writes, atomic edits, change listeners and saves.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LiveExamples {

    /**
     * Prevents construction of the example container.
     *
     * @throws AssertionError always
     */
    private LiveExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Changes persistent and volatile values and handles a read-only refusal.
     *
     * @return changed values, modification state and refusal code
     */
    @NotNull
    @SuppressWarnings("StringConcatToTextBlock")
    public static List<Object> liveSet() {
        // @formatter:off
        // @start region="liveSet"
        final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\nvolatile label = local\n"
                + "read-only maximum = 100\n");
        config.set("server.port", 9090);
        config.set("server.label", "preview");
        final String refusal;
        try {
            config.set("server.maximum", 200);
            throw new AssertionError("read-only write succeeded");
        } catch (final XiniReadOnlyException failure) {
            refusal = failure.code();
        }
        return List.of(config.getInt("server.port"), config.getString("server.label"),
                config.isModified("server.port"), config.hasUnsavedChanges(), refusal);
        // @end
        // @formatter:on
    }

    /**
     * Sets a schema key and captures the refusal of a value its rule forbids.
     *
     * @return the value read through the key and the refusal code
     */
    @NotNull
    public static List<Object> liveSetKey() {
        // @formatter:off
        // @start region="liveSetKey"
        final XiniKey<Integer> port = XiniKey.ofInt("server.port")
                .check(value -> value >= 1 && value <= 65_535, "be between 1 and 65535");
        final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\n");
        config.set(port, 9090);
        String refusal = "";
        try {
            config.set(port, 70_000);
        } catch (final XiniTypeException failure) {
            refusal = failure.code();
        }
        return List.of(config.get(port), refusal);
        // @end
        // @formatter:on
    }

    /**
     * Publishes two writes atomically and captures a refused edit.
     *
     * @return changed values, pending count and refusal codes
     */
    @NotNull
    @SuppressWarnings("StringConcatToTextBlock")
    public static List<Object> liveEdit() {
        // @formatter:off
        // @start region="liveEdit"
        final XiniConfig config = Xini.parse("#xini 1\n[server]\nhost = localhost\nport = 8080\n"
                + "read-only maximum = 100\n");
        config.edit(tx -> {
            tx.set("server.host", "example.test");
            tx.set("server.port", 8443);
        });
        final XiniEditResult refused = config.tryEdit(tx -> tx.set("server.maximum", 200));
        return List.of(config.getString("server.host"), config.getInt("server.port"),
                config.unsavedChanges().size(), refused.codes());
        // @end
        // @formatter:on
    }

    /**
     * Listens to one section and ignores changes elsewhere and after closing.
     *
     * @return one line for every notification
     */
    @NotNull
    @SuppressWarnings("StringConcatToTextBlock")
    public static List<String> changeListener() {
        // @formatter:off
        // @start region="changeListener"
        final XiniConfig config = Xini.parse("#xini 1\n[server]\nhost = localhost\nport = 8080\n"
                + "[log]\nlevel = info\n");
        final List<String> seen = new ArrayList<>();
        final XiniSubscription subscription = config.onChange("server", change -> seen.add(
                change.cause() + " " + change.changedPaths() + " "
                        + change.previous().getInt("server.port") + " -> " + change.current().getInt("server.port")));
        config.set("server.port", 9090);
        config.edit(tx -> tx.set("log.level", "debug"));
        subscription.close();
        config.set("server.port", 9091);
        return List.copyOf(seen);
        // @end
        // @formatter:on
    }

    /**
     * Loads a file from disk, changes its port and saves the change into the file.
     *
     * @param file the file to change; it holds the key {@code port} in the section {@code [server]}
     * @return whether a change was unsaved before the save, and whether one is unsaved after it
     * @throws de.splatgames.aether.xini.exception.XiniException if the file cannot be loaded or saved
     */
    @NotNull
    public static List<Boolean> liveSaveFile(@NotNull final Path file) {
        // @formatter:off
        // @start region="liveSaveFile"
        final XiniConfig config = Xini.load(file);
        config.set("server.port", 9090);                        // readers see 9090 at once
        final boolean before = config.hasUnsavedChanges();      // true: the file still holds 8080
        config.save();                                          // writes 9090 into the file
        return List.of(before, config.hasUnsavedChanges());     // true, then false
        // @end
        // @formatter:on
    }

    /**
     * Meets a file that another program changed after the load, loads it again with the change kept, and saves.
     *
     * @return the status and the codes of the refused save, and the text of the file after the second save
     */
    @NotNull
    public static List<Object> liveSaveConflict() {
        // @formatter:off
        // @start region="liveSaveConflict"
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini",
                "#xini 1\n[server]\nhost = localhost\nport = 8080\n");
        final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
        config.set("server.port", 9090);
        // another program writes the file
        files.put("app.xini", "#xini 1\n[server]\nhost = example.test\nport = 8080\n");
        final XiniSaveResult refused = config.trySave();          // CONFLICT: nothing written
        config.reload(ReloadOptions.defaults().keepPending());    // new file, 9090 applied again
        config.save();                                            // writes 9090 into the new file
        final XiniSaveResult.Status status = refused.files().getFirst().status();
        return List.of(status, refused.codes(), files.text("app.xini"));
        // @end
        // @formatter:on
    }

    /**
     * Previews a change, saves it into its file and keeps everything else of the line.
     *
     * @return previewed text, saved file and whether a change is still unsaved
     */
    @NotNull
    public static List<Object> liveSave() {
        // @formatter:off
        // @start region="liveSave"
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini",
                "#xini 1\n[server]\nport = 8080 ; behind the proxy\n");
        final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
        config.set("server.port", 9090);
        final XiniSaveResult preview = config.previewSave();
        config.save();
        return List.of(preview.files().getFirst().edits().getFirst().replacement(),
                files.text("app.xini"), config.hasUnsavedChanges());
        // @end
        // @formatter:on
    }

    /**
     * Loads a file again that another program changed, and keeps an unsaved change.
     *
     * @return whether the file was changed, changed paths, the new and the kept value
     */
    @NotNull
    public static List<Object> liveReload() {
        // @formatter:off
        // @start region="liveReload"
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini",
                "#xini 1\n[server]\nhost = localhost\nport = 8080\n");
        final XiniConfig config = Xini.load(XiniSource.memory(files, "app.xini"));
        config.set("server.port", 9090);
        files.put("app.xini", "#xini 1\n[server]\nhost = example.test\nport = 8080\n");
        final boolean stale = config.isStale();
        final XiniReloadResult result = config.tryReload(ReloadOptions.defaults().keepPending());
        return List.of(stale, result.changedPaths().toString(), config.getString("server.host"),
                config.getInt("server.port"));
        // @end
        // @formatter:on
    }

    /**
     * Writes the current values as JSON and as one flattened file.
     *
     * @return whether the JSON has the unsaved value and the secret, and the secret of the flattened file
     */
    @NotNull
    public static List<Object> liveExport() {
        // @formatter:off
        // @start region="liveExport"
        final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\nsecret token = \"abc\"\n");
        config.set("server.port", 9090);
        final String json = config.snapshot().export(XiniExport.json());
        final String xini = config.snapshot().export(
                XiniExport.flatXini().withSecrets(XiniExport.Secrets.REVEAL));
        return List.of(json.contains("9090"), json.contains("abc"), Xini.parse(xini).getString("server.token"));
        // @end
        // @formatter:on
    }

    /**
     * Follows the server section, notices that another program changed the file, and reloads it.
     *
     * @return whether the listener was still silent after the subscription, the notifications it received,
     *         and the player limit after the reload
     */
    @NotNull
    public static List<Object> reloadOnChange() {
        // @formatter:off
        // @start region="reloadSubscribe"
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("server.xini", """
                #xini 1
                [server]
                max_players = 100
                """);
        final XiniConfig config = Xini.load(XiniSource.memory(files, "server.xini"));
        final List<String> seen = new ArrayList<>();
        final XiniSubscription subscription = config.onChange("server", change -> seen.add(
                change.cause() + " " + change.changedPaths() + " "
                        + change.current().getInt("server.max_players")));
        final boolean silent = seen.isEmpty();                  // true: nothing changed yet
        // @end
        // @start region="reloadOnChange"
        // files.put stands for the operator who edits the file
        files.put("server.xini", """
                #xini 1
                [server]
                max_players = 150
                """);
        if (config.isStale()) {
            config.reload();
        }
        subscription.close();
        return List.of(silent, seen, config.getInt("server.max_players"));
        // @end
        // @formatter:on
    }

    /**
     * Reloads a file that another program left broken, and keeps the previous values.
     *
     * @return whether the reload failed, its codes, and the player limit after it
     */
    @NotNull
    public static List<Object> reloadBrokenFile() {
        // @formatter:off
        // @start region="reloadBrokenFile"
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("server.xini", """
                #xini 1
                [server]
                max_players = 100
                """);
        final XiniConfig config = Xini.load(XiniSource.memory(files, "server.xini"));
        // an operator saves the file halfway through an edit
        files.put("server.xini", """
                #xini 1
                [server]
                max_players = "150
                """);
        final XiniReloadResult result = config.tryReload();
        return List.of(result.hasErrors(), result.codes(), config.getInt("server.max_players"));
        // @end
        // @formatter:on
    }
}
