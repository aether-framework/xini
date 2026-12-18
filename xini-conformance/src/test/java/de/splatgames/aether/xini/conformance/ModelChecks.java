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

import de.splatgames.aether.nodes.testkit.Golden;
import de.splatgames.aether.nodes.testkit.corpus.CaseCheck;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Applies the model invariants of every loader profile and compares ordinary rendered snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModelChecks {

    /**
     * Prevents instantiation of the invariant utility.
     */
    private ModelChecks() {
    }

    /**
     * Requires a successful, complete INI-level load whose scalar winners are the last written occurrences.
     *
     * @param name case name prefixed to assertion failures
     * @param load model load to inspect
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if the load violates a reference-profile invariant
     */
    static void conforming(@NotNull final String name, @NotNull final IniLoad load) {
        conforming(name, load, XiniProfile.INI_1);
    }

    /**
     * Requires a successful, complete INI-level load whose scalar winners are the ones a loader profile selects.
     *
     * <p>Under {@link XiniProfile#WINDOWS} the first occurrence that has a value wins, or the first one when none has
     * a value. Under every other profile the last one wins. The expected winner is derived from the declarations in
     * file order, so a load made under another profile fails here.
     *
     * @param name case name prefixed to assertion failures
     * @param load model load to inspect
     * @param profile loader profile whose winner rule applies
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if the load violates an invariant of the profile
     */
    static void conforming(@NotNull final String name,
                           @NotNull final IniLoad load,
                           @NotNull final XiniProfile profile) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(profile, "profile");
        if (!load.snapshot().isLoaded()) {
            throw new AssertionError(name + ": is not loaded");
        }
        if (load.snapshot().isTruncated()) {
            throw new AssertionError(name + ": is truncated");
        }
        final XiniDocument root = load.graph().root();
        if (root == null || root.level() != XiniLevel.INI) {
            throw new AssertionError(name + ": is not read at INI level");
        }
        if (!root.syntax().text().equals(root.text())) {
            throw new AssertionError(name + ": model tree text differs from the source text");
        }
        final boolean firstWins = profile == XiniProfile.WINDOWS;
        final Map<XiniPath, Declaration> winners = new HashMap<>();
        final Map<XiniPath, Integer> seen = new HashMap<>();
        final Map<XiniPath, Integer> winning = new HashMap<>();
        for (final Declaration declaration : load.declarations()) {
            final XiniPath path = declaration.path();
            final int occurrence = seen.merge(path, 1, Integer::sum) - 1;
            final Declaration earlier = winners.get(path);
            if (earlier == null || !firstWins || (!earlier.hasValue() && declaration.hasValue())) {
                winners.put(path, declaration);
                winning.put(path, occurrence);
            }
        }
        if (load.snapshot().size() != winners.size()) {
            throw new AssertionError(name + ": snapshot has " + load.snapshot().size() + " paths for "
                    + winners.size() + " distinct declaration paths");
        }
        for (final ResolvedEntry entry : load.snapshot().entries()) {
            final Declaration declaration = winners.get(entry.path());
            if (declaration == null) {
                throw new AssertionError(name + ": resolved path has no declaration: " + entry.path());
            }
            if (entry.winner().occurrence() != winning.get(entry.path())) {
                throw new AssertionError(name + ": winner of " + entry.path() + " is not the "
                        + (firstWins ? "first" : "last") + " occurrence");
            }
            if (entry.hasValue() != declaration.hasValue()) {
                throw new AssertionError(name + ": winner of " + entry.path() + " changes value presence");
            }
            if (entry.hasValue() && !Objects.requireNonNull(entry.value()).text()
                    .equals(Objects.requireNonNull(declaration.value()).text())) {
                throw new AssertionError(name + ": winner of " + entry.path() + " changes the string value");
            }
        }
    }

    /**
     * Requires XINI primary codes and structurally renderable diagnostics.
     *
     * @param name case name used in diagnostic failures
     * @param load model load to inspect
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if a diagnostic is malformed or carries another primary code space
     */
    static void diagnostics(@NotNull final String name, @NotNull final IniLoad load) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(load, "load");
        try {
            SyntaxChecks.primaryCodes(name, load.diagnostics());
            SyntaxChecks.wellFormed(load.diagnostics(), load.graph().sources());
        } catch (final AssertionError failure) {
            throw prefixed(name, failure);
        }
    }

    /**
     * Requires two fresh loads of equal bytes to produce equal snapshots and all three equal text forms.
     *
     * @param name case name prefixed to assertion failures
     * @param bytes exact encoded input
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if repeated loads differ
     */
    static void deterministic(@NotNull final String name, @NotNull final byte @NotNull [] bytes) {
        deterministic(name, bytes, XiniProfile.INI_1);
    }

    /**
     * Requires two fresh loads of equal bytes under one profile to produce equal snapshots and equal text forms.
     *
     * @param name case name prefixed to assertion failures
     * @param bytes exact encoded input
     * @param profile loader profile of both loads
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if repeated loads differ
     */
    static void deterministic(@NotNull final String name,
                              @NotNull final byte @NotNull [] bytes,
                              @NotNull final XiniProfile profile) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(profile, "profile");
        final IniLoad first = IniModel.load(bytes, options -> options.withProfile(profile));
        final IniLoad second = IniModel.load(bytes, options -> options.withProfile(profile));
        if (!first.snapshot().equals(second.snapshot())
                || !ModelSnapshots.mapping(first).equals(ModelSnapshots.mapping(second))
                || !ModelSnapshots.diagnostics(first).equals(ModelSnapshots.diagnostics(second))
                || !ModelSnapshots.human(first).equals(ModelSnapshots.human(second))) {
            throw new AssertionError(name + ": two loads of one input differ");
        }
    }

    /**
     * Compares a rendered diagnostic snapshot, requiring no file for a load without diagnostics.
     *
     * @param name case name prefixed to assertion failures
     * @param load model load to render
     * @param file rendered expectation path
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if an empty rendering has a file or the expectation differs
     */
    static void rendered(@NotNull final String name, @NotNull final IniLoad load, @NotNull final Path file) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(file, "file");
        final String text = ModelSnapshots.human(load);
        if (text.isEmpty()) {
            if (Files.exists(file)) {
                throw new AssertionError(name + ": a load without a diagnostic has no rendered snapshot; delete "
                        + file);
            }
            return;
        }
        try {
            Golden.assertMatches(file, text);
        } catch (final AssertionError failure) {
            throw prefixed(name, failure);
        }
    }

    /**
     * Applies error-mark, diagnostic, INI-level and determinism checks to exact input bytes.
     *
     * <p>A decoded root must select INI level regardless of its error mark; a failed decode has no root.
     *
     * @param name case name prefixed to assertion failures
     * @param bytes exact encoded input
     * @param expectErrors whether at least one error is required
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if an invariant or expected mark fails
     */
    static void all(@NotNull final String name, @NotNull final byte @NotNull [] bytes, final boolean expectErrors) {
        all(name, bytes, XiniProfile.INI_1, expectErrors);
    }

    /**
     * Applies error-mark, diagnostic, INI-level and determinism checks to exact input bytes under one profile.
     *
     * @param name case name prefixed to assertion failures
     * @param bytes exact encoded input
     * @param profile loader profile of every load
     * @param expectErrors whether at least one error is required
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if an invariant or expected mark fails
     */
    static void all(@NotNull final String name,
                    @NotNull final byte @NotNull [] bytes,
                    @NotNull final XiniProfile profile,
                    final boolean expectErrors) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(profile, "profile");
        final IniLoad load = IniModel.load(bytes, options -> options.withProfile(profile));
        final XiniDocument root = load.graph().root();
        if (root != null && root.level() != XiniLevel.INI) {
            throw new AssertionError(name + ": is not read at INI level");
        }
        SyntaxChecks.assertErrorMark(name, load.hasErrors(), expectErrors);
        diagnostics(name, load);
        if (!expectErrors) {
            conforming(name, load, profile);
        }
        deterministic(name, bytes, profile);
    }

    /**
     * Creates a golden-input callback that compares only frozen model-level expectations.
     *
     * @param inputRoot absolute input root for one expected mark
     * @param expectErrors whether inputs under the root require errors
     * @return stateless callback that never writes an expectation
     * @throws NullPointerException if {@code inputRoot} is {@code null}
     */
    @NotNull
    static CaseCheck frozen(@NotNull final Path inputRoot, final boolean expectErrors) {
        Objects.requireNonNull(inputRoot, "inputRoot");
        return comparing(inputRoot, XiniProfile.INI_1, expectErrors);
    }

    /**
     * Creates a golden-input callback that applies the invariants of one profile and compares its expectations.
     *
     * <p>The mapping is compared only for inputs without an error, the diagnostics for every input. No expectation is
     * ever written, so a missing file fails.
     *
     * @param inputRoot absolute input root for one expected mark
     * @param profile loader profile of every load
     * @param expectErrors whether inputs under the root require errors
     * @return stateless callback that never writes an expectation
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static CaseCheck profiled(@NotNull final Path inputRoot,
                              @NotNull final XiniProfile profile,
                              final boolean expectErrors) {
        Objects.requireNonNull(inputRoot, "inputRoot");
        Objects.requireNonNull(profile, "profile");
        final CaseCheck comparison = comparing(inputRoot, profile, expectErrors);
        return (name, input) -> {
            all(name, input.getBytes(StandardCharsets.UTF_8), profile, expectErrors);
            comparison.check(name, input);
        };
    }

    /**
     * Creates the callback that compares the mapping and the diagnostics of one load with the files beside its input.
     *
     * @param inputRoot absolute input root for one expected mark
     * @param profile loader profile of every load
     * @param expectErrors whether inputs under the root require errors and therefore have no mapping
     * @return stateless callback that never writes an expectation
     */
    @NotNull
    private static CaseCheck comparing(@NotNull final Path inputRoot,
                                       @NotNull final XiniProfile profile,
                                       final boolean expectErrors) {
        return (name, input) -> {
            final IniLoad load = IniModel.loadText(input, profile);
            final String stem = name.substring(0, name.length() - ".ini".length());
            try {
                if (!expectErrors) {
                    FrozenExpectations.assertMatches(
                            inputRoot.resolve(stem + ".model"), ModelSnapshots.mapping(load));
                }
                FrozenExpectations.assertMatches(
                        inputRoot.resolve(stem + ".diagnostics"), ModelSnapshots.diagnostics(load));
            } catch (final AssertionError failure) {
                throw prefixed(name, failure);
            }
        };
    }

    /**
     * Creates a golden-input callback for model invariants and mode-dependent rendered snapshots.
     *
     * @param renderedRoot absolute rendered-snapshot root for one expected mark
     * @param expectErrors whether inputs under the root require errors
     * @return stateless callback for ordinary regression expectations
     * @throws NullPointerException if {@code renderedRoot} is {@code null}
     */
    @NotNull
    static CaseCheck golden(@NotNull final Path renderedRoot, final boolean expectErrors) {
        Objects.requireNonNull(renderedRoot, "renderedRoot");
        return (name, input) -> {
            final byte[] bytes = input.getBytes(StandardCharsets.UTF_8);
            final IniLoad load = IniModel.load(bytes);
            all(name, bytes, expectErrors);
            final String stem = name.substring(0, name.length() - ".ini".length());
            rendered(name, load, renderedRoot.resolve(stem + ".human"));
        };
    }

    /**
     * Preserves one assertion while ensuring the case name begins its message.
     *
     * @param name case name
     * @param failure original assertion
     * @return original assertion when already prefixed, otherwise a prefixed wrapper
     */
    @NotNull
    private static AssertionError prefixed(@NotNull final String name, @NotNull final AssertionError failure) {
        final String message = failure.getMessage();
        if (message != null && message.startsWith(name + ": ")) {
            return failure;
        }
        return new AssertionError(name + ": " + (message == null ? "assertion failed" : message), failure);
    }
}
