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

package de.splatgames.aether.xini.model.internal.header;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.xini.model.diagnostic.XiniIncludeCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniOverrideCodes;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.internal.IncludePathDiagnostics;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.model.internal.merge.ModelProviders;
import de.splatgames.aether.xini.model.load.IncludePathCheck;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.load.internal.GrantLookup;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.OpenTarget;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves active quoted {@code open} targets of one file through the load's immutable resource snapshot.
 *
 * <p>Targets inherited by multiple declarations are deduplicated by their original source span. Accepted path normal
 * forms share one resolver lookup, while every written site retains its own diagnostics and exact-text grant mapping.
 * The reader never loads target content.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class GrantsReader {

    /**
     * Prevents construction of the static helper.
     */
    private GrantsReader() {
        throw new AssertionError("no instances");
    }

    /**
     * Resolves every active quoted target written by one file.
     *
     * @param context active query context
     * @param key granting file key
     * @return immutable successful target mapping
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static FileGrants read(@NotNull final QueryContext context, @NotNull final FileKey key) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(key, "key");
        final FileEntries entries = context.get(XiniModelQueries.FILE_ENTRIES, key);
        final List<OpenTarget> sites = quotedTargets(context, entries);
        if (sites.isEmpty()) {
            return FileGrants.empty();
        }
        final XiniLoadOptions options = context.input(XiniModelQueries.LOAD_OPTIONS, key.load());
        final Diagnostics diagnostics = context.diagnostics();
        final Map<String, ResourceLookup> lookups = new HashMap<>();
        final Map<String, ResourceId> granted = new LinkedHashMap<>();
        boolean reportedRead = false;
        int reports = 0;
        for (int index = 0; index < sites.size(); index++) {
            if ((index & 1_023) == 0) {
                context.checkCancelled();
            }
            final OpenTarget target = sites.get(index);
            final IncludePathCheck check = XiniResolvers.checkIncludePath(target.text());
            if (check instanceof final IncludePathCheck.Rejected rejected) {
                if (reports < ModelProviders.MAX_FORWARDED
                        && diagnostics.isEnabled(XiniIncludeCodes.INVALID_INCLUDE_PATH, target.span())) {
                    diagnostics.emit(IncludePathDiagnostics.invalid(target.span(), rejected));
                    reports++;
                }
                continue;
            }
            final IncludePathCheck.Accepted accepted = (IncludePathCheck.Accepted) check;
            final Diagnostic portability = IncludePathDiagnostics.nonPortable(target.span(), accepted);
            if (portability != null && reports < ModelProviders.MAX_FORWARDED
                    && diagnostics.isEnabled(XiniIncludeCodes.NON_PORTABLE_INCLUDE, target.span())) {
                diagnostics.emit(portability);
                reports++;
            }
            ResourceLookup lookup = lookups.get(accepted.request());
            if (lookup == null) {
                if (!reportedRead) {
                    context.reportUntrackedRead();
                    reportedRead = true;
                }
                lookup = GrantLookup.resolve(options.resources(), accepted.request(), key.resource());
                lookups.put(accepted.request(), lookup);
            }
            switch (lookup) {
                case final ResourceLookup.Found found -> granted.put(target.text(), found.resource());
                case ResourceLookup.NotFound ignored -> {
                    if (reports < ModelProviders.MAX_FORWARDED
                            && diagnostics.isEnabled(XiniOverrideCodes.GRANT_NOT_FOUND, target.span())) {
                        diagnostics.report(XiniOverrideCodes.GRANT_NOT_FOUND, target.span(),
                                Arg.path("path", ModelReports.bounded(target.text())));
                        reports++;
                    }
                }
                case final ResourceLookup.Denied denied -> {
                    if (reports < ModelProviders.MAX_FORWARDED
                            && diagnostics.isEnabled(XiniIncludeCodes.INCLUDE_OUTSIDE_ROOTS, target.span())) {
                        final Diagnostic diagnostic = Diagnostic.builder(XiniIncludeCodes.INCLUDE_OUTSIDE_ROOTS,
                                        XiniIncludeCodes.INCLUDE_OUTSIDE_ROOTS.message(
                                                Arg.path("path", ModelReports.bounded(target.text()))))
                                .primary(target.span(), null)
                                .note(ModelReports.bounded(denied.reason()))
                                .build();
                        diagnostics.emit(diagnostic);
                        reports++;
                    }
                }
                case final ResourceLookup.Invalid invalid -> {
                    if (reports < ModelProviders.MAX_FORWARDED
                            && diagnostics.isEnabled(XiniIncludeCodes.INVALID_INCLUDE_PATH, target.span())) {
                        diagnostics.report(XiniIncludeCodes.INVALID_INCLUDE_PATH, target.span(),
                                Arg.text("reason", ModelReports.bounded(invalid.reason())));
                        reports++;
                    }
                }
            }
        }
        if (reports >= ModelProviders.MAX_FORWARDED) {
            ModelReports.limit(diagnostics, sites.getLast().span(), key.resource().canonical(),
                    ModelProviders.MAX_FORWARDED, "grant diagnostics", null);
        }
        return FileGrants.of(granted);
    }

    /**
     * Reports whether active file entries contain a quoted open target.
     *
     * <p>The scan polls the query cancellation token while it walks active section and declaration metadata, before the
     * caller decides whether to demand the grant query.
     *
     * @param context active query context
     * @param entries active file entries
     * @return whether a quoted target is present
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public static boolean hasQuotedTarget(@NotNull final QueryContext context, @NotNull final FileEntries entries) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(entries, "entries");
        final int[] inspected = {0};
        for (final SectionDeclaration section : entries.sections()) {
            checkCancelled(context, inspected);
            for (final OpenTarget target : section.modifiers().openTargets()) {
                checkCancelled(context, inspected);
                if (target.isFile()) {
                    return true;
                }
            }
        }
        for (final Declaration declaration : entries.declarations()) {
            checkCancelled(context, inspected);
            for (final OpenTarget target : declaration.effectiveModifiers().openTargets()) {
                checkCancelled(context, inspected);
                if (target.isFile()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Collects distinct quoted targets in source order from active section and declaration facts.
     *
     * @param context active query context
     * @param entries active file entries
     * @return immutable target list
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static List<OpenTarget> quotedTargets(@NotNull final QueryContext context,
                                                   @NotNull final FileEntries entries) {
        final Map<Span, OpenTarget> distinct = new LinkedHashMap<>();
        final int[] inspected = {0};
        for (final SectionDeclaration section : entries.sections()) {
            checkCancelled(context, inspected);
            addQuoted(context, section.modifiers().openTargets(), distinct, inspected);
        }
        for (final Declaration declaration : entries.declarations()) {
            checkCancelled(context, inspected);
            addQuoted(context, declaration.effectiveModifiers().openTargets(), distinct, inspected);
        }
        final List<OpenTarget> ordered = new ArrayList<>(distinct.values());
        ordered.sort(Comparator.comparingInt((OpenTarget target) -> target.span().start())
                .thenComparingInt(target -> target.span().end()));
        return List.copyOf(ordered);
    }

    /**
     * Adds quoted targets to a source-span identity map.
     *
     * @param context active query context
     * @param targets candidate targets
     * @param distinct retained targets by span
     * @param inspected mutable count of inspected input elements
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static void addQuoted(@NotNull final QueryContext context, @NotNull final List<OpenTarget> targets,
                                  @NotNull final Map<Span, OpenTarget> distinct, @NotNull final int[] inspected) {
        for (final OpenTarget target : targets) {
            checkCancelled(context, inspected);
            if (target.isFile()) {
                distinct.putIfAbsent(target.span(), target);
            }
        }
    }

    /**
     * Polls cancellation before every bounded batch of input elements.
     *
     * @param context active query context
     * @param inspected mutable count of inspected input elements
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static void checkCancelled(@NotNull final QueryContext context, @NotNull final int[] inspected) {
        if ((inspected[0]++ & 1_023) == 0) {
            context.checkCancelled();
        }
    }
}
