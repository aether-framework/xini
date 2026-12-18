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

import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Loads exact root bytes of reference-profile directory cases and guards their frozen snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IniModelSubject implements CaseSubject {

    /**
     * Root for ordinary rendered diagnostic snapshots.
     */
    @NotNull
    private final Path renderedRoot;

    /**
     * Loader profile that every case has to declare.
     */
    @NotNull
    private final XiniProfile profile;

    /**
     * Creates a subject with one rendered-snapshot root and one profile.
     *
     * @param renderedRoot root mirroring case names
     * @param profile loader profile of every case
     */
    private IniModelSubject(@NotNull final Path renderedRoot, @NotNull final XiniProfile profile) {
        this.renderedRoot = renderedRoot;
        this.profile = profile;
    }

    /**
     * Creates a byte-case subject of the reference profile whose frozen comparisons can never write.
     *
     * @param renderedRoot root for ordinary human diagnostic expectations
     * @return stateless subject safe for independently executed cases
     * @throws NullPointerException if {@code renderedRoot} is {@code null}
     */
    @NotNull
    static IniModelSubject frozen(@NotNull final Path renderedRoot) {
        return frozen(renderedRoot, XiniProfile.INI_1);
    }

    /**
     * Creates a byte-case subject of one loader profile whose frozen comparisons can never write.
     *
     * @param renderedRoot root for ordinary human diagnostic expectations
     * @param profile loader profile that every manifest has to select
     * @return stateless subject safe for independently executed cases
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static IniModelSubject frozen(@NotNull final Path renderedRoot, @NotNull final XiniProfile profile) {
        return new IniModelSubject(Objects.requireNonNull(renderedRoot, "renderedRoot"),
                Objects.requireNonNull(profile, "profile"));
    }

    /**
     * Computes and first exactly compares one declared frozen snapshot kind.
     *
     * @param subject case and parsed manifest
     * @param kind requested snapshot kind
     * @return generated snapshot after its frozen expectation matches
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not {@code model} or {@code diagnostics}
     * @throws AssertionError if level, profile or frozen expectation violates the contract of the subject
     */
    @Override
    @NotNull
    public String snapshot(@NotNull final ConformanceCase subject, @NotNull final String kind) {
        Objects.requireNonNull(kind, "kind");
        final IniLoad load = load(subject);
        final String text = switch (kind) {
            case ModelSnapshots.MODEL -> ModelSnapshots.mapping(load);
            case ModelSnapshots.DIAGNOSTICS -> ModelSnapshots.diagnostics(load);
            default -> throw new IllegalArgumentException("unknown snapshot kind '" + kind + "'");
        };
        FrozenExpectations.assertMatches(
                subject.directory().resolve(ConformanceLayout.EXPECTED_PREFIX + kind), text);
        return text;
    }

    /**
     * Reports the effective model error state of exact case bytes.
     *
     * @param subject case and parsed manifest
     * @return whether the model check contains an error
     * @throws NullPointerException if {@code subject} is {@code null}
     * @throws AssertionError if the manifest selects another level or profile
     */
    @Override
    public boolean hasErrors(@NotNull final ConformanceCase subject) {
        return load(subject).hasErrors();
    }

    /**
     * Requires the fixed snapshot set, matching path mark and INI-level model invariants.
     *
     * <p>A decoded root must select INI level even when the directory mark expects an error.
     *
     * @param subject case and parsed manifest
     * @throws NullPointerException if {@code subject} is {@code null}
     * @throws AssertionError if its shape, mark, load or rendered snapshot is invalid
     */
    @Override
    public void check(@NotNull final ConformanceCase subject) {
        Objects.requireNonNull(subject, "subject");
        final IniLoad load = load(subject);
        if (load.graph().root() != null && load.graph().root().level() != XiniLevel.INI) {
            throw new AssertionError(subject.name() + ": is not read at INI level");
        }
        final boolean expectErrors = subject.manifest().expectErrors();
        final List<String> expectedKinds = expectErrors
                ? List.of(ModelSnapshots.DIAGNOSTICS)
                : List.of(ModelSnapshots.MODEL, ModelSnapshots.DIAGNOSTICS);
        if (!subject.manifest().snapshots().equals(expectedKinds)) {
            throw new AssertionError(subject.name() + ": "
                    + (expectErrors ? "an error case has no frozen mapping" :
                    "an ok case lists model and diagnostics in that order"));
        }
        final String mark = subject.name().split("/", 2)[0];
        final String expectedMark = expectErrors ? "err" : "ok";
        if (!mark.equals(expectedMark)) {
            throw new AssertionError(subject.name() + ": manifest expectation requires the "
                    + expectedMark + " mark directory");
        }
        ModelChecks.diagnostics(subject.name(), load);
        if (!expectErrors) {
            ModelChecks.conforming(subject.name(), load, this.profile);
        }
        ModelChecks.deterministic(subject.name(), subject.bytes(subject.manifest().root()),
                this.profile);
        ModelChecks.rendered(subject.name(), load,
                this.renderedRoot.resolve(subject.name() + ".human"));
    }

    /**
     * Validates the fixed language configuration and loads exact root bytes.
     *
     * @param subject case to load
     * @return completed model load
     * @throws NullPointerException if {@code subject} is {@code null}
     * @throws AssertionError if the manifest selects another level or profile
     */
    @NotNull
    private IniLoad load(@NotNull final ConformanceCase subject) {
        Objects.requireNonNull(subject, "subject");
        if (subject.manifest().level() != XiniLevel.INI) {
            throw new AssertionError(subject.name() + ": byte case is not at INI level");
        }
        if (subject.manifest().profile() != this.profile) {
            throw new AssertionError(subject.name() + ": byte case does not use the "
                    + (this.profile == XiniProfile.INI_1 ? "INI-1" : this.profile.id()) + " profile");
        }
        return IniModel.load(subject.bytes(subject.manifest().root()),
                options -> options.withProfile(this.profile));
    }
}
