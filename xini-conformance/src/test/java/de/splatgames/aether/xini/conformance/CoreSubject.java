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
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Loads exact bytes of directory-form core cases and applies their XINI-level invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CoreSubject implements CaseSubject {

    /**
     * Prevents construction except through the named factory.
     */
    private CoreSubject() {
    }

    /**
     * Creates a stateless subject safe for independently executed cases.
     *
     * @return a new core case subject
     */
    @NotNull
    static CoreSubject create() {
        return new CoreSubject();
    }

    /**
     * Computes one declared core snapshot kind from exact root bytes.
     *
     * @param subject case and parsed manifest
     * @param kind requested snapshot kind
     * @return generated deterministic snapshot
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not a XINI-level core kind
     * @throws AssertionError if the manifest or two fresh loads disagree
     */
    @Override
    @NotNull
    public String snapshot(@NotNull final ConformanceCase subject, @NotNull final String kind) {
        Objects.requireNonNull(kind, "kind");
        validate(subject);
        final byte[] bytes = subject.bytes(subject.manifest().root());
        final String first = render(XiniModel.load(bytes), kind);
        final String second = render(XiniModel.load(bytes), kind);
        if (!first.equals(second)) {
            throw new AssertionError(subject.name() + ": two snapshots of one byte case differ");
        }
        return first;
    }

    /**
     * Reports the effective model error state of exact case bytes.
     *
     * @param subject case and parsed manifest
     * @return whether the model check contains an error
     * @throws NullPointerException if {@code subject} is {@code null}
     * @throws AssertionError if the manifest does not select XINI with the reference profile
     */
    @Override
    public boolean hasErrors(@NotNull final ConformanceCase subject) {
        validate(subject);
        return XiniModel.load(subject.bytes(subject.manifest().root())).hasErrors();
    }

    /**
     * Requires a marker after an optional byte-order mark and a lossless deterministic XINI parse.
     *
     * @param subject case and parsed manifest
     * @throws NullPointerException if {@code subject} is {@code null}
     * @throws AssertionError if the manifest, marker, parse or diagnostic codes violate the core contract
     */
    @Override
    public void check(@NotNull final ConformanceCase subject) {
        validate(subject);
        final String text = subject.text(subject.manifest().root());
        requireMarker(subject.name(), text);
        final XiniParseOptions options = XiniParseOptions.defaults();
        final XiniParse parse = XiniSyntax.parse(options, text);
        SyntaxChecks.lossless(subject.name(), parse, text);
        SyntaxChecks.primaryCodes(subject.name(), parse.diagnostics());
        SyntaxChecks.wellFormed(parse);
        if (!XiniSyntax.tree(options, text).equals(XiniSyntax.tree(options, text))) {
            throw new AssertionError(subject.name() + ": two XINI parses of one byte case differ");
        }
        SyntaxChecks.everyPrefix(subject.name(), XiniLevel.XINI, options, text);
    }

    /**
     * Validates the fixed language configuration of a core byte case.
     *
     * @param subject case to validate
     * @throws NullPointerException if {@code subject} is {@code null}
     * @throws AssertionError if the manifest selects another level or profile
     */
    private static void validate(@NotNull final ConformanceCase subject) {
        Objects.requireNonNull(subject, "subject");
        if (subject.manifest().level() != XiniLevel.XINI) {
            throw new AssertionError(subject.name() + ": core byte case is not at XINI level");
        }
        if (subject.manifest().profile() != XiniProfile.INI_1) {
            throw new AssertionError(subject.name() + ": core byte case does not use the INI-1 profile");
        }
    }

    /**
     * Selects one XINI-level core renderer.
     *
     * @param load completed XINI load
     * @param kind requested snapshot kind
     * @return stable snapshot text
     * @throws IllegalArgumentException if {@code kind} is unknown
     */
    @NotNull
    private static String render(@NotNull final XiniLoad load, @NotNull final String kind) {
        return switch (kind) {
            case CoreSnapshots.ENTRIES -> CoreSnapshots.entriesOf(load);
            case CoreSnapshots.VALUES -> CoreSnapshots.valuesOf(load);
            case CoreSnapshots.ACCESS -> CoreSnapshots.accessOf(load);
            case CoreSnapshots.DIAGNOSTICS -> CoreSnapshots.diagnosticsOf(load);
            default -> throw new IllegalArgumentException("unknown core snapshot kind '" + kind + "'");
        };
    }

    /**
     * Requires the version marker as the first line after an optional byte-order mark.
     *
     * @param name case name used in a bounded failure
     * @param text exact decoded source text
     * @throws AssertionError if the marker line is absent
     */
    private static void requireMarker(@NotNull final String name, @NotNull final String text) {
        final int start = text.startsWith("﻿") ? 1 : 0;
        int end = start;
        while (end < text.length() && text.charAt(end) != '\r' && text.charAt(end) != '\n') {
            end++;
        }
        if (!text.substring(start, end).equals("#xini 1")) {
            throw new AssertionError(name + ": a core byte input starts with the marker");
        }
    }
}
