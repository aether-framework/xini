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
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Loads a case through the facade from memory files, applies its edits, saves, and reports what was written.
 *
 * <p>Kinds:
 * <ul>
 *   <li>{@code saved} - the bytes of the root file after the save; {@code saved-<stem>} - the bytes of the one case
 *       file whose name without its extension is {@code <stem>};</li>
 *   <li>{@code written} - one line {@code <file>\t<writeCount>} per case file, in name order;</li>
 *   <li>{@code outcome} - one line {@code edit <index> ok} or {@code edit <index> <code>} per edit, then
 *       {@code save changed}, {@code save unchanged} or {@code save <codes>};</li>
 *   <li>{@code preview} - what {@code previewSave()} reported before the save: one line per file with its status and
 *       one indented line per edit with its line, offset, length and escaped replacement.</li>
 * </ul>
 *
 * <p>The check requires that a file nobody wrote keeps its bytes, that no write changes a directive line, and that a
 * case holding the secret marker never shows it in the preview.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SaveCaseSubject implements CaseSubject {

    /**
     * Shared stateless subject.
     */
    @NotNull
    private static final SaveCaseSubject INSTANCE = new SaveCaseSubject();

    /**
     * A directive line: a hash sign at the start of the line followed by a directive name.
     */
    private static final Pattern DIRECTIVE = Pattern.compile(
            "[ \\t]*#(xini|if|ifdef|ifndef|elif|else|endif|define|undef|include|scripts|error|warning)\\b.*");

    /**
     * Prevents subjects other than the shared instance.
     */
    private SaveCaseSubject() {
    }

    /**
     * Returns the shared save subject.
     *
     * @return stateless subject
     */
    @NotNull
    static SaveCaseSubject create() {
        return INSTANCE;
    }

    /**
     * Produces a text kind of one fresh run of the case.
     *
     * @param subject case and parsed manifest
     * @param kind {@code written}, {@code outcome} or {@code preview}
     * @return newline-terminated lines, or the empty text
     * @throws AssertionError if the kind is not produced by save cases or the input does not load
     */
    @NotNull
    @Override
    public String snapshot(@NotNull final ConformanceCase subject, @NotNull final String kind) {
        final Run run = run(subject);
        return switch (kind) {
            case "written" -> written(subject, run.files());
            case "outcome" -> String.join("", run.outcome());
            case "preview" -> preview(run.preview());
            default -> throw new AssertionError(subject.name() + ": save cases do not produce kind '" + kind + "'");
        };
    }

    /**
     * Returns the bytes one case file holds after the edits and the save.
     *
     * @param subject case and parsed manifest
     * @param kind {@code saved} or {@code saved-<stem>}
     * @return the file bytes, or {@code null} for any other kind
     * @throws AssertionError if no single case file has the stem, or the input does not load
     */
    @Override
    public byte @Nullable [] bytes(@NotNull final ConformanceCase subject, @NotNull final String kind) {
        if (!ConformanceLayout.isByteKind(kind) || !kind.startsWith("saved")) {
            return null;
        }
        final String file = kind.equals("saved") ? subject.manifest().root()
                : fileOfStem(subject, kind.substring("saved-".length()));
        return run(subject).files().bytes(file);
    }

    /**
     * Reports whether the unedited case loads with an error.
     *
     * @param subject case and parsed manifest
     * @return error presence
     */
    @Override
    public boolean hasErrors(@NotNull final ConformanceCase subject) {
        return load(subject, files(subject)).hasErrors();
    }

    /**
     * Requires the level to match the root, untouched files to keep their bytes, directive lines to survive every
     * write, and the secret marker to stay out of the preview.
     *
     * @param subject case and parsed manifest
     * @throws AssertionError if one of the rules is broken
     */
    @Override
    public void check(@NotNull final ConformanceCase subject) {
        final boolean ini = subject.manifest().root().endsWith(".ini");
        if (ini != (subject.manifest().level() == XiniLevel.INI)) {
            throw new AssertionError(subject.name() + ": the level must match the extension of the root");
        }
        if (subject.manifest().expectErrors()) {
            return;
        }
        final Run run = run(subject);
        boolean marker = false;
        for (final String file : subject.files()) {
            final byte[] before = subject.bytes(file);
            final byte[] after = run.files().bytes(file);
            if (run.files().writeCount(file) == 0 && !Arrays.equals(before, after)) {
                throw new AssertionError(subject.name() + ": " + file + " changed without a write");
            }
            final List<String> left = directives(before);
            final List<String> right = directives(after);
            if (!left.equals(right)) {
                throw new AssertionError(subject.name() + ": the save changed directive lines of " + file
                        + ": " + left + " -> " + right);
            }
            marker |= SecretViews.containsWindow(new String(before, StandardCharsets.UTF_8), SecretViews.MARKER);
            marker |= SecretViews.containsWindow(new String(after, StandardCharsets.UTF_8), SecretViews.MARKER);
        }
        if (marker || editsCarryMarker(subject)) {
            final String views = preview(run.preview()) + run.preview() + run.preview().render();
            if (SecretViews.containsWindow(views, SecretViews.MARKER)) {
                throw new AssertionError(subject.name() + ": the save preview shows the secret marker");
            }
        }
    }

    /**
     * Loads, edits and saves the case once with fresh memory files.
     *
     * @param subject case and parsed manifest
     * @return the memory files after the save, the outcome lines, the preview taken before the save, the save result
     *         and the exceptions of refused edits
     * @throws AssertionError if the unedited input does not load
     */
    @NotNull
    static Run run(@NotNull final ConformanceCase subject) {
        return run(subject, config -> "");
    }

    /**
     * Loads, edits and saves the case once with fresh memory files, reading the edited configuration before the save.
     *
     * @param subject case and parsed manifest
     * @param beforeSave reads the edited in-memory configuration after the last edit and before the save
     * @return the memory files after the save, the outcome lines, the preview, the save result, the exceptions of
     *         refused edits and the text that {@code beforeSave} returned
     * @throws AssertionError if the unedited input does not load
     */
    @NotNull
    static Run run(@NotNull final ConformanceCase subject,
                   @NotNull final Function<XiniConfig, String> beforeSave) {
        final XiniMemoryFiles files = files(subject);
        final XiniLoadResult loaded = load(subject, files);
        if (loaded.hasErrors()) {
            throw new AssertionError(subject.name() + ": a save case loads without an error, got " + loaded.codes());
        }
        final XiniConfig config = loaded.config();
        final List<String> outcome = new ArrayList<>();
        final List<XiniException> refusals = new ArrayList<>();
        final List<CaseManifest.Edit> edits = subject.manifest().edits();
        for (int index = 0; index < edits.size(); index++) {
            try {
                apply(subject, config, edits.get(index));
                outcome.add("edit " + index + " ok\n");
            } catch (final XiniException exception) {
                outcome.add("edit " + index + ' ' + exception.code() + '\n');
                refusals.add(exception);
            }
        }
        final String reads = beforeSave.apply(config);
        final XiniSaveResult preview = config.previewSave();
        final XiniSaveResult saved = config.trySave();
        if (saved.hasErrors()) {
            outcome.add("save " + String.join(",", saved.codes()) + '\n');
        } else {
            outcome.add(saved.changed() ? "save changed\n" : "save unchanged\n");
        }
        return new Run(files, List.copyOf(outcome), preview, saved, refusals, reads);
    }

    /**
     * Applies one manifest edit to a configuration.
     *
     * @param subject case, for the quantity type lookup failure
     * @param config loaded configuration
     * @param edit edit to apply
     * @throws AssertionError if a quantity edit names a type that no file declares
     */
    private static void apply(@NotNull final ConformanceCase subject,
                              @NotNull final XiniConfig config,
                              @NotNull final CaseManifest.Edit edit) {
        if (edit.remove()) {
            config.remove(Objects.requireNonNull(edit.path(), "path"));
            return;
        }
        final XiniPath path = edit.path() != null ? XiniPath.parse(edit.path())
                : XiniPath.of(edit.segments().toArray(String[]::new));
        final Object value = Objects.requireNonNull(edit.value(), "value");
        if (value instanceof final CaseManifest.Quantity quantity) {
            final XiniType type = config.snapshot().findQuantityType(quantity.type());
            if (type == null) {
                throw new AssertionError(subject.name() + ": no file declares quantity type " + quantity.type());
            }
            config.set(path, XiniQuantity.of(type, quantity.count()));
            return;
        }
        config.set(path, value);
    }

    /**
     * Renders the write counts of every case file.
     *
     * @param subject case whose content files are listed
     * @param files memory files after the save
     * @return one line per file in name order
     */
    @NotNull
    private static String written(@NotNull final ConformanceCase subject, @NotNull final XiniMemoryFiles files) {
        final StringBuilder text = new StringBuilder();
        for (final String file : subject.files()) {
            text.append(file).append('\t').append(files.writeCount(file)).append('\n');
        }
        return text.toString();
    }

    /**
     * Renders a save preview with one line per file and one indented line per edit.
     *
     * @param preview result of {@code previewSave()}
     * @return newline-terminated lines, the codes first when the preview has errors
     */
    @NotNull
    static String preview(@NotNull final XiniSaveResult preview) {
        final StringBuilder text = new StringBuilder();
        for (final String code : preview.codes()) {
            text.append("error ").append(code).append('\n');
        }
        for (final XiniSaveResult.FileOutcome file : preview.files()) {
            text.append(file.file().name()).append(' ')
                    .append(file.status().name().toLowerCase(Locale.ROOT)).append('\n');
            for (final XiniSaveResult.Edit edit : file.edits()) {
                text.append("  ").append(edit.line()).append(' ').append(edit.offset()).append('+')
                        .append(edit.length()).append(' ').append(escape(edit.replacement())).append('\n');
            }
        }
        return text.toString();
    }

    /**
     * Escapes backslashes and line breaks so that one replacement stays on one line.
     *
     * @param text replacement text
     * @return escaped text
     */
    @NotNull
    private static String escape(@NotNull final String text) {
        return text.replace("\\", "\\\\").replace("\r", "\\r").replace("\n", "\\n").replace("\t", "\\t");
    }

    /**
     * Collects the directive lines of a file in order.
     *
     * @param bytes encoded file
     * @return directive lines without their terminators
     */
    @NotNull
    private static List<String> directives(@NotNull final byte[] bytes) {
        final List<String> result = new ArrayList<>();
        for (final String line : new String(bytes, StandardCharsets.UTF_8).split("\r\n|\r|\n", -1)) {
            if (DIRECTIVE.matcher(line).matches()) {
                result.add(line);
            }
        }
        return result;
    }

    /**
     * Reports whether an edit sets the secret marker.
     *
     * @param subject case and parsed manifest
     * @return whether a string edit contains the marker
     */
    private static boolean editsCarryMarker(@NotNull final ConformanceCase subject) {
        for (final CaseManifest.Edit edit : subject.manifest().edits()) {
            if (edit.value() instanceof final String text && SecretViews.containsWindow(text, SecretViews.MARKER)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Finds the one case file whose name without its extension is a stem.
     *
     * @param subject case and parsed manifest
     * @param stem requested stem
     * @return relative file name
     * @throws AssertionError if no file or more than one file has the stem
     */
    @NotNull
    private static String fileOfStem(@NotNull final ConformanceCase subject, @NotNull final String stem) {
        final List<String> found = new ArrayList<>();
        for (final String file : subject.files()) {
            final int dot = file.lastIndexOf('.');
            if ((dot < 0 ? file : file.substring(0, dot)).equals(stem)) {
                found.add(file);
            }
        }
        if (found.size() != 1) {
            throw new AssertionError(subject.name() + ": kind 'saved-" + stem + "' needs exactly one file of that stem,"
                    + " found " + found);
        }
        return found.getFirst();
    }

    /**
     * Copies every case file into fresh memory files.
     *
     * @param subject case and parsed manifest
     * @return memory files holding the case files under their relative names
     */
    @NotNull
    static XiniMemoryFiles files(@NotNull final ConformanceCase subject) {
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        for (final String file : subject.files()) {
            files.putBytes(file, subject.bytes(file));
        }
        return files;
    }

    /**
     * Loads the root of a case through the facade under its profile and the limits of its host.
     *
     * @param subject case and parsed manifest
     * @param files memory files holding the case
     * @return load result
     * @see DiagnosticCaseSubject#load(ConformanceCase)
     */
    @NotNull
    static XiniLoadResult load(@NotNull final ConformanceCase subject, @NotNull final XiniMemoryFiles files) {
        // The same facade loader is built from the manifest in DiagnosticCaseSubject.load; change both together.
        return Xini.loader().profile(subject.manifest().profile()).limits(subject.manifest().host().xiniLimits())
                .build().tryLoad(XiniSource.memory(files, subject.manifest().root()));
    }

    /**
     * Reports that a save case may carry the {@code limits} of a host; no other host setting has an effect on a
     * load that is saved.
     *
     * @return always {@code true}
     */
    @Override
    public boolean acceptsHost() {
        return true;
    }

    /**
     * One run of a case: the files after the save, the outcome lines, the preview taken before the save, the save
     * result and the exceptions of refused edits.
     *
     * @param files memory files after the save
     * @param outcome newline-terminated outcome lines
     * @param preview preview taken after the edits and before the save
     * @param saved result of the save itself
     * @param refusals exceptions thrown by refused edits, in edit order
     * @param reads text of the reads taken from the edited configuration before the save
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Run(@NotNull XiniMemoryFiles files,
               @NotNull @Unmodifiable List<String> outcome,
               @NotNull XiniSaveResult preview,
               @NotNull XiniSaveResult saved,
               @NotNull @Unmodifiable List<XiniException> refusals,
               @NotNull String reads) {

        /**
         * Rejects missing components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Run {
            Objects.requireNonNull(files, "files");
            outcome = List.copyOf(Objects.requireNonNull(outcome, "outcome"));
            Objects.requireNonNull(preview, "preview");
            Objects.requireNonNull(saved, "saved");
            refusals = List.copyOf(Objects.requireNonNull(refusals, "refusals"));
            Objects.requireNonNull(reads, "reads");
        }
    }
}
