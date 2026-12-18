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

import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Runs a modifier case through the facade: edits, a save, a reload of the saved bytes and the views of every read key.
 *
 * <p>The kind {@code runtime} prints one line per step:
 * <ul>
 *   <li>{@code set <path> ok} or {@code set <path> <code>} for each manifest edit on the loaded configuration;</li>
 *   <li>{@code save changed}, {@code save unchanged} or {@code save <codes>};</li>
 *   <li>{@code memory <path>=<value>} for each {@code access} path of a plain key, read with the manifest's getter
 *       from the edited configuration before the save, so that an in-memory overlay of a volatile key shows;</li>
 *   <li>{@code view <path> toString=<...> text=<...> typed=<...>} for each {@code access} path of a {@code secret}
 *       key, read from the edited configuration before the save: the untyped value's {@code toString} and
 *       {@code text}, then the typed {@code getString};</li>
 *   <li>{@code reload <path>=<value>} for each {@code access} path, read from a fresh load of the saved files; a
 *       secret key shows its masked {@code toString}.</li>
 * </ul>
 * The check requires every {@code view} line to mask both untyped views and to reveal the secret only through the
 * typed getter, and no other line to show the secret marker.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RuntimeCaseSubject implements CaseSubject {

    /**
     * Snapshot kind of this subject.
     */
    @NotNull
    static final String RUNTIME = "runtime";

    /**
     * Value every secret key of a runtime case holds, so that a leak shows as this word.
     */
    @NotNull
    static final String MARKER = "HUSH";

    /**
     * Required form of a view line: both untyped views masked, the typed read revealing the marker.
     */
    @NotNull
    private static final Pattern VIEW = Pattern.compile(
            "view \\S+ toString=\\Q" + XiniValue.MASK + "\\E text=\\Q" + XiniValue.MASK + "\\E typed=" + MARKER);

    /**
     * Shared stateless instance.
     */
    @NotNull
    private static final RuntimeCaseSubject INSTANCE = new RuntimeCaseSubject();

    /**
     * Creates the stateless subject.
     */
    private RuntimeCaseSubject() {
    }

    /**
     * Returns the shared subject.
     *
     * @return stateless runtime subject
     */
    @NotNull
    static RuntimeCaseSubject create() {
        return INSTANCE;
    }

    /**
     * Renders the steps of one case.
     *
     * @param subject case and parsed manifest
     * @param kind {@code runtime}
     * @return one line per step
     * @throws IllegalArgumentException if {@code kind} is not {@code runtime}
     * @throws AssertionError if the unedited input or the saved files do not load
     */
    @Override
    @NotNull
    public String snapshot(@NotNull final ConformanceCase subject, @NotNull final String kind) {
        if (!kind.equals(RUNTIME)) {
            throw new IllegalArgumentException("unsupported runtime snapshot kind: " + kind);
        }
        return run(subject);
    }

    /**
     * Reports whether the root of the case loads with an error.
     *
     * @param subject case and parsed manifest
     * @return {@code true} if the unedited load has an error
     */
    @Override
    public boolean hasErrors(@NotNull final ConformanceCase subject) {
        return SaveCaseSubject.load(subject, SaveCaseSubject.files(subject)).hasErrors();
    }

    /**
     * Requires the views of every secret key to stay masked and the marker to show nowhere else.
     *
     * @param subject case and parsed manifest
     * @throws AssertionError if a view reveals the secret or another line shows the marker
     */
    @Override
    public void check(@NotNull final ConformanceCase subject) {
        verify(subject.name(), run(subject));
    }

    /**
     * Checks a rendered runtime listing against the masking rule.
     *
     * @param name case name for messages
     * @param listing runtime listing
     * @throws AssertionError if a view reveals the secret or another line shows the marker
     */
    static void verify(@NotNull final String name, @NotNull final String listing) {
        Objects.requireNonNull(name, "name");
        for (final String line : listing.split("\n", -1)) {
            if (line.startsWith("view ")) {
                if (!VIEW.matcher(line).matches()) {
                    throw new AssertionError(name + ": a secret view masks both untyped views and reveals the "
                            + "value only through the typed getter, got: " + line);
                }
            } else if (line.contains(MARKER)) {
                throw new AssertionError(name + ": a step outside the secret views shows the secret: " + line);
            }
        }
    }

    /**
     * Edits, saves and reloads one case.
     *
     * @param subject case and parsed manifest
     * @return one line per step
     * @throws AssertionError if the unedited input or the saved files do not load
     */
    @NotNull
    private static String run(@NotNull final ConformanceCase subject) {
        final SaveCaseSubject.Run run = SaveCaseSubject.run(subject, config -> memory(subject, config));
        final List<CaseManifest.Edit> edits = subject.manifest().edits();
        final StringBuilder result = new StringBuilder();
        for (final String line : run.outcome()) {
            if (line.startsWith("edit ")) {
                final String rest = line.substring("edit ".length());
                final int index = Integer.parseInt(rest.substring(0, rest.indexOf(' ')));
                result.append("set ").append(pathOf(edits.get(index))).append(rest.substring(rest.indexOf(' ')));
            } else {
                result.append(line);
            }
        }
        result.append(run.reads());
        final XiniLoadResult reloaded = SaveCaseSubject.load(subject, run.files());
        if (reloaded.hasErrors()) {
            throw new AssertionError(subject.name() + ": the saved files load without an error, got "
                    + reloaded.codes());
        }
        final XiniConfig config = reloaded.config();
        for (final CaseManifest.Access access : subject.manifest().access()) {
            final String path = access.path();
            final XiniValue value = config.getValue(path);
            result.append("reload ").append(path).append('=')
                    .append(value instanceof XiniValue.Secret ? value.toString() : read(config, access))
                    .append('\n');
        }
        return result.toString();
    }

    /**
     * Reads every access of the case from the edited configuration, before it is saved.
     *
     * <p>A secret key is shown as a view line: both untyped views and the typed read. Every other key is a memory line
     * with its typed value, so an in-memory overlay of a volatile key shows before it is ever written.
     *
     * @param subject case and parsed manifest
     * @param config edited configuration in memory
     * @return one line per access
     */
    @NotNull
    private static String memory(@NotNull final ConformanceCase subject, @NotNull final XiniConfig config) {
        final StringBuilder lines = new StringBuilder();
        for (final CaseManifest.Access access : subject.manifest().access()) {
            final String path = access.path();
            final XiniValue value = config.getValue(path);
            if (value instanceof XiniValue.Secret) {
                lines.append("view ").append(path).append(" toString=").append(value)
                        .append(" text=").append(value.text())
                        .append(" typed=").append(config.getString(path)).append('\n');
            } else {
                lines.append("memory ").append(path).append('=').append(read(config, access)).append('\n');
            }
        }
        return lines.toString();
    }

    /**
     * Reads one access with the getter the manifest names.
     *
     * @param config configuration to read
     * @param access path and getter
     * @return the read value as text
     * @throws AssertionError if the getter is not one of the scalar getters
     */
    @NotNull
    private static String read(@NotNull final XiniConfig config, @NotNull final CaseManifest.Access access) {
        final String path = access.path();
        return switch (access.getter()) {
            case "string" -> config.getString(path);
            case "int" -> Integer.toString(config.getInt(path));
            case "long" -> Long.toString(config.getLong(path));
            case "bool" -> Boolean.toString(config.getBoolean(path));
            case "double" -> Double.toString(config.getDouble(path));
            case "duration" -> config.getDuration(path).toString();
            case "size" -> Long.toString(config.getSize(path));
            default -> throw new AssertionError("a runtime case reads with a scalar getter, not " + access.getter());
        };
    }

    /**
     * Names the path of one edit as the manifest wrote it.
     *
     * @param edit manifest edit
     * @return dotted path, or the segments joined by dots
     */
    @NotNull
    private static String pathOf(@NotNull final CaseManifest.Edit edit) {
        final String path = edit.path();
        return path != null ? path : String.join(".", edit.segments());
    }
}
