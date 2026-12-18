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
import de.splatgames.aether.xini.read.XiniEntry;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.cli.XiniMain;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Runs {@code xini migrate} on one input through the command-line entry and reads what it wrote.
 *
 * <p>The command is the only public route to the migration. Each run writes the input as {@code input.ini} into a
 * fresh directory, runs {@code migrate --profile <id> input.ini} there and keeps the exit status, the bytes of
 * {@code input.xini} when the command wrote it, and every diagnostic code it printed, in order. The directory is
 * removed afterwards.
 *
 * <p>The model views {@link #iniModel(byte[], XiniProfile)} and {@link #xiniModel(byte[])} are what the migration
 * must keep: the section paths and the string view of every entry, each sorted by path. Both load from memory with
 * scripts denied, so nothing is included and nothing runs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MigrateRun {

    /**
     * Upper bound of sections visited by one model walk.
     */
    private static final int MAX_SECTIONS = 100_000;

    /**
     * A diagnostic code as the command prints it.
     */
    @NotNull
    private static final Pattern CODE = Pattern.compile("XINI[0-9]{4}");

    /**
     * Exit status of the command.
     */
    private final int status;

    /**
     * Bytes the command wrote, or {@code null} when it wrote nothing.
     */
    private final byte @Nullable [] written;

    /**
     * Diagnostic codes the command printed, in order.
     */
    @NotNull
    @Unmodifiable
    private final List<String> codes;

    /**
     * Keeps one finished run.
     *
     * @param status exit status
     * @param written bytes written, or {@code null}
     * @param codes printed codes in order
     */
    private MigrateRun(final int status, @Nullable final byte[] written, @NotNull final List<String> codes) {
        this.status = status;
        this.written = written;
        this.codes = List.copyOf(codes);
    }

    /**
     * Migrates input bytes under a profile in a fresh directory below a parent.
     *
     * @param input exact bytes of the INI file
     * @param profile profile passed with {@code --profile}
     * @param parent directory receiving the fresh working directory of the run
     * @return the run
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if the working directory cannot be prepared, read or removed
     */
    @NotNull
    static MigrateRun of(@NotNull final byte[] input,
                         @NotNull final XiniProfile profile,
                         @NotNull final Path parent) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(parent, "parent");
        try {
            final Path working = Files.createTempDirectory(parent, "migrate");
            final Path source = working.resolve("input.ini");
            final Path target = working.resolve("input.xini");
            Files.write(source, input);
            final StringBuilder out = new StringBuilder();
            final StringBuilder err = new StringBuilder();
            final int status = XiniMain.run(List.of("migrate", "--profile", profile.id(), "input.ini"), out, err,
                    working);
            final byte[] written = Files.isRegularFile(target) ? Files.readAllBytes(target) : null;
            Files.deleteIfExists(target);
            Files.deleteIfExists(source);
            Files.delete(working);
            final List<String> codes = new ArrayList<>();
            final Matcher matcher = CODE.matcher(err);
            while (matcher.find()) {
                codes.add(matcher.group());
            }
            return new MigrateRun(status, written, codes);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot run migrate below " + parent, exception);
        }
    }

    /**
     * Returns the exit status.
     *
     * @return exit status of the command
     */
    int status() {
        return this.status;
    }

    /**
     * Returns the bytes the command wrote.
     *
     * @return a copy of the written bytes, or {@code null} when nothing was written
     */
    byte @Nullable [] written() {
        return this.written == null ? null : this.written.clone();
    }

    /**
     * Returns the printed diagnostic codes.
     *
     * @return codes in the order printed
     */
    @NotNull
    @Unmodifiable
    List<String> codes() {
        return this.codes;
    }

    /**
     * Loads input bytes at INI level under a profile.
     *
     * @param input exact bytes of the INI file
     * @param profile profile of the load
     * @return the load result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static XiniLoadResult iniLoad(@NotNull final byte[] input, @NotNull final XiniProfile profile) {
        return Xini.loader().level(XiniLevel.INI).profile(Objects.requireNonNull(profile, "profile"))
                .scripts(ScriptMode.DENY).tryLoad(XiniSource.bytes("input.ini", input));
    }

    /**
     * Renders the model of input bytes loaded at INI level under a profile.
     *
     * @param input exact bytes of the INI file
     * @param profile profile of the load
     * @return the model view, or {@code null} when the load has errors
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    static String iniModel(@NotNull final byte[] input, @NotNull final XiniProfile profile) {
        final XiniLoadResult loaded = iniLoad(input, profile);
        return loaded.hasErrors() ? null : model(loaded.config());
    }

    /**
     * Renders the model of migrated bytes loaded as a XINI file with the default profile.
     *
     * @param written bytes the migration wrote
     * @return the model view, or a line {@code errors <codes>} when the load has errors
     * @throws NullPointerException if {@code written} is {@code null}
     */
    @NotNull
    static String xiniModel(@NotNull final byte[] written) {
        final XiniLoadResult loaded = Xini.loader().scripts(ScriptMode.DENY)
                .tryLoad(XiniSource.bytes("input.xini", written));
        return loaded.hasErrors() ? "errors " + loaded.codes() + '\n' : model(loaded.config());
    }

    /**
     * Renders section paths and entry string views, each sorted by path.
     *
     * <p>One line {@code section <segments>} per section, then one line {@code entry <segments> = <text>} per entry,
     * the text escaped like a model snapshot. A computed entry reads {@code ${}}, an entry whose value cannot be read
     * reads {@code !<code>}.
     *
     * @param root root section of a loaded configuration
     * @return the model view
     */
    @NotNull
    private static String model(@NotNull final XiniSection root) {
        final TreeMap<XiniPath, String> lines = new TreeMap<>();
        final Deque<XiniSection> pending = new ArrayDeque<>(root.sections());
        int visited = 0;
        while (!pending.isEmpty()) {
            if (++visited > MAX_SECTIONS) {
                throw new IllegalStateException("more than " + MAX_SECTIONS + " sections");
            }
            final XiniSection section = pending.removeFirst();
            final String path = ModelSnapshots.escape(section.path().segments().toString());
            lines.put(section.path(), "section " + path + '\n');
            pending.addAll(section.sections());
        }
        final StringBuilder result = new StringBuilder();
        lines.values().forEach(result::append);
        lines.clear();
        for (final XiniEntry entry : root.entries()) {
            String text;
            if (entry.isComputed()) {
                text = "${}";
            } else {
                try {
                    text = ModelSnapshots.escape(entry.value().text());
                } catch (final XiniException exception) {
                    text = '!' + exception.code();
                }
            }
            final String path = ModelSnapshots.escape(entry.path().segments().toString());
            lines.put(entry.path(), "entry " + path + " = " + text + '\n');
        }
        lines.values().forEach(result::append);
        return result.toString();
    }

    /**
     * Decodes written bytes for a message.
     *
     * @param bytes bytes to show
     * @return the bytes as UTF-8 text
     */
    @NotNull
    static String shown(@NotNull final byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
