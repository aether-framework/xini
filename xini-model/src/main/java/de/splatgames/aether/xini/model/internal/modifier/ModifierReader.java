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

package de.splatgames.aether.xini.model.internal.modifier;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.OpenTarget;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.value.DecodedString;
import de.splatgames.aether.xini.model.value.StringLiterals;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.entry.ModifierArgumentView;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Reads syntax-level modifier views into immutable model facts without emitting diagnostics.
 *
 * <p>Known keywords survive malformed argument syntax so protective facts such as {@code secret} are never discarded
 * by recovery. Quoted arguments that are structurally complete but fail model decoding become positioned problems for
 * the caller to report. The helper is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModifierReader {

    /**
     * Prevents construction of the static reader.
     */
    private ModifierReader() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads modifiers in source order with first-occurrence precedence.
     *
     * @param views syntax views in source order
     * @return immutable set and positioned model decoding problems
     * @throws NullPointerException if {@code views} or an element is {@code null}
     */
    @NotNull
    public static Reading read(@NotNull final List<ModifierView> views) {
        Objects.requireNonNull(views, "views");
        ModifierSet set = ModifierSet.empty();
        final List<Problem> problems = new ArrayList<>();
        for (final ModifierView view : views) {
            final ModifierView checked = Objects.requireNonNull(view, "views element");
            final XiniKind keyword = checked.keyword();
            if (keyword == null) {
                continue;
            }
            final XiniModifier modifier = modifier(keyword);
            final Span site = checked.syntax().span();
            if (modifier == XiniModifier.DEPRECATED) {
                final DeprecatedReading reading = deprecated(checked, site);
                set = set.union(reading.set());
                if (reading.problem() != null) {
                    problems.add(reading.problem());
                }
            } else if (modifier == XiniModifier.OPEN) {
                final OpenReading reading = open(checked, site);
                set = set.union(reading.set());
                problems.addAll(reading.problems());
            } else {
                set = set.with(modifier, site);
            }
        }
        return new Reading(set, List.copyOf(problems));
    }

    /**
     * Maps a syntax keyword to the stable model enum.
     *
     * @param keyword recognized modifier keyword
     * @return corresponding model modifier
     * @throws IllegalArgumentException if the kind is not a modifier keyword
     */
    @NotNull
    private static XiniModifier modifier(@NotNull final XiniKind keyword) {
        return switch (keyword) {
            case READ_ONLY -> XiniModifier.READ_ONLY;
            case VOLATILE -> XiniModifier.VOLATILE;
            case SECRET -> XiniModifier.SECRET;
            case FINAL -> XiniModifier.FINAL;
            case OPEN -> XiniModifier.OPEN;
            case OVERRIDE -> XiniModifier.OVERRIDE;
            case DEPRECATED -> XiniModifier.DEPRECATED;
            case REQUIRED -> XiniModifier.REQUIRED;
            case LOCAL -> XiniModifier.LOCAL;
            default -> throw new IllegalArgumentException("not a modifier keyword: " + keyword);
        };
    }

    /**
     * Reads one structurally complete deprecation message.
     *
     * @param view deprecation view
     * @param site complete modifier span
     * @return flag, optional message, and optional decoding problem
     */
    @NotNull
    private static DeprecatedReading deprecated(@NotNull final ModifierView view, @NotNull final Span site) {
        if (!view.isWellFormed() || view.arguments().size() != 1) {
            return new DeprecatedReading(ModifierSet.empty().with(XiniModifier.DEPRECATED, site), null);
        }
        final SyntaxToken token = view.arguments().getFirst().quotedToken();
        if (token == null) {
            return new DeprecatedReading(ModifierSet.empty().with(XiniModifier.DEPRECATED, site), null);
        }
        final DecodedString decoded = decode(token);
        if (!decoded.isDecoded()) {
            return new DeprecatedReading(ModifierSet.empty().with(XiniModifier.DEPRECATED, site),
                    new Problem(token.span(), "deprecated", "a message with valid escapes"));
        }
        final String message = Objects.requireNonNull(decoded.value(), "decoded.value");
        if (message.isEmpty()) {
            return new DeprecatedReading(ModifierSet.empty().with(XiniModifier.DEPRECATED, site),
                    new Problem(token.span(), "deprecated", "a message that is not empty"));
        }
        return new DeprecatedReading(ModifierSet.empty().withDeprecation(message, site), null);
    }

    /**
     * Reads bare or targeted {@code open} syntax.
     *
     * @param view open modifier view
     * @param site complete modifier span
     * @return flag, readable targets, and argument problems
     */
    @NotNull
    public static OpenReading open(@NotNull final ModifierView view, @NotNull final Span site) {
        if (!view.hasArguments() || !view.isWellFormed()) {
            return new OpenReading(ModifierSet.empty().with(XiniModifier.OPEN, site), List.of());
        }
        final List<OpenTarget> targets = new ArrayList<>();
        final List<Problem> problems = new ArrayList<>();
        for (final ModifierArgumentView argument : view.arguments()) {
            final SyntaxToken quoted = argument.quotedToken();
            if (quoted != null) {
                final DecodedString decoded = decode(quoted);
                if (!decoded.isDecoded()) {
                    problems.add(new Problem(quoted.span(), "open", "a file name with valid escapes"));
                    continue;
                }
                final String path = Objects.requireNonNull(decoded.value(), "decoded.value");
                if (path.isEmpty()) {
                    problems.add(new Problem(quoted.span(), "open", "a file name that is not empty"));
                    continue;
                }
                targets.add(OpenTarget.file(path, argument.syntax().span()));
                continue;
            }
            final List<SyntaxToken> names = argument.nameTokens();
            if (names.isEmpty()) {
                continue;
            }
            final StringBuilder name = new StringBuilder();
            for (final SyntaxToken token : names) {
                if (!name.isEmpty()) {
                    name.append('.');
                }
                name.append(token.text());
            }
            if (!name.isEmpty()) {
                targets.add(OpenTarget.module(name.toString(), argument.syntax().span()));
            }
        }
        return new OpenReading(ModifierSet.empty().withOpen(targets, site), List.copyOf(problems));
    }

    /**
     * Decodes one quoted argument according to its token kind.
     *
     * @param token string or raw-string token
     * @return decoding result
     */
    @NotNull
    private static DecodedString decode(@NotNull final SyntaxToken token) {
        final StringValueView.Form form = XiniKind.of(token.kind()) == XiniKind.STRING
                ? StringValueView.Form.STRING : StringValueView.Form.RAW_STRING;
        return StringLiterals.decode(form, token.text());
    }

    /**
     * Carries one complete modifier reading.
     *
     * @param set immutable modifier facts
     * @param problems immutable argument problems
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Reading(@NotNull ModifierSet set, @NotNull List<Problem> problems) {
        /**
         * Defensively copies the problem list.
         *
         * @throws NullPointerException if a component or problem is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Reading {
            Objects.requireNonNull(set, "set");
            problems = List.copyOf(Objects.requireNonNull(problems, "problems"));
        }
    }

    /**
     * Describes one structurally complete argument that model decoding rejected.
     *
     * @param span argument token span
     * @param modifier modifier spelling
     * @param expected expected argument description
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Problem(@NotNull Span span, @NotNull String modifier, @NotNull String expected) {
        /**
         * Rejects null problem facts.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Problem {
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(modifier, "modifier");
            Objects.requireNonNull(expected, "expected");
        }
    }

    /**
     * Carries an intermediate deprecation reading.
     *
     * @param set deprecation modifier facts
     * @param problem optional decoding problem
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DeprecatedReading(@NotNull ModifierSet set, @Nullable Problem problem) {
    }

    /**
     * Carries an intermediate open-target reading.
     *
     * @param set open modifier facts
     * @param problems decoding problems
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record OpenReading(@NotNull ModifierSet set, @NotNull List<Problem> problems) {
    }
}
