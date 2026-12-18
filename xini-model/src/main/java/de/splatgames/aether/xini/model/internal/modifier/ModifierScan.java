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

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.internal.entry.ItemWalk;
import de.splatgames.aether.xini.model.internal.entry.PathReader;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.path.SectionPath;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Performs the single silent modifier walk shared by entry reading and load-wide protection.
 *
 * <p>The scan is iterative over sections and entries. When supplied a budget it preserves entry-reading charges:
 * each modified header and each definition with a protective modifier costs one step. A {@code null} budget makes
 * the scan uncharged. Inactive-item filtering belongs in this walk when conditional evaluation is available.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModifierScan {

    /**
     * Prevents construction of the static helper.
     */
    private ModifierScan() {
        throw new AssertionError("no instances");
    }

    /**
     * Scans one parsed file and returns its scope and positioned modifier contributions.
     *
     * @param view parsed file view
     * @param document owning document
     * @param options load options
     * @param active evaluated active-item index
     * @param budget optional load-step budget
     * @param cancellation cooperative cancellation token
     * @param stepLimit callback for the syntax site refused by the budget
     * @return completed scan, or {@code null} after a budget refusal
     * @throws NullPointerException if a required argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    static Result run(@NotNull final FileView view, @NotNull final XiniDocument document,
                      @NotNull final XiniLoadOptions options, @NotNull final ActiveItems active,
                      @Nullable final Budget budget, @NotNull final Cancellation cancellation,
                      @NotNull final Consumer<Span> stepLimit) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(active, "active");
        Objects.requireNonNull(cancellation, "cancellation");
        Objects.requireNonNull(stepLimit, "stepLimit");
        final ModifierScope.Builder scope = ModifierScope.builder();
        final List<Header> headers = new ArrayList<>();
        final List<Definition> definitions = new ArrayList<>();
        final List<XiniPath> prefixes = new ArrayList<>();
        for (final ItemWalk.Step step : ItemWalk.steps(view, active, cancellation)) {
            cancellation.checkCancelled();
            if (step instanceof final ItemWalk.Header header) {
                final PathReader.Reading reading = PathReader.section(header.view(), document.level(),
                        options.iniSectionSeparator(), options.syntaxLimits().maxPathDepth(), cancellation);
                final XiniPath prefix = reading.outcome() == PathReader.Outcome.ROOT ? XiniPath.root()
                        : reading.outcome() == PathReader.Outcome.PATH
                        ? Objects.requireNonNull(reading.path(), "section path") : null;
                while (prefixes.size() <= header.section()) {
                    prefixes.add(null);
                }
                prefixes.set(header.section(), prefix);
                if (!header.active()) {
                    continue;
                }
                final ModifierSet written = ModifierReader.read(header.view().modifiers()).set();
                scope.observe(written);
                if (!written.isEmpty() && !charge(budget, header.view().syntax().span(), stepLimit)) {
                    return null;
                }
                if (prefix != null) {
                    scope.header(prefix, written);
                    headers.add(new Header(prefix, written));
                }
                continue;
            }
            if (!(step instanceof final ItemWalk.Entries entries) || !entries.active()) {
                continue;
            }
            final XiniPath prefix = entries.section() < 0 ? XiniPath.root() : prefixes.get(entries.section());
            if (prefix != null && !scanEntries(entries.entries(), prefix, document, options, budget, cancellation,
                    stepLimit, scope, definitions)) {
                return null;
            }
        }
        return new Result(scope.build(), headers, definitions);
    }

    /**
     * Scans active modified entries below one readable section.
     *
     * @param entries active entries in source order
     * @param prefix absolute section prefix
     * @param document owning document
     * @param options load options
     * @param budget optional load-step budget
     * @param cancellation cooperative cancellation token
     * @param stepLimit budget-refusal callback
     * @param scope modifier-scope builder
     * @param definitions positioned definition output
     * @return whether the scan completed
     */
    private static boolean scanEntries(@NotNull final List<EntryView> entries, @NotNull final XiniPath prefix,
                                       @NotNull final XiniDocument document, @NotNull final XiniLoadOptions options,
                                       @Nullable final Budget budget, @NotNull final Cancellation cancellation,
                                       @NotNull final Consumer<Span> stepLimit,
                                       @NotNull final ModifierScope.Builder scope,
                                       @NotNull final List<Definition> definitions) {
        int index = 0;
        for (final EntryView entry : entries) {
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            if (entry.syntax().child(XiniKind.MODIFIER_LIST.kind()) == null) {
                index++;
                continue;
            }
            final ModifierSet written = ModifierReader.read(entry.modifiers()).set();
            scope.observe(written);
            if (written.protective().isEmpty()) {
                index++;
                continue;
            }
            if (!charge(budget, entry.syntax().span(), stepLimit)) {
                return false;
            }
            final PathReader.Reading reading = PathReader.key(entry, document.level(),
                    options.syntaxLimits().maxPathDepth(), cancellation);
            if (reading.outcome() == PathReader.Outcome.PATH) {
                final XiniPath relative = Objects.requireNonNull(reading.path(), "entry path");
                final SectionPath sectionPath = SectionPath.of(prefix);
                if (sectionPath.admits(relative, options.syntaxLimits().maxPathDepth())) {
                    final XiniPath path = sectionPath.key(relative);
                    scope.entry(path, written);
                    definitions.add(new Definition(path, written));
                }
            }
            index++;
        }
        return true;
    }

    /**
     * Charges one optional budget and reports its refused site.
     *
     * @param budget optional budget
     * @param site charged syntax site
     * @param stepLimit refusal callback
     * @return whether the charge succeeded
     */
    private static boolean charge(@Nullable final Budget budget, @NotNull final Span site,
                                  @NotNull final Consumer<Span> stepLimit) {
        if (budget == null) {
            return true;
        }
        try {
            budget.step();
            return true;
        } catch (final BudgetExceededException exceeded) {
            stepLimit.accept(site);
            return false;
        }
    }

    /**
     * Immutable result of a completed modifier scan.
     *
     * @param scope file-local modifier scope
     * @param headers successful section-header readings in source order
     * @param definitions protective definitions in source order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Result(@NotNull ModifierScope scope, @NotNull @Unmodifiable List<Header> headers,
                  @NotNull @Unmodifiable List<Definition> definitions) {

        /**
         * Copies contribution lists into immutable storage.
         *
         * @throws NullPointerException if a component or list element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Result {
            Objects.requireNonNull(scope, "scope");
            headers = List.copyOf(Objects.requireNonNull(headers, "headers"));
            definitions = List.copyOf(Objects.requireNonNull(definitions, "definitions"));
        }
    }

    /**
     * One successfully decoded section-header contribution.
     *
     * @param path section path
     * @param written modifiers written on the header
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Header(@NotNull XiniPath path, @NotNull ModifierSet written) {

        /**
         * Validates one header contribution.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Header {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(written, "written");
        }
    }

    /**
     * One successfully decoded protective definition contribution.
     *
     * @param path key path
     * @param written modifiers written on the definition
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Definition(@NotNull XiniPath path, @NotNull ModifierSet written) {

        /**
         * Validates one definition contribution.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Definition {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(written, "written");
        }
    }
}
