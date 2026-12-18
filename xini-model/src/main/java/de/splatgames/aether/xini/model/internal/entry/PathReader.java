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

package de.splatgames.aether.xini.model.internal.entry;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.document.DocumentNames;
import de.splatgames.aether.xini.model.path.PathSegment;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.path.internal.PathScan;
import de.splatgames.aether.xini.model.path.internal.PathScanner;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.SectionPathView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.entry.KeyPathView;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Decodes model paths from typed syntax views without reporting diagnostics.
 *
 * <p>The reader distinguishes frontend-reported failures from conditions only decoding can discover. Segment counts
 * are checked before names are decoded or arrays are sized. Every input-shaped loop polls cancellation at a bounded
 * interval. The helper is stateless and thread-safe.
 *
 * <p>A path is returned as written. A caller that needs the model's path applies {@link DocumentNames} as the second
 * step, because the spelling that counts can stand elsewhere in the file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PathReader {

    /**
     * Stable scanner reason used to recognize a quoted escape the frontend does not diagnose.
     */
    static final String INVALID_ESCAPE_REASON = "invalid escape sequence";
    /**
     * Stable scanner-reason prefix used to recognize malformed UTF-16.
     */
    static final String UNPAIRED_SURROGATE_REASON = "unpaired surrogate";

    /**
     * Prevents construction of the stateless reader.
     */
    private PathReader() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads an absolute section path according to the document language level.
     *
     * @param section section view
     * @param level document language level
     * @param iniSeparator INI separator code point, or
     *         {@link de.splatgames.aether.xini.model.load.XiniLoadOptions#NO_INI_SECTION_SEPARATOR}
     * @param maxDepth maximum admitted segment count
     * @param cancellation cooperative token
     * @return the decoded path or one reason it is unavailable
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Reading section(@NotNull final SectionView section, @NotNull final XiniLevel level,
                           final int iniSeparator, final int maxDepth,
                           @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(cancellation, "cancellation");
        if (section.isRoot()) {
            return root();
        }
        if (level == XiniLevel.INI) {
            return iniSection(section, iniSeparator, maxDepth, cancellation);
        }
        final SectionPathView path = section.path();
        if (path == null) {
            return reported(null);
        }
        final Span span = path.syntax().span();
        if (!path.isWellFormed()) {
            return reported(span);
        }
        return segments(path.segments(), span, maxDepth, cancellation);
    }

    /**
     * Reads a relative entry-key path according to the document language level.
     *
     * @param entry entry view
     * @param level document language level
     * @param maxDepth maximum admitted segment count
     * @param cancellation cooperative token
     * @return the decoded relative path or one reason it is unavailable
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Reading key(@NotNull final EntryView entry, @NotNull final XiniLevel level, final int maxDepth,
                       @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(cancellation, "cancellation");
        if (level == XiniLevel.INI) {
            final SyntaxToken token = entry.keyToken();
            if (token == null) {
                return reported(null);
            }
            final String key = token.text();
            final int malformed = ModelReports.malformedIndex(key, cancellation);
            if (malformed >= 0) {
                return problem(Outcome.MALFORMED_UTF16, token.span(), token.range().start() + malformed,
                        token.range().start() + malformed + 1);
            }
            final List<SyntaxToken> notNormalized = PathSegment.isNormalized(key) ? List.of() : List.of(token);
            return path(XiniPath.of(key), token.span(), notNormalized);
        }
        final KeyPathView path = entry.keyPath();
        if (path == null || !path.isWellFormed() || rejectedEntryShape(entry)) {
            return reported(path == null ? null : path.syntax().span());
        }
        return segments(path.segments(), path.syntax().span(), maxDepth, cancellation);
    }

    /**
     * Reads one opaque or separator-split INI section name.
     *
     * @param section ordinary INI section
     * @param separator separator code point, or a negative value
     * @param maxDepth maximum path depth
     * @param cancellation cooperative token
     * @return decoded section reading
     */
    @NotNull
    private static Reading iniSection(@NotNull final SectionView section, final int separator, final int maxDepth,
                                      @NotNull final Cancellation cancellation) {
        final SyntaxToken token = section.nameToken();
        final String name = section.name();
        if (token == null || name == null) {
            return root();
        }
        final int malformed = ModelReports.malformedIndex(name, cancellation);
        if (malformed >= 0) {
            return problem(Outcome.MALFORMED_UTF16, token.span(), token.range().start() + malformed,
                    token.range().start() + malformed + 1);
        }
        if (separator < 0) {
            final List<SyntaxToken> notNormalized = PathSegment.isNormalized(name) ? List.of() : List.of(token);
            return path(XiniPath.of(name), token.span(), notNormalized);
        }
        int parts = 1;
        int index = 0;
        int codePoints = 0;
        while (index < name.length()) {
            if ((codePoints & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final int codePoint = name.codePointAt(index);
            if (codePoint == separator) {
                parts++;
            }
            index += Character.charCount(codePoint);
            codePoints++;
        }
        if (parts > maxDepth) {
            return problem(Outcome.TOO_DEEP, token.span(), token.range().start(), token.range().end());
        }
        final List<String> names = new ArrayList<>(parts);
        int start = 0;
        int part = 0;
        while (true) {
            if ((part & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final int next = name.indexOf(separator, start);
            final int end = next < 0 ? name.length() : next;
            if (end == start) {
                return problem(Outcome.EMPTY_SEGMENT, token.span(), token.range().start(), token.range().end());
            }
            names.add(name.substring(start, end));
            if (next < 0) {
                break;
            }
            start = next + Character.charCount(separator);
            part++;
        }
        final List<SyntaxToken> notNormalized = PathSegment.isNormalized(name) ? List.of() : List.of(token);
        return path(XiniPath.of(names.toArray(String[]::new)), token.span(), notNormalized);
    }

    /**
     * Reports whether parser recovery makes an otherwise well-formed key path ambiguous.
     *
     * <p>Recovery before the delimiter and unknown modifier words make the recovered key a suffix of the written
     * source. A nonempty recovery node inside a type annotation has the same effect: it retains a URL or drive-path
     * remainder after the colon, rather than an independently malformed type. An empty recovered annotation error
     * leaves the key unambiguous.
     *
     * @param entry entry to inspect
     * @return whether recovery makes the path unavailable to the model
     */
    private static boolean rejectedEntryShape(@NotNull final EntryView entry) {
        for (final ModifierView modifier : entry.modifiers()) {
            if (modifier.keyword() == null) {
                return true;
            }
        }
        final SyntaxToken delimiter = entry.delimiter();
        final SyntaxNode type = entry.type() == null ? null : entry.type().syntax();
        final int boundary = delimiter != null ? delimiter.range().start()
                : type == null ? Integer.MAX_VALUE : type.range().start();
        for (final SyntaxElement element : entry.syntax().elements()) {
            if (element.kind().isError() && element.range().start() < boundary) {
                return true;
            }
        }
        return type != null && typeHasContentError(type);
    }

    /**
     * Reports whether a recovered type annotation retains source text.
     *
     * <p>An empty error node represents a missing type, such as {@code k: = 1}, and does not change the certainty of
     * the preceding key. Content in the recovered error node is instead a remainder that can make the apparent key a
     * false prefix.
     *
     * @param type recovered type annotation
     * @return whether an error child covers at least one UTF-16 code unit
     */
    private static boolean typeHasContentError(@NotNull final SyntaxNode type) {
        for (final SyntaxElement element : type.elements()) {
            if (element.kind().isError() && !element.range().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Decodes a bounded list of source-form segment tokens.
     *
     * @param tokens segment tokens in path order
     * @param span complete path span
     * @param maxDepth maximum admitted count
     * @param cancellation cooperative token
     * @return decoded path or first decoding problem
     */
    @NotNull
    private static Reading segments(@NotNull final List<SyntaxToken> tokens, @NotNull final Span span,
                                    final int maxDepth, @NotNull final Cancellation cancellation) {
        if (tokens.size() > maxDepth) {
            return problem(Outcome.TOO_DEEP, span, span.start(), span.end());
        }
        final List<String> names = new ArrayList<>(tokens.size());
        final List<SyntaxToken> notNormalized = new ArrayList<>();
        for (int index = 0; index < tokens.size(); index++) {
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final SyntaxToken token = tokens.get(index);
            final PathScan scan = PathScanner.scanSegment(token.text());
            if (!scan.ok()) {
                return segmentProblem(token, scan);
            }
            final String name = scan.names().getFirst();
            names.add(name);
            if (!PathSegment.isNormalized(name)) {
                notNormalized.add(token);
            }
        }
        return path(XiniPath.of(names.toArray(String[]::new)), span, notNormalized);
    }

    /**
     * Classifies one failed segment scan into a model outcome.
     *
     * <p>An unknown escape covers its backslash and the complete following code point, so its label never ends between
     * the UTF-16 units of an astral character.
     *
     * @param token source segment token
     * @param scan failed scanner result
     * @return classified problem
     */
    @NotNull
    private static Reading segmentProblem(@NotNull final SyntaxToken token, @NotNull final PathScan scan) {
        final int local = scan.errorOffset();
        final int start = token.range().start() + local;
        if (scan.errorReason().startsWith(UNPAIRED_SURROGATE_REASON)) {
            return problem(Outcome.MALFORMED_UTF16, token.span(), start, start + 1);
        }
        if (token.kind().equals(XiniKind.STRING.kind())
                && scan.errorReason().equals(INVALID_ESCAPE_REASON)) {
            final int escapedCodePoint = token.text().codePointAt(local + 1);
            final int end = start + 1 + Character.charCount(escapedCodePoint);
            return problem(Outcome.UNKNOWN_ESCAPE, token.span(), start, Math.min(token.range().end(), end));
        }
        if (token.kind().equals(XiniKind.STRING.kind()) || token.kind().equals(XiniKind.RAW_STRING.kind())) {
            return reported(token.span());
        }
        final int localEnd = local < token.text().length()
                ? local + Character.charCount(token.text().codePointAt(local)) : local;
        return problem(Outcome.INVALID_NAME_CHARACTER, token.span(), start,
                Math.min(token.range().end(), token.range().start() + localEnd));
    }

    /**
     * Creates a successful non-root path reading.
     *
     * @param value decoded path
     * @param span complete path span
     * @param notNormalized source tokens whose decoded names are not NFC
     * @return successful reading
     */
    @NotNull
    private static Reading path(@NotNull final XiniPath value, @NotNull final Span span,
                                @NotNull final List<SyntaxToken> notNormalized) {
        return new Reading(Outcome.PATH, value, span, -1, -1, notNormalized);
    }

    /**
     * Creates the root-section reading.
     *
     * @return root reading
     */
    @NotNull
    private static Reading root() {
        return new Reading(Outcome.ROOT, XiniPath.root(), null, -1, -1, List.of());
    }

    /**
     * Creates a reading for a condition already diagnosed by the frontend.
     *
     * @param span optional path span
     * @return reported reading
     */
    @NotNull
    private static Reading reported(@Nullable final Span span) {
        return new Reading(Outcome.REPORTED, null, span, -1, -1, List.of());
    }

    /**
     * Creates one problem reading with absolute UTF-16 endpoints.
     *
     * @param outcome problem kind
     * @param span source construct from which the path was read
     * @param start inclusive problem offset
     * @param end exclusive problem offset
     * @return problem reading
     */
    @NotNull
    private static Reading problem(@NotNull final Outcome outcome, @NotNull final Span span, final int start,
                                   final int end) {
        return new Reading(outcome, null, span, start, end, List.of());
    }

    /**
     * Classifies the result of reading one path-bearing construct.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Outcome {
        /**
         * A non-root path was decoded.
         */
        PATH,
        /**
         * The construct selects the root section.
         */
        ROOT,
        /**
         * The frontend already diagnosed the unusable construct.
         */
        REPORTED,
        /**
         * A quoted segment contains an unknown escape.
         */
        UNKNOWN_ESCAPE,
        /**
         * A segment contains an unpaired UTF-16 surrogate.
         */
        MALFORMED_UTF16,
        /**
         * A bare segment contains a character rejected by the model scanner.
         */
        INVALID_NAME_CHARACTER,
        /**
         * A separator-split INI section name contains an empty part.
         */
        EMPTY_SEGMENT,
        /**
         * The path contains more segments than the configured bound.
         */
        TOO_DEEP
    }

    /**
     * Carries a decoded path or one precise reason it is unavailable.
     *
     * @param outcome result classification
     * @param path decoded path for {@link Outcome#PATH} and {@link Outcome#ROOT}, otherwise {@code null}
     * @param span source construct, or {@code null} when no path-bearing node exists
     * @param problemStart absolute inclusive UTF-16 problem offset, or {@code -1}
     * @param problemEnd absolute exclusive UTF-16 problem offset, or {@code -1}
     * @param notNormalized source segment tokens whose decoded names are not NFC
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Reading(@NotNull Outcome outcome, @Nullable XiniPath path, @Nullable Span span,
                   @Range(from = -1, to = Integer.MAX_VALUE) int problemStart,
                   @Range(from = -1, to = Integer.MAX_VALUE) int problemEnd,
                   @NotNull @Unmodifiable List<SyntaxToken> notNormalized) {

        /**
         * Validates the result shape and defensively copies token evidence.
         *
         * @throws NullPointerException if {@code outcome} or {@code notNormalized} is {@code null}
         * @throws IllegalArgumentException if path or problem fields disagree with {@code outcome}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Reading {
            Objects.requireNonNull(outcome, "outcome");
            notNormalized = List.copyOf(Objects.requireNonNull(notNormalized, "notNormalized"));
            final boolean successful = outcome == Outcome.PATH || outcome == Outcome.ROOT;
            if (successful != (path != null)) {
                throw new IllegalArgumentException("path presence must match a successful outcome");
            }
            if ((problemStart < 0) != (problemEnd < 0) || (problemEnd >= 0 && problemEnd < problemStart)) {
                throw new IllegalArgumentException("problem endpoints must both be absent or form a range");
            }
        }
    }
}
