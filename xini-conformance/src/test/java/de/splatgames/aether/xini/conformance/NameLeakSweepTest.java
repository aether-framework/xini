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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.audit.XiniAudit;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards that no text meant for people names a directory above the load: every conformance input is copied below a
 * deep directory whose name holds a unique marker, and loaded, audited and read there.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("sweep")
final class NameLeakSweepTest {

    /**
     * Marker that occurs in the name of a directory above every copied input.
     */
    private static final String MARKER = "leakmarker7q2z";

    /**
     * Root of the committed conformance inputs.
     */
    private static final Path CASES = Path.of("src", "test", "resources", "conformance");

    /**
     * Temporary directory below which the deep copy is made.
     */
    @TempDir
    Path temporary;

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("no message, note, help, location or exception text names a directory above the load")
    void noTextNamesTheDirectoriesAboveTheLoad() throws IOException {
        final Path deep = Files.createDirectories(this.temporary.resolve("a").resolve(MARKER).resolve("b")
                .resolve("c").resolve("d"));
        final List<Path> inputs = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(CASES)) {
            for (final Path source : (Iterable<Path>) walk::iterator) {
                final Path target = deep.resolve(CASES.relativize(source).toString());
                if (Files.isDirectory(source)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(source, target);
                    final String name = target.getFileName().toString();
                    if (name.endsWith(".xini") || name.endsWith(".ini")) {
                        inputs.add(target);
                    }
                }
            }
        }
        final List<String> leaks = new ArrayList<>();
        for (final Path input : inputs) {
            final String name = deep.relativize(input).toString();
            this.sweep(name, input, deep, ScriptMode.DENY, leaks);
            this.sweep(name, input, deep, ScriptMode.ALLOW, leaks);
        }
        assertThat(inputs).hasSizeGreaterThan(1000);
        assertThat(leaks).as("texts that name the directories above the load").isEmpty();
    }

    @Test
    @DisplayName("a failed save and an unreadable file name the file and nothing above the load")
    void saveAndReadFailuresNameTheFile() throws IOException {
        final Path deep = Files.createDirectories(this.temporary.resolve("a").resolve(MARKER).resolve("b"));
        final Path file = Files.writeString(deep.resolve("app.xini"), "#xini 1\nk = 1\n");
        final XiniLoader loader = Xini.loader().root(deep).build();
        final XiniConfig config = loader.load(file);
        config.set("k", 2);
        Files.writeString(file, "#xini 1\nk = 3\n");
        final List<String> leaks = new ArrayList<>();
        final XiniSaveResult conflict = config.trySave();
        collect("conflict", conflict.render(), leaks);
        collect("conflict", conflict.toString(), leaks);
        for (final XiniDiagnostic diagnostic : conflict.diagnostics()) {
            collect("conflict", text(diagnostic), leaks);
        }
        try {
            config.save();
        } catch (final XiniException exception) {
            collect("conflict", describe(exception), leaks);
        }
        Files.delete(file);
        final XiniLoadResult missing = loader.tryLoad(file);
        collect("missing", missing.render() + missing, leaks);
        assertThat(conflict.codes()).isNotEmpty();
        assertThat(leaks).isEmpty();
    }

    @Test
    @DisplayName("a script a host denies and a script that fails name the defining file and nothing above the load")
    void scriptAccessFailuresNameTheFile() throws IOException {
        final Path deep = Files.createDirectories(this.temporary.resolve("a").resolve(MARKER).resolve("b"));
        Files.writeString(deep.resolve("lib.xini"), "#xini 1\n#scripts allow\nn: int = ${ 1 / 0 }\nm: int = ${ 2 }\n");
        final Path root = Files.writeString(deep.resolve("app.xini"),
                "#xini 1\n#scripts allow\n#include 'lib.xini'\nbad: int = ${ \"x\" }\n");
        final List<String> leaks = new ArrayList<>();
        for (final ScriptMode mode : ScriptMode.values()) {
            final XiniLoader loader = Xini.loader().root(deep).scripts(mode).build();
            final XiniLoadResult result = loader.tryLoad(root);
            collect(mode + " result", result.render(), leaks);
            final XiniConfig config = result.configOrNull();
            if (config != null) {
                for (final String key : config.keys()) {
                    try {
                        config.getInt(key);
                    } catch (final XiniException exception) {
                        collect(mode + " " + key, describe(exception), leaks);
                    }
                }
            }
            for (final XiniDiagnostic diagnostic : loader.audit(root).diagnostics()) {
                collect(mode + " audit", text(diagnostic), leaks);
            }
        }
        assertThat(leaks).isEmpty();
    }

    /**
     * Loads and reads one input and records every text that holds the marker.
     *
     * @param name display name of the case
     * @param input the copied input
     * @param root the load's source root
     * @param mode host script ceiling
     * @param leaks receives one line per leaking text
     */
    private void sweep(@NotNull final String name, @NotNull final Path input, @NotNull final Path root,
                       @NotNull final ScriptMode mode, @NotNull final List<String> leaks) {
        final String label = name + " " + mode;
        try {
            final XiniLoader loader = Xini.loader().root(root).scripts(mode).build();
            final XiniLoadResult result = loader.tryLoad(input);
            collect(label, result.render() + result, leaks);
            for (final XiniDiagnostic diagnostic : result.diagnostics()) {
                collect(label, text(diagnostic), leaks);
            }
            final XiniConfig config = result.configOrNull();
            if (config != null) {
                for (final String key : config.keys()) {
                    try {
                        config.getString(key);
                    } catch (final XiniException exception) {
                        collect(label + " get " + key, describe(exception), leaks);
                    }
                }
                collect(label, config.toString(), leaks);
            }
            if (mode == ScriptMode.DENY) {
                final XiniAudit audit = loader.audit(input);
                for (final XiniDiagnostic diagnostic : audit.diagnostics()) {
                    collect(label + " audit", text(diagnostic), leaks);
                }
            }
        } catch (final XiniException exception) {
            collect(label + " thrown", describe(exception), leaks);
        } catch (final UncheckedIOException ignored) {
            // an unreadable fixture is not a naming question
        }
    }

    /**
     * Joins every text an exception offers.
     *
     * @param exception the exception
     * @return message, string form, rendering and the texts of its diagnostics
     */
    @NotNull
    private static String describe(@NotNull final XiniException exception) {
        final StringBuilder text = new StringBuilder(exception.getMessage()).append('\n').append(exception)
                .append('\n').append(exception.render());
        for (final XiniDiagnostic diagnostic : exception.diagnostics()) {
            text.append('\n').append(text(diagnostic));
        }
        return text.toString();
    }

    /**
     * Joins the texts of one diagnostic that are meant for people.
     *
     * @param diagnostic the diagnostic
     * @return message, file, help, source line and rendering
     */
    @NotNull
    private static String text(@NotNull final XiniDiagnostic diagnostic) {
        return diagnostic.message() + '\n' + diagnostic.file() + '\n' + diagnostic.help() + '\n'
                + diagnostic.sourceLine() + '\n' + diagnostic.render() + '\n' + diagnostic;
    }

    /**
     * Records a text that holds the marker.
     *
     * @param label what the text belongs to
     * @param text the text
     * @param leaks receives the record
     */
    private static void collect(@NotNull final String label, @NotNull final String text,
                                @NotNull final List<String> leaks) {
        final int at = text.indexOf(MARKER);
        if (at >= 0) {
            final int from = Math.max(0, at - 60);
            leaks.add(label + ": " + text.substring(from, Math.min(text.length(), at + 80)).replace('\n', ' '));
        }
    }
}
