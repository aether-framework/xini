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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.diagnostic.XiniModifierCodes;
import de.splatgames.aether.xini.model.internal.entry.ItemWalk;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.entry.ModifierView;
import de.splatgames.aether.xini.syntax.view.item.CheckItemView;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import de.splatgames.aether.xini.syntax.view.item.ScriptBlockView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Checks exclusive modifier pairs, applicability, and required-declaration rules.
 *
 * <p>Pair order is literal and deterministic. Every entry point obeys the caller's finite diagnostic limit and returns
 * the number of emitted occurrences. The helper retains no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModifierChecks {

    /**
     * The nine and only nine exclusive unordered pairs in deterministic order.
     */
    @NotNull
    private static final Pair[] PAIRS = {
            new Pair(XiniModifier.READ_ONLY, XiniModifier.VOLATILE, XiniModifierCodes.VOLATILE_READ_ONLY),
            new Pair(XiniModifier.OPEN, XiniModifier.FINAL, XiniModifierCodes.OPEN_AND_FINAL),
            new Pair(XiniModifier.FINAL, XiniModifier.REQUIRED, XiniModifierCodes.INCOMPATIBLE_MODIFIERS),
            new Pair(XiniModifier.FINAL, XiniModifier.LOCAL, XiniModifierCodes.INCOMPATIBLE_MODIFIERS),
            new Pair(XiniModifier.OPEN, XiniModifier.LOCAL, XiniModifierCodes.INCOMPATIBLE_MODIFIERS),
            new Pair(XiniModifier.OVERRIDE, XiniModifier.REQUIRED, XiniModifierCodes.INCOMPATIBLE_MODIFIERS),
            new Pair(XiniModifier.OVERRIDE, XiniModifier.LOCAL, XiniModifierCodes.INCOMPATIBLE_MODIFIERS),
            new Pair(XiniModifier.DEPRECATED, XiniModifier.REQUIRED, XiniModifierCodes.INCOMPATIBLE_MODIFIERS),
            new Pair(XiniModifier.REQUIRED, XiniModifier.LOCAL, XiniModifierCodes.INCOMPATIBLE_MODIFIERS)
    };

    /**
     * Prevents construction of the static checker.
     */
    private ModifierChecks() {
        throw new AssertionError("no instances");
    }

    /**
     * Checks one data or computed entry.
     *
     * @param diagnostics active collector
     * @param facts written, inherited, and entry-shape facts
     * @param limit maximum diagnostics to emit
     * @return number emitted
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code limit} is negative
     */
    public static int entry(@NotNull final Diagnostics diagnostics, @NotNull final EntryFacts facts, final int limit) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(facts, "facts");
        checkLimit(limit);
        int emitted = ownPairs(diagnostics, facts.written(), "key", limit);
        for (final Pair pair : PAIRS) {
            if (emitted == limit || (facts.written().contains(pair.first())
                    && facts.written().contains(pair.second()))) {
                continue;
            }
            final XiniModifier own;
            final XiniModifier inherited;
            if (facts.written().contains(pair.first()) && facts.inherited().contains(pair.second())) {
                own = pair.first();
                inherited = pair.second();
            } else if (facts.written().contains(pair.second()) && facts.inherited().contains(pair.first())) {
                own = pair.second();
                inherited = pair.first();
            } else {
                continue;
            }
            if (pair.code() == XiniModifierCodes.OPEN_AND_FINAL && own == XiniModifier.FINAL) {
                continue;
            }
            ModifierReports.exclusive(diagnostics, pair.code(), inherited, own,
                    Objects.requireNonNull(facts.written().site(own), "own site"),
                    Objects.requireNonNull(facts.inherited().site(inherited), "inherited site"),
                    "inherited from this section header", "key");
            emitted++;
        }
        emitted += samePathPairs(diagnostics, facts, limit - emitted);
        if (emitted == limit || !facts.written().contains(XiniModifier.REQUIRED)) {
            return emitted;
        }
        final Span required = Objects.requireNonNull(facts.written().site(XiniModifier.REQUIRED), "required site");
        if (facts.computed()) {
            ModifierReports.notApplicable(diagnostics, required, "required", "a computed key");
            return emitted + 1;
        }
        if (facts.hasDelimiter() && emitted < limit) {
            ModifierReports.requiredWithValue(diagnostics, required);
            emitted++;
        }
        if (!facts.typed() && emitted < limit) {
            ModifierReports.requiredWithoutType(diagnostics, facts.keySpan(), facts.lastSegment());
            emitted++;
        }
        if (facts.optional() && emitted < limit && facts.typeSpan() != null && facts.typeText() != null) {
            ModifierReports.requiredOptional(diagnostics, facts.typeSpan(), facts.typeText(), required);
            emitted++;
        }
        return emitted;
    }

    /**
     * Checks one readable section header against same-path and inherited headers.
     *
     * @param diagnostics active collector
     * @param written modifiers of this header
     * @param unitedAt modifiers united over every header of this exact path
     * @param inheritedAbove modifiers inherited from proper section prefixes
     * @param limit maximum diagnostics to emit
     * @return number emitted
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code limit} is negative
     */
    public static int header(@NotNull final Diagnostics diagnostics, @NotNull final ModifierSet written,
                      @NotNull final ModifierSet unitedAt, @NotNull final ModifierSet inheritedAbove,
                      final int limit) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(written, "written");
        Objects.requireNonNull(unitedAt, "unitedAt");
        Objects.requireNonNull(inheritedAbove, "inheritedAbove");
        checkLimit(limit);
        int emitted = ownPairs(diagnostics, written, "section", limit);
        for (final Pair pair : PAIRS) {
            if (emitted == limit || (written.contains(pair.first()) && written.contains(pair.second()))) {
                continue;
            }
            final XiniModifier own;
            final XiniModifier other;
            if (pair.first() == XiniModifier.OVERRIDE || pair.first() == XiniModifier.REQUIRED
                    || pair.second() == XiniModifier.OVERRIDE || pair.second() == XiniModifier.REQUIRED) {
                continue;
            }
            if (written.contains(pair.first()) && unitedAt.contains(pair.second())) {
                own = pair.first();
                other = pair.second();
            } else if (written.contains(pair.second()) && unitedAt.contains(pair.first())) {
                own = pair.second();
                other = pair.first();
            } else {
                continue;
            }
            final Span ownSite = Objects.requireNonNull(written.site(own), "own site");
            final Span otherSite = Objects.requireNonNull(unitedAt.site(other), "other header site");
            if (ownSite.start() <= otherSite.start()) {
                continue;
            }
            ModifierReports.exclusive(diagnostics, pair.code(), other, own, ownSite, otherSite,
                    "written on another header of this section", "section");
            emitted++;
        }
        for (final Pair pair : PAIRS) {
            if (emitted == limit) {
                break;
            }
            if (written.contains(pair.first()) && written.contains(pair.second())) {
                continue;
            }
            final XiniModifier own;
            final XiniModifier inherited;
            if (written.contains(pair.first()) && inheritedAbove.contains(pair.second())) {
                own = pair.first();
                inherited = pair.second();
            } else if (written.contains(pair.second()) && inheritedAbove.contains(pair.first())) {
                own = pair.second();
                inherited = pair.first();
            } else {
                continue;
            }
            if (own == XiniModifier.OVERRIDE || own == XiniModifier.REQUIRED
                    || inherited == XiniModifier.OVERRIDE || inherited == XiniModifier.REQUIRED
                    || (pair.code() == XiniModifierCodes.OPEN_AND_FINAL && own == XiniModifier.FINAL)) {
                continue;
            }
            final Span ownSite = Objects.requireNonNull(written.site(own), "own site");
            final Span inheritedSite = Objects.requireNonNull(inheritedAbove.site(inherited), "inherited site");
            final boolean ownLater = ownSite.start() >= inheritedSite.start();
            ModifierReports.exclusive(diagnostics, pair.code(), inherited, own,
                    ownLater ? ownSite : inheritedSite, ownLater ? inheritedSite : ownSite,
                    ownLater ? "inherited from this section header" : "written on this section header", "section");
            emitted++;
        }
        return emitted;
    }

    /**
     * Checks modifiers on active script forms and unit declarations through conditional branches.
     *
     * @param diagnostics active collector
     * @param view parsed file view
     * @param active active-item index
     * @param cancellation cooperative token
     * @param limit maximum diagnostics to emit
     * @return number emitted
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code limit} is negative
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public static int items(@NotNull final Diagnostics diagnostics, @NotNull final FileView view,
                     @NotNull final ActiveItems active, @NotNull final Cancellation cancellation, final int limit) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(active, "active");
        Objects.requireNonNull(cancellation, "cancellation");
        checkLimit(limit);
        int emitted = 0;
        for (final ItemWalk.Step step : ItemWalk.steps(view, active, cancellation)) {
            if (emitted == limit) {
                return emitted;
            }
            if (step instanceof final ItemWalk.ScriptItem item && item.active()) {
                emitted += scriptItem(diagnostics, item, limit - emitted);
            } else if (step instanceof final ItemWalk.UnitItem item && item.active()) {
                emitted += selected(diagnostics, item.view().modifiers(),
                        "a unit declaration", limit - emitted, true, false);
            }
        }
        return emitted;
    }

    /**
     * Checks one active function, check, or script block from the item walk.
     *
     * @param diagnostics active collector
     * @param item active script-form item
     * @param limit remaining diagnostic limit
     * @return number emitted
     */
    private static int scriptItem(@NotNull final Diagnostics diagnostics, @NotNull final ItemWalk.ScriptItem item,
                                  final int limit) {
        final XiniKind kind = XiniKind.of(item.node().kind());
        return switch (kind) {
            case FN_ITEM -> {
                final FunctionItemView function = new FunctionItemView(item.node());
                yield selected(diagnostics, function.modifiers(),
                        function.isWriting() ? "a writing function" : "a function", limit, false, true);
            }
            case CHECK_ITEM -> {
                final CheckItemView check = new CheckItemView(item.node());
                yield selected(diagnostics, check.modifiers(), "a check", limit, true, false);
            }
            case SCRIPT_BLOCK -> {
                final ScriptBlockView block = new ScriptBlockView(item.node());
                yield selected(diagnostics, block.modifiers(), "a script block", limit, true, false);
            }
            default -> 0;
        };
    }

    /**
     * Reports decoded modifier-argument problems and distinct known modifiers selected for one declaration form.
     *
     * @param diagnostics active collector
     * @param views modifier views
     * @param kind declaration description
     * @param limit remaining diagnostic limit
     * @param every whether every known modifier is rejected
     * @param function whether only volatile and required are rejected; the pairs of the other words are checked
     * @return number emitted
     */
    private static int selected(@NotNull final Diagnostics diagnostics, @NotNull final List<ModifierView> views,
                                @NotNull final String kind, final int limit, final boolean every,
                                final boolean function) {
        final ModifierReader.Reading reading = ModifierReader.read(views);
        final ModifierSet set = reading.set();
        int emitted = 0;
        for (final ModifierReader.Problem problem : reading.problems()) {
            if (emitted == limit) {
                return emitted;
            }
            ModifierReports.malformedArgument(diagnostics, problem);
            emitted++;
        }
        for (final XiniModifier modifier : XiniModifier.values()) {
            if (emitted == limit) {
                break;
            }
            final boolean rejected = every || (function
                    && (modifier == XiniModifier.VOLATILE || modifier == XiniModifier.REQUIRED));
            if (rejected && set.contains(modifier)) {
                ModifierReports.notApplicable(diagnostics,
                        Objects.requireNonNull(set.site(modifier), "modifier site"), modifier.keyword(), kind);
                emitted++;
            }
        }
        if (function) {
            // a pair with a word that was just rejected would be a second report about the same word
            emitted += ownPairs(diagnostics, set, "function", limit - emitted,
                    modifier -> modifier == XiniModifier.VOLATILE || modifier == XiniModifier.REQUIRED);
        }
        return emitted;
    }

    /**
     * Finds the modifier of one definition of a key that another definition of the same key excludes.
     *
     * <p>{@code read-only} and {@code volatile} exclude each other across the definitions of a key.
     *
     * @param written whether the definition in question has a modifier
     * @param elsewhere whether another definition has it
     * @return the excluded modifier of the definition in question, or {@code null} when none is
     */
    @Nullable
    public static XiniModifier clashingAcrossDefinitions(@NotNull final Predicate<XiniModifier> written,
                                                         @NotNull final Predicate<XiniModifier> elsewhere) {
        if (written.test(XiniModifier.READ_ONLY) && elsewhere.test(XiniModifier.VOLATILE)) {
            return XiniModifier.READ_ONLY;
        }
        if (written.test(XiniModifier.VOLATILE) && elsewhere.test(XiniModifier.READ_ONLY)) {
            return XiniModifier.VOLATILE;
        }
        return null;
    }

    /**
     * Reports the one exclusive pair whose members are both protective across same-path definitions.
     *
     * <p>The scope retains protective modifiers only. Consequently, a definition condition such as {@code required}
     * never combines with a protective modifier written on another definition of the same key.
     *
     * @param diagnostics active collector
     * @param facts written, inherited, and same-path facts
     * @param limit remaining limit
     * @return number emitted
     */
    private static int samePathPairs(@NotNull final Diagnostics diagnostics, @NotNull final EntryFacts facts,
                                     final int limit) {
        if (limit == 0 || (facts.written().contains(XiniModifier.READ_ONLY)
                && facts.written().contains(XiniModifier.VOLATILE))) {
            return 0;
        }
        final XiniModifier own = clashingAcrossDefinitions(facts.written()::contains, facts.samePath()::contains);
        if (own == null) {
            return 0;
        }
        final XiniModifier other = own == XiniModifier.READ_ONLY ? XiniModifier.VOLATILE : XiniModifier.READ_ONLY;
        final Span ownSite = Objects.requireNonNull(facts.written().site(own), "own site");
        final Span firstOwnSite = Objects.requireNonNull(facts.samePath().site(own), "same-path own site");
        final Span otherSite = Objects.requireNonNull(facts.samePath().site(other), "same-path other site");
        if (firstOwnSite.start() != ownSite.start() || otherSite.start() >= ownSite.start()) {
            return 0;
        }
        ModifierReports.exclusive(diagnostics, XiniModifierCodes.VOLATILE_READ_ONLY, other, own, ownSite, otherSite,
                "written on another definition of this key", "key");
        return 1;
    }

    /**
     * Reports pairs wholly written on one declaration.
     *
     * @param diagnostics active collector
     * @param written written modifiers
     * @param target key or section
     * @param limit remaining limit
     * @return number emitted
     */
    private static int ownPairs(@NotNull final Diagnostics diagnostics, @NotNull final ModifierSet written,
                                @NotNull final String target, final int limit) {
        return ownPairs(diagnostics, written, target, limit, modifier -> false);
    }

    /**
     * Reports pairs wholly written on one declaration, leaving out every pair with a skipped member.
     *
     * @param diagnostics active collector
     * @param written written modifiers
     * @param target key, section or function
     * @param limit remaining limit
     * @param skipped the modifiers whose pairs are not reported
     * @return number emitted
     */
    private static int ownPairs(@NotNull final Diagnostics diagnostics, @NotNull final ModifierSet written,
                                @NotNull final String target, final int limit,
                                @NotNull final Predicate<XiniModifier> skipped) {
        int emitted = 0;
        for (final Pair pair : PAIRS) {
            if (emitted >= limit) {
                break;
            }
            if (!written.contains(pair.first()) || !written.contains(pair.second())
                    || skipped.test(pair.first()) || skipped.test(pair.second())) {
                continue;
            }
            final Span firstSite = Objects.requireNonNull(written.site(pair.first()), "first site");
            final Span secondSite = Objects.requireNonNull(written.site(pair.second()), "second site");
            final boolean firstEarlier = firstSite.start() <= secondSite.start();
            ModifierReports.exclusive(diagnostics, pair.code(),
                    firstEarlier ? pair.first() : pair.second(), firstEarlier ? pair.second() : pair.first(),
                    firstEarlier ? secondSite : firstSite, firstEarlier ? firstSite : secondSite,
                    '`' + (firstEarlier ? pair.first().keyword() : pair.second().keyword()) + "` is written here",
                    target);
            emitted++;
        }
        return emitted;
    }

    /**
     * Rejects a negative diagnostic limit.
     *
     * @param limit proposed limit
     * @throws IllegalArgumentException if {@code limit} is negative
     */
    private static void checkLimit(final int limit) {
        if (limit < 0) {
            throw new IllegalArgumentException("limit must not be negative");
        }
    }

    /**
     * Carries entry facts needed by modifier checks without retaining a value.
     *
     * @param written modifiers written on the entry
     * @param inherited modifiers inherited from proper section prefixes
     * @param samePath protective modifiers written by definitions of this path
     * @param keySpan key source span
     * @param lastSegment final segment of the key path
     * @param typeSpan type source span, or {@code null}
     * @param typeText written type text, or {@code null}
     * @param typed whether any type annotation is present
     * @param optional whether its usable type is optional
     * @param hasDelimiter whether a delimiter is present
     * @param computed whether the value is a computed site
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record EntryFacts(@NotNull ModifierSet written,
                      @NotNull ModifierSet inherited,
                      @NotNull ModifierSet samePath,
                      @NotNull Span keySpan,
                      @NotNull String lastSegment,
                      @Nullable Span typeSpan,
                      @Nullable String typeText,
                      boolean typed,
                      boolean optional,
                      boolean hasDelimiter,
                      boolean computed) {
        /**
         * Rejects null required facts.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public EntryFacts {
            Objects.requireNonNull(written, "written");
            Objects.requireNonNull(inherited, "inherited");
            Objects.requireNonNull(samePath, "samePath");
            Objects.requireNonNull(keySpan, "keySpan");
            Objects.requireNonNull(lastSegment, "lastSegment");
        }
    }

    /**
     * Defines one unordered exclusive pair and its diagnostic.
     *
     * @param first first table member
     * @param second second table member
     * @param code diagnostic raised by the pair
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Pair(@NotNull XiniModifier first, @NotNull XiniModifier second,
                        @NotNull XiniModifierCodes code) {
    }
}
