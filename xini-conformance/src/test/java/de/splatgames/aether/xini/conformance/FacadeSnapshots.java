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
import de.splatgames.aether.xini.read.XiniEntry;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Renders the {@code facade} snapshot: what the public API answers for every entry of a load under its host ceiling.
 *
 * <p>The case is loaded through {@link Xini#loader()} on in-memory files, with {@code scripts(ceiling)} when the host
 * grants more than {@code deny} and without it when the host is silent. Each entry of {@link XiniConfig#keys()} gives
 * one line {@code path computed=<b> text=<"source" | throws CODE> get=<value | denied CODE reason | failed CODE |
 * throws CODE>}. The text is {@link XiniConfig#getScriptText(String)} with its position, and the value is the typed
 * getter {@link XiniConfig#getString(String)}. A secret entry prints {@code ***} in place of its text and its value; a
 * code is printed as it is, since no code is a view of the secret. A load that fails prints one line
 * {@code load failed} with its codes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FacadeSnapshots {

    /**
     * Snapshot kind of the facade answers per entry.
     */
    static final String FACADE = "facade";

    /**
     * Prevents instances of the utility.
     */
    private FacadeSnapshots() {
    }

    /**
     * Renders the facade snapshot of a directory case with its files, root, level, profile and host ceiling.
     *
     * <p>The case runs on the closure tier and, unless it is listed in {@link IsolatedTiers#EXCLUSIONS}, on the
     * isolated tier, and both have to give the same text.
     *
     * @param subject case and parsed manifest
     * @return snapshot text, one line per entry
     * @throws AssertionError if the two tiers differ
     */
    @NotNull
    static String ofCase(@NotNull final ConformanceCase subject) {
        return ofCase(subject, !IsolatedTiers.EXCLUSIONS.containsKey(subject.name()));
    }

    /**
     * Renders the facade snapshot of a directory case on the closure tier and, if asked, on the isolated tier too.
     *
     * @param subject case and parsed manifest
     * @param isolated whether the isolated tier runs and has to give the same text
     * @return snapshot text of the closure tier, one line per entry
     * @throws AssertionError if the two tiers differ
     */
    @NotNull
    static String ofCase(@NotNull final ConformanceCase subject, final boolean isolated) {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        for (final String file : subject.files()) {
            files.put(file, subject.bytes(file));
        }
        final ScriptMode ceiling = subject.manifest().host().ceiling().fallback();
        final String closure = facade(files, subject.manifest().root(), subject.manifest().level(),
                subject.manifest().profile(), ceiling, null);
        if (!isolated) {
            return closure;
        }
        return IsolatedTiers.agree(FACADE, closure, facade(files, subject.manifest().root(),
                subject.manifest().level(), subject.manifest().profile(), ceiling, IsolatedTiers.factory(
                        new CaseHost(ScriptCeiling.of(ceiling), false, null,
                                XiniLoadOptions.NO_INI_SECTION_SEPARATOR))));
    }

    /**
     * Loads files through the facade under one ceiling and renders the answers for every entry.
     *
     * @param files UTF-8 file bytes keyed by relative name
     * @param root name of the root file
     * @param level level of the root file
     * @param profile INI loader profile
     * @param ceiling host ceiling; {@code deny} leaves the loader silent
     * @return snapshot text, one line per entry
     * @throws IllegalArgumentException if the root is not one of the files
     */
    @NotNull
    static String facade(@NotNull final Map<String, byte[]> files, @NotNull final String root,
                         @NotNull final XiniLevel level, @NotNull final XiniProfile profile,
                         @NotNull final ScriptMode ceiling) {
        return facade(files, root, level, profile, ceiling, null);
    }

    /**
     * Loads files through the facade under one ceiling, running the scripts with an executor factory, and renders
     * the answers for every entry.
     *
     * @param files UTF-8 file bytes keyed by relative name
     * @param root name of the root file
     * @param level level of the root file
     * @param profile INI loader profile
     * @param ceiling host ceiling; {@code deny} leaves the loader silent
     * @param factory executor factory whose policy the loader adopts, or {@code null} for the in-process default
     * @return snapshot text, one line per entry
     * @throws IllegalArgumentException if the root is not one of the files
     */
    @NotNull
    private static String facade(@NotNull final Map<String, byte[]> files, @NotNull final String root,
                                 @NotNull final XiniLevel level, @NotNull final XiniProfile profile,
                                 @NotNull final ScriptMode ceiling, @Nullable final ScriptExecutorFactory factory) {
        final byte[] rootBytes = files.get(Objects.requireNonNull(root, "root"));
        if (rootBytes == null) {
            throw new IllegalArgumentException("root '" + root + "' is not a file of the case");
        }
        final XiniMemoryFiles memory = XiniMemoryFiles.create();
        for (final Map.Entry<String, byte[]> file : files.entrySet()) {
            if (!file.getKey().equals(root)) {
                memory.putBytes(file.getKey(), file.getValue());
            }
        }
        final XiniLoader.Builder silent = Xini.loader().files(memory).level(level).profile(profile);
        final XiniLoader.Builder builder;
        if (factory != null) {
            builder = silent.executor(factory);
        } else {
            builder = Objects.requireNonNull(ceiling, "ceiling") == ScriptMode.DENY ? silent : silent.scripts(ceiling);
        }
        final XiniLoadResult result = builder.build().tryLoad(XiniSource.bytes(root, rootBytes));
        final XiniConfig config = result.configOrNull();
        if (config == null) {
            return "load failed " + String.join(" ", result.codes()) + "\n";
        }
        final List<String> keys = config.keys();
        final List<XiniEntry> entries = config.entries();
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < keys.size(); index++) {
            final String path = keys.get(index);
            final boolean secret = entries.get(index).fileValue() instanceof XiniValue.Secret;
            text.append(path).append(" computed=").append(config.isComputed(path))
                    .append(" text=").append(scriptText(config, path, secret))
                    .append(" get=").append(typed(config, path, secret)).append('\n');
        }
        return text.toString();
    }

    /**
     * Renders the script text answer of one path.
     *
     * @param config loaded configuration
     * @param path canonical key path
     * @param secret whether the entry is secret
     * @return position and quoted escaped source, {@code ***} for a secret, or {@code throws CODE}
     */
    @NotNull
    private static String scriptText(@NotNull final XiniConfig config, @NotNull final String path,
                                     final boolean secret) {
        try {
            final ScriptText text = config.getScriptText(path);
            if (secret) {
                return XiniValue.MASK;
            }
            return text.line() + ":" + text.column() + " \"" + ExecutionSnapshots.escape(text.source()) + '"';
        } catch (final XiniException exception) {
            return "throws " + exception.code();
        }
    }

    /**
     * Renders the typed getter answer of one path.
     *
     * @param config loaded configuration
     * @param path canonical key path
     * @param secret whether the entry is secret
     * @return escaped string value, {@code ***} for a secret, or the code and kind of the exception
     */
    @NotNull
    private static String typed(@NotNull final XiniConfig config, @NotNull final String path, final boolean secret) {
        try {
            final String value = config.getString(path);
            return secret ? XiniValue.MASK : '"' + ExecutionSnapshots.escape(value) + '"';
        } catch (final XiniScriptDeniedException exception) {
            return "denied " + exception.code() + ' '
                    + exception.reason().name().toLowerCase(Locale.ROOT).replace('_', '-');
        } catch (final XiniScriptFailedException exception) {
            return "failed " + exception.code();
        } catch (final XiniException exception) {
            return "throws " + exception.code();
        }
    }
}
