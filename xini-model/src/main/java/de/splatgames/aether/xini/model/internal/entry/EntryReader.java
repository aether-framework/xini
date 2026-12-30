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

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.BudgetLimits;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticSink;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.SymbolReference;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.diagnostic.XiniPathCodes;
import de.splatgames.aether.xini.model.document.DocumentNames;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.internal.access.EntryAccess;
import de.splatgames.aether.xini.model.internal.condition.ConditionReader;
import de.splatgames.aether.xini.model.internal.condition.ConditionReports;
import de.splatgames.aether.xini.model.internal.condition.SymbolReferences;
import de.splatgames.aether.xini.model.internal.modifier.LoadProtection;
import de.splatgames.aether.xini.model.internal.modifier.ModifierChecks;
import de.splatgames.aether.xini.model.internal.modifier.ModifierReader;
import de.splatgames.aether.xini.model.internal.modifier.ModifierReports;
import de.splatgames.aether.xini.model.internal.modifier.ModifierScope;
import de.splatgames.aether.xini.model.internal.secret.SecretRanges;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.PathSegment;
import de.splatgames.aether.xini.model.path.SectionPath;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.type.AnnotationNames;
import de.splatgames.aether.xini.model.type.TypeRef;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.InferredValue;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.ValueFinding;
import de.splatgames.aether.xini.model.value.ValueInference;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.profile.LexicalRules;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.value.ComputedValueView;
import de.splatgames.aether.xini.syntax.view.value.PlainValueView;
import de.splatgames.aether.xini.syntax.view.value.ValueView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Supplier;

/**
 * Iteratively reads typed entry views into bounded model declarations.
 *
 * <p>Each ordinary section and each entry costs one step before it is inspected. Paths are decoded according to the
 * document language level, and malformed input produces diagnostics instead of escaping as exceptions. The helper is
 * stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("removal") // the deprecated nested types leave the public API in 1.0, not this code
public final class EntryReader {

    /**
     * Maximum diagnostics that one entry walk emits before it ends the walk.
     */
    private static final int MAX_DIAGNOSTICS = 1_000_000;

    /**
     * Prevents instantiation of the static helper.
     */
    private EntryReader() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads one parsed document under model and syntax limits.
     *
     * @param file queried file key
     * @param document parsed document
     * @param options load options
     * @param protection protective modifiers contributed across the load
     * @param diagnostics active collector
     * @param cancellation cooperative token
     * @param scriptText whether computed sites retain their source
     * @param scriptsRun whether computed sites execute as scripts
     * @param masksSecrets whether messages mask what a {@code secret} key holds
     * @param active evaluated branch activity and symbols
     * @param steps items of the file in source order
     * @param minor minor version of the language that the file uses
     * @param annotationNames meanings of names in annotations, asked only when an annotation needs them
     * @param exportedTypes tells for a module and a normalized name whether a file that this one sees exports the type
     * @return immutable declarations and charged work
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static FileEntries read(@NotNull final FileKey file, @NotNull final XiniDocument document,
                            @NotNull final XiniLoadOptions options, @NotNull final LoadProtection protection,
                            @NotNull final Diagnostics diagnostics, @NotNull final Cancellation cancellation,
                            final boolean scriptText, final boolean scriptsRun, final boolean masksSecrets,
                            @NotNull final ActiveItems active, @NotNull final List<ItemWalk.Step> steps,
                            final int minor, @NotNull final Supplier<AnnotationNames> annotationNames,
                            @NotNull final BiPredicate<String, String> exportedTypes) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(protection, "protection");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        Objects.requireNonNull(active, "active");
        Objects.requireNonNull(steps, "steps");
        Objects.requireNonNull(annotationNames, "annotationNames");
        Objects.requireNonNull(exportedTypes, "exportedTypes");
        final FileView view = document.view();
        if (document.image() == null || view == null) {
            return EntryAccess.entries(file, List.of(), List.of(), 0L, FileEntries.WalkTermination.COMPLETE);
        }
        if (ConditionReader.hasFrontendLimit(document, cancellation)) {
            return EntryAccess.entries(file, List.of(), List.of(), 0L, FileEntries.WalkTermination.FRONTEND_LIMIT,
                    List.of(), false);
        }
        final Budget budget = Budget.create(
                BudgetLimits.defaults().withMaxSteps(options.limits().maxLoadSteps()), cancellation);
        final List<Declaration> declarations = new ArrayList<>();
        final List<SectionDeclaration> sections = new ArrayList<>();
        final Set<XiniPath> paths = new LinkedHashSet<>();
        final BitSet conditional = new BitSet();
        final Map<Integer, SymbolReference> symbolReferences = new LinkedHashMap<>();
        final List<FileEntries.DeferredComposite> deferredComposites = new ArrayList<>();
        final DocumentNames names = DocumentNames.of(view, XiniLanguage.of(document.level(), document.options()),
                options.iniSectionSeparator(), cancellation);
        final ReadContext read = new ReadContext(file, document, names, options, protection, diagnostics, budget,
                cancellation, scriptText, scriptsRun, masksSecrets, declarations, sections, paths, conditional,
                symbolReferences, deferredComposites, active, true,
                FileEntries.WalkTermination.COMPLETE, minor, annotationNames, exportedTypes);
        final Diagnostics discarded = Diagnostics.builder().sink(DiagnosticSink.discarding()).retain(false).build();
        final List<Declaration> inactive = new ArrayList<>();
        final ReadContext inactiveRead = new ReadContext(file, document, names, options, protection, discarded,
                budget, cancellation, false, scriptsRun, masksSecrets, inactive, new ArrayList<>(),
                new LinkedHashSet<>(), new BitSet(), new LinkedHashMap<>(), new ArrayList<>(), active,
                false, FileEntries.WalkTermination.COMPLETE, minor, annotationNames, exportedTypes);
        if (document.level() == XiniLevel.XINI && !scanModifiers(steps, read, inactiveRead)) {
            return finish(read, inactiveRead, active, steps);
        }
        final SectionView rootSection = view.rootSection();
        final XiniPath leading = rootSection == null || names.defines(rootSection) ? XiniPath.root() : null;
        final List<XiniPath> prefixes = new ArrayList<>();
        boolean inactiveClosed = false;
        for (final ItemWalk.Step step : steps) {
            cancellation.checkCancelled();
            if (step instanceof final ItemWalk.Header header) {
                if (!readHeader(header, prefixes, read)) {
                    return finish(read, inactiveRead, active, steps);
                }
                continue;
            }
            if (!(step instanceof final ItemWalk.Entries entries)) {
                continue;
            }
            final XiniPath prefix = entries.section() >= 0 ? prefixes.get(entries.section()) : leading;
            if (prefix == null) {
                if (!skipSection(entries.entries(), read)) {
                    return finish(read, inactiveRead, active, steps);
                }
            } else if (entries.active()) {
                if (!readSection(entries.entries(), prefix, read)) {
                    return finish(read, inactiveRead, active, steps);
                }
            } else if (!inactiveClosed && !readSection(entries.entries(), prefix, inactiveRead)) {
                if (inactiveRead.termination == FileEntries.WalkTermination.STEP_LIMIT) {
                    read.reportLimit(entries.entries().getFirst().syntax().span(),
                            options.limits().maxLoadSteps(), "load steps",
                            "raise the limit with `LoadLimits.withMaxLoadSteps(long)`");
                    read.termination = FileEntries.WalkTermination.STEP_LIMIT;
                    return finish(read, inactiveRead, active, steps);
                }
                inactiveClosed = true;
            }
        }
        return finish(read, inactiveRead, active, steps);
    }

    /**
     * Reads and stores one section header step.
     *
     * <p>A section that the profile ignores gets no prefix, so its entries are charged and skipped.
     *
     * @param header section step
     * @param prefixes mutable section-number lookup
     * @param read active walk state
     * @return whether the walk may continue
     */
    private static boolean readHeader(@NotNull final ItemWalk.Header header,
                                      @NotNull final List<XiniPath> prefixes,
                                      @NotNull final ReadContext read) {
        final SectionView section = header.view();
        try {
            read.budget.step();
        } catch (final BudgetExceededException exceeded) {
            read.reportLimit(section.syntax().span(), read.options.limits().maxLoadSteps(), "load steps",
                    "raise the limit with `LoadLimits.withMaxLoadSteps(long)`");
            read.termination = FileEntries.WalkTermination.STEP_LIMIT;
            return false;
        }
        while (prefixes.size() <= header.section()) {
            prefixes.add(null);
        }
        if (!read.names.defines(section)) {
            return true;
        }
        final PathReader.Reading reading = PathReader.section(section, read.document.level(),
                read.options.iniSectionSeparator(), read.options.syntaxLimits().maxPathDepth(), read.cancellation);
        final XiniPath prefix;
        if (reading.outcome() == PathReader.Outcome.ROOT) {
            prefix = XiniPath.root();
        } else if (reading.outcome() == PathReader.Outcome.PATH) {
            prefix = read.names.section(Objects.requireNonNull(reading.path(), "path"));
        } else {
            prefix = null;
        }
        prefixes.set(header.section(), prefix);
        if (!header.active() || reading.outcome() == PathReader.Outcome.ROOT) {
            return true;
        }
        if (prefix == null) {
            if (reading.outcome() == PathReader.Outcome.TOO_DEEP) {
                read.termination = FileEntries.WalkTermination.SKIPPED_ENTRIES;
            }
            read.reportPathProblem(reading);
            if (read.diagnosticLimitReached) {
                read.termination = FileEntries.WalkTermination.DIAGNOSTIC_LIMIT;
                return false;
            }
            return true;
        }
        final Span pathSpan = Objects.requireNonNull(reading.span(), "span");
        final LineMap lines = read.document.unit().text().lines();
        final int start = pathSpan.start();
        final ModifierReader.Reading modifierReading = read.document.level() == XiniLevel.XINI
                ? ModifierReader.read(section.modifiers())
                : new ModifierReader.Reading(ModifierSet.empty(), List.of());
        final SectionDeclaration declaration = SectionDeclaration.of(prefix, read.file.resource(), read.sections.size(),
                sectionHeaderSpan(section), pathSpan, lines.lineOf(start) + 1,
                lines.column(start, ColumnUnit.CODE_POINT) + 1).withModifiers(modifierReading.set());
        read.sections.add(declaration);
        read.reportModifierProblems(modifierReading);
        if (!read.diagnosticLimitReached) {
            final int remaining = MAX_DIAGNOSTICS - read.diagnosticCount;
            read.diagnosticCount += ModifierChecks.header(read.diagnostics, modifierReading.set(),
                    read.scope.unitedAt(prefix), read.scope.inheritedAbove(prefix), remaining);
        }
        read.reportNonNfc(reading);
        final SectionDeclaration first = read.firstSections.putIfAbsent(prefix, declaration);
        if (first != null && !header.repeatsOpener()) {
            read.reportSectionReopened(first, declaration);
        }
        if (read.diagnosticLimitReached) {
            read.termination = FileEntries.WalkTermination.DIAGNOSTIC_LIMIT;
            return false;
        }
        return true;
    }

    /**
     * Scans active and inactive items once for section inheritance and sticky protective modifiers.
     *
     * <p>Active modifiers feed both scopes because an inactive entry may stand inside an unconditional section or
 * follow
     * an active protective declaration. Inactive modifiers feed only the inactive scope and therefore cannot affect the
     * selected configuration. Each modified syntax item is charged at most once.
     *
     * @param steps source-ordered item steps
     * @param read active walk state
     * @param inactiveRead inactive walk state sharing the budget
     * @return {@code false} when the load-step budget ends the scan
     */
    private static boolean scanModifiers(@NotNull final List<ItemWalk.Step> steps,
                                         @NotNull final ReadContext read,
                                         @NotNull final ReadContext inactiveRead) {
        final ModifierScope.Builder activeBuilder = ModifierScope.builder();
        final ModifierScope.Builder inactiveBuilder = ModifierScope.builder();
        final List<XiniPath> prefixes = new ArrayList<>();
        long inspectedEntries = 0L;
        for (final ItemWalk.Step step : steps) {
            read.cancellation.checkCancelled();
            if (step instanceof final ItemWalk.Header header) {
                final SectionView section = header.view();
                final PathReader.Reading path = PathReader.section(section, read.document.level(),
                        read.options.iniSectionSeparator(), read.options.syntaxLimits().maxPathDepth(),
                        read.cancellation);
                final XiniPath prefix = path.outcome() == PathReader.Outcome.ROOT ? XiniPath.root()
                        : path.outcome() == PathReader.Outcome.PATH
                        ? Objects.requireNonNull(path.path(), "section path") : null;
                while (prefixes.size() <= header.section()) {
                    prefixes.add(null);
                }
                prefixes.set(header.section(), prefix);
                if (prefix == null) {
                    continue;
                }
                final ModifierReader.Reading modifiers = ModifierReader.read(section.modifiers());
                inactiveBuilder.observe(modifiers.set());
                inactiveBuilder.header(prefix, modifiers.set());
                if (header.active()) {
                    activeBuilder.observe(modifiers.set());
                    activeBuilder.header(prefix, modifiers.set());
                }
                if (!modifiers.set().isEmpty() && !chargeModifier(section.syntax().span(), read)) {
                    return false;
                }
                continue;
            }
            if (!(step instanceof final ItemWalk.Entries entries)) {
                continue;
            }
            final XiniPath prefix = entries.section() < 0 ? XiniPath.root() : prefixes.get(entries.section());
            if (prefix == null) {
                continue;
            }
            for (final EntryView entry : entries.entries()) {
                if ((inspectedEntries & 1_023L) == 0L) {
                    read.cancellation.checkCancelled();
                }
                inspectedEntries++;
                if (entry.syntax().child(XiniKind.MODIFIER_LIST.kind()) == null) {
                    continue;
                }
                final ModifierSet written = ModifierReader.read(entry.modifiers()).set();
                inactiveBuilder.observe(written);
                if (entries.active()) {
                    activeBuilder.observe(written);
                }
                if (written.protective().isEmpty()) {
                    continue;
                }
                if (!chargeModifier(entry.syntax().span(), read)) {
                    return false;
                }
                final PathReader.Reading path = PathReader.key(entry, read.document.level(),
                        read.options.syntaxLimits().maxPathDepth(), read.cancellation);
                if (path.outcome() != PathReader.Outcome.PATH) {
                    continue;
                }
                final XiniPath relative = Objects.requireNonNull(path.path(), "entry path");
                final SectionPath sectionPath = SectionPath.of(prefix);
                if (!sectionPath.admits(relative, read.options.syntaxLimits().maxPathDepth())) {
                    continue;
                }
                final XiniPath absolute = sectionPath.key(relative);
                inactiveBuilder.entry(absolute, written);
                if (entries.active()) {
                    activeBuilder.entry(absolute, written);
                }
            }
        }
        read.scope = activeBuilder.build();
        inactiveRead.scope = inactiveBuilder.build();
        return true;
    }

    /**
     * Charges one modified syntax item through the shared load budget.
     *
     * @param span modified item span
     * @param read active reporting context
     * @return whether the step was accepted
     */
    private static boolean chargeModifier(@NotNull final Span span, @NotNull final ReadContext read) {
        try {
            read.budget.step();
            return true;
        } catch (final BudgetExceededException exceeded) {
            read.reportLimit(span, read.options.limits().maxLoadSteps(), "load steps",
                    "raise the limit with `LoadLimits.withMaxLoadSteps(long)`");
            read.termination = FileEntries.WalkTermination.STEP_LIMIT;
            return false;
        }
    }

    /**
     * Charges entries below an unusable section header without defining phantom keys.
     *
     * @param entries entries below an unusable section header
     * @param read shared walk state
     * @return {@code false} when the finite step limit ends the walk
     */
    private static boolean skipSection(@NotNull final List<EntryView> entries, @NotNull final ReadContext read) {
        for (final EntryView entry : entries) {
            try {
                read.budget.step();
            } catch (final BudgetExceededException exceeded) {
                read.reportLimit(entry.syntax().span(), read.options.limits().maxLoadSteps(), "load steps",
                        "raise the limit with `LoadLimits.withMaxLoadSteps(long)`");
                read.termination = FileEntries.WalkTermination.STEP_LIMIT;
                return false;
            }
        }
        return true;
    }

    /**
     * Reads all valid entries of one section.
     *
     * @param entries entries with one section context
     * @param prefix section prefix
     * @param read shared walk state
     * @return {@code false} when a finite key, step or diagnostic limit ends the walk
     */
    private static boolean readSection(@NotNull final List<EntryView> entries, @NotNull final XiniPath prefix,
                                       @NotNull final ReadContext read) {
        for (final EntryView entry : entries) {
            try {
                read.budget.step();
            } catch (final BudgetExceededException exceeded) {
                read.reportLimit(entry.syntax().span(), read.options.limits().maxLoadSteps(), "load steps",
                        "raise the limit with `LoadLimits.withMaxLoadSteps(long)`");
                read.termination = FileEntries.WalkTermination.STEP_LIMIT;
                return false;
            }
            final PathReader.Reading reading = PathReader.key(entry, read.document.level(),
                    read.options.syntaxLimits().maxPathDepth(), read.cancellation);
            if (reading.outcome() == PathReader.Outcome.REPORTED) {
                continue;
            }
            if (reading.outcome() != PathReader.Outcome.PATH) {
                if (reading.outcome() == PathReader.Outcome.TOO_DEEP) {
                    read.termination = FileEntries.WalkTermination.SKIPPED_ENTRIES;
                }
                read.reportPathProblem(reading);
                if (read.diagnosticLimitReached) {
                    read.termination = FileEntries.WalkTermination.DIAGNOSTIC_LIMIT;
                    return false;
                }
                continue;
            }
            final XiniPath relative = read.names.key(prefix, Objects.requireNonNull(reading.path(), "path"));
            final Span keySpan = Objects.requireNonNull(reading.span(), "span");
            final SectionPath sectionPath = SectionPath.of(prefix);
            if (!sectionPath.admits(relative, read.options.syntaxLimits().maxPathDepth())) {
                read.reportLimit(keySpan, read.options.syntaxLimits().maxPathDepth(), "path segments",
                        "raise the limit with `SyntaxLimits.withMaxPathDepth(int)`");
                read.termination = FileEntries.WalkTermination.SKIPPED_ENTRIES;
                if (read.diagnosticLimitReached) {
                    read.termination = FileEntries.WalkTermination.DIAGNOSTIC_LIMIT;
                    return false;
                }
                continue;
            }
            final XiniPath written = sectionPath.key(relative);
            final Declaration first = read.firstDeclarations.get(written);
            final boolean newPath = first == null;
            // the entries stay as long as the load, so the definitions of one key share its path
            final XiniPath path = newPath ? written : first.path();
            if (newPath && read.paths.size() == read.options.limits().maxKeys()) {
                read.reportLimit(keySpan, read.options.limits().maxKeys(), "keys",
                        "raise the limit with `LoadLimits.withMaxKeys(int)`");
                read.termination = FileEntries.WalkTermination.KEY_LIMIT;
                return false;
            }
            final TypeAnnotations.Reading type = read.readType(entry);
            if (read.diagnosticLimitReached) {
                read.termination = FileEntries.WalkTermination.DIAGNOSTIC_LIMIT;
                return false;
            }
            final ModifierReader.Reading modifierReading = read.document.level() == XiniLevel.XINI
                    ? ModifierReader.read(entry.modifiers())
                    : new ModifierReader.Reading(ModifierSet.empty(), List.of());
            final ModifierSet local = read.scope.effective(path, modifierReading.set());
            final ModifierSet effective = local.contains(XiniModifier.LOCAL)
                    ? local : local.union(read.protection.at(path));
            final boolean secret = effective.contains(XiniModifier.SECRET);
            read.reportModifierProblems(modifierReading);
            final ValueResult parsedValue = readValue(entry, read, secret && read.masksSecrets ? keySpan : null);
            if (parsedValue == null) {
                if (read.diagnosticLimitReached) {
                    read.termination = FileEntries.WalkTermination.DIAGNOSTIC_LIMIT;
                    return false;
                }
                if (read.termination == FileEntries.WalkTermination.STEP_LIMIT) {
                    return false;
                }
                continue;
            }
            if (parsedValue.deferredComposite && !read.retainConditional) {
                continue; // no type is checked in an inactive branch, and its ordinals have no gap
            }
            final int ordinal = read.nextDeclarationOrdinal++;
            if (parsedValue.deferredComposite) {
                final Span valueSpan = Objects.requireNonNull(parsedValue.span, "deferred value span");
                final LineMap lines = read.document.unit().text().lines();
                final int start = keySpan.start();
                read.deferredComposites.add(new FileEntries.DeferredComposite(path, entry.syntax().span(), keySpan,
                        valueSpan, lines.lineOf(start) + 1, lines.column(start, ColumnUnit.CODE_POINT) + 1,
                        type.typeSpan(), type.typeRef(), modifierReading.set(), effective, ordinal,
                        parsedValue.findingsTruncated,
                        parsedValue.elementMismatchReported));
                continue;
            }
            final XiniValue protectedValue = secret && parsedValue.value != null
                    && !(parsedValue.value instanceof XiniValue.Script)
                    && !(parsedValue.value instanceof XiniValue.Secret)
                    ? XiniValue.secret(parsedValue.value) : parsedValue.value;
            final ValueResult value = new ValueResult(protectedValue, parsedValue.span, parsedValue.reference,
                    false, false, false);
            final LineMap lines = read.document.unit().text().lines();
            final int start = keySpan.start();
            final Declaration declaration = Declaration.of(path, read.file.resource(), ordinal,
                    entry.syntax().span(), keySpan, value.span, lines.lineOf(start) + 1,
                    lines.column(start, ColumnUnit.CODE_POINT) + 1, value.value, type.typeSpan(), type.typeRef())
                    .withModifiers(modifierReading.set(), effective);
            if (read.document.level() == XiniLevel.XINI && !read.diagnosticLimitReached) {
                final String typeText = entry.type() == null || entry.type().type() == null
                        ? null : entry.type().type().syntax().text();
                final int remaining = MAX_DIAGNOSTICS - read.diagnosticCount;
                read.diagnosticCount += ModifierChecks.entry(read.diagnostics,
                        new ModifierChecks.EntryFacts(modifierReading.set(), read.scope.inheritedAbove(path),
                                read.scope.ownAt(path), keySpan, path.last(), type.typeSpan(), typeText,
                                entry.type() != null, type.typeRef() != null && type.typeRef().isOptional(),
                                entry.hasDelimiter(), value.value instanceof XiniValue.Script), remaining);
            }
            if (!entry.hasDelimiter() && type.typeRef() != null && !type.typeRef().isOptional()
                    && !modifierReading.set().contains(XiniModifier.REQUIRED) && read.reserveDiagnostic()) {
                TypeReports.declarationWithoutValue(read.diagnostics, declaration);
            }
            read.paths.add(path);
            read.declarations.add(declaration);
            if (value.reference != null) {
                read.symbolReferences.put(declaration.ordinal(), value.reference);
            }
            if (read.retainConditional && read.active.isConditional(keySpan.start())) {
                read.conditional.set(declaration.ordinal());
            }
            if (newPath) {
                read.firstDeclarations.put(path, declaration);
            }
            read.reportNonNfc(reading);
            if (newPath) {
                read.reportConfusable(declaration);
            }
            if (read.diagnosticLimitReached) {
                read.termination = FileEntries.WalkTermination.DIAGNOSTIC_LIMIT;
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the exact section-header node span rather than the containing section span.
     *
     * @param section ordinary section view
     * @return complete header syntax span
     */
    @NotNull
    private static Span sectionHeaderSpan(@NotNull final SectionView section) {
        final SyntaxNode header = section.syntax().child(XiniKind.SECTION_HEADER.kind());
        return Objects.requireNonNull(header, "section header").span();
    }

    /**
     * Finishes cross-declaration linting and creates the branch-aware result.
     *
     * @param read completed or truncated active walk state
     * @param inactiveRead completed or closed inactive walk state
     * @param active evaluated active-item index
     * @param steps items of the file in source order
     * @return immutable file entries
     */
    @NotNull
    private static FileEntries finish(@NotNull final ReadContext read,
                                      @NotNull final ReadContext inactiveRead,
                                      @NotNull final ActiveItems active,
                                      @NotNull final List<ItemWalk.Step> steps) {
        if (!read.diagnosticLimitReached) {
            read.reportValuesThatAreSections();
        }
        if (!read.diagnosticLimitReached && read.termination != FileEntries.WalkTermination.STEP_LIMIT) {
            reportInactiveDuplicates(read, inactiveRead.declarations, active);
        }
        if (read.diagnosticLimitReached) {
            read.termination = FileEntries.WalkTermination.DIAGNOSTIC_LIMIT;
        }
        final boolean completeByWalk = read.termination != FileEntries.WalkTermination.FRONTEND_LIMIT
                && read.termination != FileEntries.WalkTermination.STEP_LIMIT;
        final boolean hasSecret = read.scope.mentionsSecret() || inactiveRead.scope.mentionsSecret()
                || read.protection.mentionsSecret() || (read.document.view() != null
                && SecretRanges.hasSecretScript(steps, read.cancellation));
        if (read.document.view() != null && hasSecret) {
            final SecretRanges.Result secretRanges = SecretRanges.of(
                    Objects.requireNonNull(read.document.view(), "document view"), steps, read.document, active,
                    secretFileSymbolNames(read), read.scope, inactiveRead.scope, read.protection,
                    read.options.iniSectionSeparator(), read.names, read.options.limits().maxKeys(),
                    read.cancellation);
            return EntryAccess.entries(read.file, read.declarations, read.sections, inactiveRead.declarations,
                    read.conditional, read.budget.steps(), read.termination, secretRanges.ranges(),
                    secretRanges.complete() && read.protection.masksComplete() && completeByWalk,
                    read.symbolReferences, read.deferredComposites);
        }
        return EntryAccess.entries(read.file, read.declarations, read.sections, inactiveRead.declarations,
                read.conditional, read.budget.steps(), read.termination, List.of(),
                read.protection.masksComplete() && completeByWalk, read.symbolReferences, read.deferredComposites);
    }

    /**
     * Returns file symbols whose classified values are protected by a secret declaration.
     *
     * <p>The source definition becomes another representation of the protected value, so its literal must be masked
     * alongside the declaration's computed-value text. Host and built-in symbols have no file literal to add.
     *
     * @param read completed active walk state
     * @return insertion-ordered names of secret file symbols
     */
    @NotNull
    private static Set<String> secretFileSymbolNames(@NotNull final ReadContext read) {
        final Set<String> names = new LinkedHashSet<>();
        for (final Map.Entry<Integer, SymbolReference> entry : read.symbolReferences.entrySet()) {
            final Declaration declaration = read.declarations.get(entry.getKey());
            final SymbolReference reference = entry.getValue();
            if (declaration.isSecret() && reference.origin() == XiniSymbols.Origin.FILE) {
                names.add(reference.name());
            }
        }
        return names;
    }

    /**
     * Reports conflicts involving an inactive declaration while charging each candidate comparison.
     *
     * @param read active reporting state
     * @param inactive inactive declarations in document order
     * @param active evaluated branch index
     */
    private static void reportInactiveDuplicates(@NotNull final ReadContext read,
                                                 @NotNull final List<Declaration> inactive,
                                                 @NotNull final ActiveItems active) {
        if (inactive.isEmpty()) {
            return;
        }
        final Set<Declaration> inactiveSet = Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<XiniPath> inactivePaths = new LinkedHashSet<>();
        final Map<XiniPath, List<Declaration>> byPath = new LinkedHashMap<>();
        long inspected = 0L;
        for (final Declaration declaration : read.declarations) {
            if ((inspected & 1_023L) == 0L) {
                read.cancellation.checkCancelled();
            }
            inspected++;
            byPath.computeIfAbsent(declaration.path(), ignored -> new ArrayList<>()).add(declaration);
        }
        for (final Declaration declaration : inactive) {
            if ((inspected & 1_023L) == 0L) {
                read.cancellation.checkCancelled();
            }
            inspected++;
            inactiveSet.add(declaration);
            inactivePaths.add(declaration.path());
            byPath.computeIfAbsent(declaration.path(), ignored -> new ArrayList<>()).add(declaration);
        }
        final ConditionReports reports = new ConditionReports(read.diagnostics, read.document.unit().name());
        for (final Map.Entry<XiniPath, List<Declaration>> pathEntry : byPath.entrySet()) {
            if ((inspected & 1_023L) == 0L) {
                read.cancellation.checkCancelled();
            }
            inspected++;
            final List<Declaration> occurrences = pathEntry.getValue();
            if (!inactivePaths.contains(pathEntry.getKey())) {
                continue;
            }
            occurrences.sort(Comparator.comparingInt(declaration -> declaration.keySpan().start()));
            for (int laterIndex = 1; laterIndex < occurrences.size(); laterIndex++) {
                final Declaration later = occurrences.get(laterIndex);
                for (int earlierIndex = 0; earlierIndex < laterIndex; earlierIndex++) {
                    final Declaration earlier = occurrences.get(earlierIndex);
                    try {
                        read.budget.step();
                    } catch (final BudgetExceededException exceeded) {
                        read.reportLimit(later.keySpan(), read.options.limits().maxLoadSteps(), "load steps",
                                "raise the limit with `LoadLimits.withMaxLoadSteps(long)`");
                        read.termination = FileEntries.WalkTermination.STEP_LIMIT;
                        return;
                    }
                    if (!active.excludes(earlier.keySpan().start(), later.keySpan().start())
                            && (inactiveSet.contains(earlier) || inactiveSet.contains(later))) {
                        if (read.reserveDiagnostic()) {
                            reports.inactiveDuplicate(pathEntry.getKey(), earlier, later);
                        }
                        break;
                    }
                }
                if (read.diagnosticLimitReached) {
                    return;
                }
            }
        }
    }

    /**
     * Reads one optional value while guarding malformed host text.
     *
     * @param entry entry view
     * @param read shared walk state
     * @param secretKey key span when diagnostics must hide the value position
     * @return value and optional span, or {@code null} when malformed
     */
    @Nullable
    private static ValueResult readValue(@NotNull final EntryView entry, @NotNull final ReadContext read,
                                         @Nullable final Span secretKey) {
        if (!entry.hasDelimiter()) {
            return new ValueResult(null, null, null, false, false, false);
        }
        final ValueView valueView = entry.value();
        if (valueView == null) {
            return new ValueResult(new XiniValue.Text("", XiniType.STRING, ""), null, null, false, false, false);
        }
        if (valueView instanceof final ComputedValueView computed) {
            return computedSite(computed, read, secretKey);
        }
        if (read.document.level() == XiniLevel.XINI) {
            return readXiniValue(valueView, read, secretKey);
        }
        final String raw;
        final String text;
        final Span span;
        if (valueView instanceof final PlainValueView plain) {
            raw = plain.rawText();
            final LexicalRules rules = read.document.options().profile().lexicalRules();
            text = read.document.level() == XiniLevel.XINI ? raw : rules.stripQuotes() ? plain.unquotedText() : raw;
            final SyntaxToken token = plain.valueToken();
            span = token == null ? plain.syntax().span() : token.span();
        } else {
            raw = valueView.syntax().text();
            text = raw;
            span = valueView.syntax().span();
        }
        final int malformed = ModelReports.malformedIndex(raw, read.cancellation);
        if (malformed >= 0) {
            read.reportMalformedUtf16(span, 2L * (valueView.syntax().range().start() + malformed));
            return null;
        }
        return new ValueResult(new XiniValue.Text(text, XiniType.STRING, raw), span, null, false, false, false);
    }

    /**
     * Infers one non-computed XINI-level value.
     *
     * @param valueView parsed non-computed value view
     * @param read shared walk state
     * @param secretKey key span when diagnostics must hide the value position
     * @return inferred value and span, or {@code null} after rejection or a finite limit
     */
    @Nullable
    private static ValueResult readXiniValue(@NotNull final ValueView valueView, @NotNull final ReadContext read,
                                             @Nullable final Span secretKey) {
        if (valueView instanceof final PlainValueView plain && plain.valueToken() == null) {
            return new ValueResult(new XiniValue.Text("", XiniType.STRING, ""), plain.syntax().span(), null,
                    false, false, false);
        }
        final InferredValue inferred = ValueInference.infer(valueView, read.cancellation);
        try {
            read.budget.step(inferred.steps() - 1L);
        } catch (final BudgetExceededException exceeded) {
            read.reportLimit(valueView.syntax().span(), read.options.limits().maxLoadSteps(), "load steps",
                    "raise the limit with `LoadLimits.withMaxLoadSteps(long)`");
            read.termination = FileEntries.WalkTermination.STEP_LIMIT;
            return null;
        }
        if (!(inferred.form() == InferredValue.Form.BARE && inferred.status() == InferredValue.Status.VALUE)) {
            read.reportValueFindings(inferred, secretKey,
                    valueView.syntax().range().start());
        }
        if (inferred.status() != InferredValue.Status.VALUE) {
            if (inferred.hasDeferredUnits()) {
                return new ValueResult(null, valueView.syntax().span(), null, true, inferred.findingsTruncated(),
                        inferred.findings().stream().anyMatch(finding ->
                                finding.kind() == ValueFinding.Kind.ELEMENT_TYPE_MISMATCH));
            }
            return null;
        }
        final Span span;
        if (valueView instanceof final PlainValueView plain) {
            final SyntaxToken token = plain.valueToken();
            span = token == null ? plain.syntax().span() : token.span();
        } else {
            span = valueView.syntax().span();
        }
        return new ValueResult(Objects.requireNonNull(inferred.value(), "inferred.value"), span, null,
                false, false, false);
    }

    /**
     * Retains one computed site while withholding source under {@code deny} or after an unclosed delimiter.
     *
     * <p>Recovery can extend an unclosed computed node through subsequent file text, so that text cannot become script
     * source even when the effective mode normally retains source. An undefined one-name body reports {@code XINI1727}
     * naming the symbol, except under a secret key: there the body is part of the secret value, so even its name stays
     * out of every diagnostic.
     *
     * @param computed computed-value view
     * @param read shared walk state
     * @param secretKey key span when diagnostics must hide the script position
     * @return script value and syntax span, or {@code null} for malformed UTF-16
     */
    @Nullable
    private static ValueResult computedSite(@NotNull final ComputedValueView computed,
                                            @NotNull final ReadContext read, @Nullable final Span secretKey) {
        final SyntaxToken open = computed.open();
        final SyntaxToken close = computed.close();
        final int start = open == null ? computed.syntax().range().start() : open.range().end();
        final int candidateEnd = close == null ? computed.syntax().range().end() : close.range().start();
        final int end = Math.max(start, candidateEnd);
        final String raw = read.document.text().substring(start, end);
        final int malformed = ModelReports.malformedIndex(raw, read.cancellation);
        if (malformed >= 0) {
            read.reportMalformedUtf16(secretKey == null ? computed.syntax().span() : secretKey,
                    secretKey == null ? 2L * (start + malformed) : 2L * start);
            return null;
        }
        final SymbolReferences.Classification classification = SymbolReferences.classify(
                computed, read.document.text(), read.active.symbols(), read.cancellation);
        if (classification.reference() != null) {
            return new ValueResult(Objects.requireNonNull(classification.value(), "symbol value"),
                    computed.syntax().span(), classification.reference(), false, false, false);
        }
        final Span undefined = classification.undefinedName();
        if (undefined != null && secretKey == null && !read.scriptsRun && read.document.level() == XiniLevel.XINI
                && read.reserveDiagnostic()) {
            final String symbol = read.document.text().substring(undefined.start(), undefined.end());
            ModelReports.undefinedSymbolReference(read.diagnostics, undefined, symbol, read.scriptText);
        }
        final LineMap lines = read.document.unit().text().lines();
        final int line = lines.lineOf(start) + 1;
        final int column = lines.column(start, ColumnUnit.CODE_POINT) + 1;
        final String sourceName = read.document.unit().name();
        final String fileName = sourceName.isEmpty() ? read.file.resource().canonical() : sourceName;
        final ScriptText script = ScriptText.of(read.scriptText && close != null ? raw : "", fileName, line, column);
        return new ValueResult(new XiniValue.Script(script), computed.syntax().span(), null, false, false, false);
    }

    /**
     * Carries mutable state confined to one iterative walk.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReadContext {
        /**
         * Queried file.
         */
        @NotNull private final FileKey file;
        /**
         * Parsed document.
         */
        @NotNull private final XiniDocument document;
        /**
         * Model names of the document.
         */
        @NotNull private final DocumentNames names;
        /**
         * Load options.
         */
        @NotNull private final XiniLoadOptions options;
        /**
         * Protective modifiers contributed across the load.
         */
        @NotNull private final LoadProtection protection;
        /**
         * Active collector.
         */
        @NotNull private final Diagnostics diagnostics;
        /**
         * Walk budget.
         */
        @NotNull private final Budget budget;
        /**
         * Cooperative cancellation token.
         */
        @NotNull private final Cancellation cancellation;
        /**
         * Whether computed sites retain source text.
         */
        private final boolean scriptText;
        /**
         * Whether computed sites execute as scripts.
         */
        private final boolean scriptsRun;
        /**
         * Whether messages mask what a {@code secret} key holds.
         *
         * @since 0.2.0
         */
        private final boolean masksSecrets;
        /**
         * Mutable declarations in document order.
         */
        @NotNull private final List<Declaration> declarations;
        /**
         * Mutable section declarations in document order.
         */
        @NotNull private final List<SectionDeclaration> sections;
        /**
         * Mutable first-seen path set.
         */
        @NotNull private final Set<XiniPath> paths;
        /**
         * Active declaration ordinals that stand in branch bodies.
         */
        @NotNull private final BitSet conditional;
        /**
         * Defined symbol references keyed by declaration ordinal.
         */
        @NotNull private final Map<Integer, SymbolReference> symbolReferences;
        /**
         * Rejected composites retained only for declaration-chain conformance.
         */
        @NotNull private final List<FileEntries.DeferredComposite> deferredComposites;
        /**
         * Next document-order ordinal assigned to an active declaration candidate.
         */
        private int nextDeclarationOrdinal;
        /**
         * Evaluated branch index used to classify active declarations.
         */
        @NotNull private final ActiveItems active;
        /**
         * Whether this context records conditional declaration bits.
         */
        private final boolean retainConditional;
        /**
         * Modifier inheritance scope built by the silent pre-scan.
         */
        @NotNull
        private ModifierScope scope;
        /**
         * First key declaration of each distinct path.
         */
        @NotNull private final Map<XiniPath, Declaration> firstDeclarations = new LinkedHashMap<>();
        /**
         * Distinct annotations, so that equal ones are kept once.
         *
         * @since 0.2.0
         */
        @NotNull private final Map<TypeRef, TypeRef> types = new HashMap<>();
        /**
         * First written header of each path.
         */
        @NotNull private final Map<XiniPath, SectionDeclaration> firstSections = new LinkedHashMap<>();
        /**
         * First key declaration of each sibling confusable class.
         */
        @NotNull private final Map<NameKey, Declaration> confusable = new LinkedHashMap<>();
        /**
         * Outcome of the walk so far.
         */
        @NotNull private FileEntries.WalkTermination termination;
        /**
         * Number of diagnostics emitted by this walk.
         */
        private int diagnosticCount;
        /**
         * Whether the diagnostic cap ended this walk.
         */
        private boolean diagnosticLimitReached;
        /**
         * Minor version of the language that the file uses.
         *
         * @since 0.2.0
         */
        private final int minor;
        /**
         * Meanings of names in annotations, asked only when an annotation needs them.
         *
         * @since 0.2.0
         */
        @NotNull private final Supplier<AnnotationNames> annotationNames;
        /**
         * Tells for a module and a normalized name whether a file that this one sees exports the type.
         *
         * @since 0.2.0
         */
        @NotNull private final BiPredicate<String, String> exportedTypes;

        /**
         * Stores one confined walk state.
         *
         * @param file file key
         * @param document parsed document
         * @param names model names of the document
         * @param options options
         * @param protection protective modifiers contributed across the load
         * @param diagnostics collector
         * @param budget budget
         * @param cancellation cooperative token
         * @param scriptText whether computed sites retain source
         * @param scriptsRun whether computed sites execute as scripts
         * @param masksSecrets whether messages mask what a {@code secret} key holds
         * @param declarations output declaration list
         * @param sections output section list
         * @param paths path set
         * @param conditional mutable conditional-declaration bits
         * @param symbolReferences mutable symbol references by declaration ordinal
         * @param deferredComposites rejected composites retained for declaration-chain conformance
         * @param active evaluated active-item index
         * @param retainConditional whether to record active conditional bits
         * @param termination initial walk outcome
         * @param minor minor version of the language that the file uses
         * @param annotationNames meanings of names in annotations
         * @param exportedTypes tells for a module and a normalized name whether a visible file exports the type
         * @throws NullPointerException if {@code termination} is {@code null}
         */
        private ReadContext(@NotNull final FileKey file, @NotNull final XiniDocument document,
                            @NotNull final DocumentNames names,
                            @NotNull final XiniLoadOptions options, @NotNull final LoadProtection protection,
                            @NotNull final Diagnostics diagnostics, @NotNull final Budget budget,
                            @NotNull final Cancellation cancellation,
                            final boolean scriptText, final boolean scriptsRun, final boolean masksSecrets,
                            @NotNull final List<Declaration> declarations,
                            @NotNull final List<SectionDeclaration> sections, @NotNull final Set<XiniPath> paths,
                            @NotNull final BitSet conditional,
                            @NotNull final Map<Integer, SymbolReference> symbolReferences,
                            @NotNull final List<FileEntries.DeferredComposite> deferredComposites,
                            @NotNull final ActiveItems active, final boolean retainConditional,
                            @NotNull final FileEntries.WalkTermination termination, final int minor,
                            @NotNull final Supplier<AnnotationNames> annotationNames,
                            @NotNull final BiPredicate<String, String> exportedTypes) {
            this.file = file;
            this.document = document;
            this.names = names;
            this.options = options;
            this.protection = protection;
            this.diagnostics = diagnostics;
            this.budget = budget;
            this.cancellation = cancellation;
            this.scriptText = scriptText;
            this.scriptsRun = scriptsRun;
            this.masksSecrets = masksSecrets;
            this.declarations = declarations;
            this.sections = sections;
            this.paths = paths;
            this.conditional = conditional;
            this.symbolReferences = symbolReferences;
            this.deferredComposites = deferredComposites;
            this.active = active;
            this.retainConditional = retainConditional;
            this.scope = ModifierScope.builder().build();
            this.termination = Objects.requireNonNull(termination, "termination");
            this.minor = minor;
            this.annotationNames = annotationNames;
            this.exportedTypes = exportedTypes;
        }

        /**
         * Reads an XINI annotation while keeping its reports inside the walk cap.
         *
         * @param entry entry carrying the optional annotation
         * @return retained type reading, empty at INI level or after the report cap
         */
        @NotNull
        private TypeAnnotations.Reading readType(@NotNull final EntryView entry) {
            if (this.document.level() == XiniLevel.INI || entry.type() == null) {
                return new TypeAnnotations.Reading(null, null, 0);
            }
            if (this.diagnosticCount >= MAX_DIAGNOSTICS) {
                this.reserveDiagnostic();
                return new TypeAnnotations.Reading(null, null, 0);
            }
            final TypeAnnotations.Reading reading = TypeAnnotations.read(entry, this.minor, this.annotationNames,
                    this.exportedTypes, this.diagnostics, this.document.unit().name());
            this.diagnosticCount += reading.reported();
            final TypeRef type = reading.typeRef();
            if (type == null) {
                return reading;
            }
            final TypeRef known = this.types.putIfAbsent(type, type);
            return known == null ? reading
                    : new TypeAnnotations.Reading(reading.typeSpan(), known, reading.reported());
        }

        /**
         * Emits model-decoded modifier argument problems within the walk cap.
         *
         * @param reading modifier reading carrying zero or more problems
         */
        private void reportModifierProblems(@NotNull final ModifierReader.Reading reading) {
            for (final ModifierReader.Problem problem : reading.problems()) {
                if (!this.reserveDiagnostic()) {
                    return;
                }
                ModifierReports.malformedArgument(this.diagnostics, problem);
            }
        }

        /**
         * Emits inference findings within the entry-walk diagnostic cap.
         *
         * @param inferred inferred value and positioned findings
         * @param secretKey key span for a secret entry, or {@code null}
         * @param valueStart start of the value position for masked malformed-input offsets
         */
        private void reportValueFindings(@NotNull final InferredValue inferred, @Nullable final Span secretKey,
                                         final int valueStart) {
            if (this.diagnosticCount >= MAX_DIAGNOSTICS) {
                this.reserveDiagnostic();
                return;
            }
            final int remaining = MAX_DIAGNOSTICS - this.diagnosticCount;
            this.diagnosticCount += ValueReports.emit(this.diagnostics, this.document.unit().id(),
                    this.document.text(), inferred, secretKey, valueStart, remaining);
        }

        /**
         * Reports one path-reading problem under its assigned XINI code.
         *
         * @param reading failed path reading
         * @throws IllegalStateException if the reading has no reportable model problem
         */
        private void reportPathProblem(@NotNull final PathReader.Reading reading) {
            if (reading.outcome() == PathReader.Outcome.REPORTED || !this.reserveDiagnostic()) {
                return;
            }
            final Span source = Objects.requireNonNull(reading.span(), "span");
            final Span problem = reading.problemStart() < 0 ? source
                    : Span.of(source.unit(), reading.problemStart(), reading.problemEnd());
            switch (reading.outcome()) {
                case UNKNOWN_ESCAPE -> ModelReports.unknownEscape(this.diagnostics, problem);
                case MALFORMED_UTF16 -> ModelReports.malformedUtf16(
                        this.diagnostics, problem, 2L * reading.problemStart());
                case INVALID_NAME_CHARACTER -> ModelReports.invalidNameCharacter(this.diagnostics, problem,
                        this.document.text().codePointAt(reading.problemStart()));
                case EMPTY_SEGMENT -> ModelReports.emptySegment(this.diagnostics, problem);
                case TOO_DEEP -> ModelReports.limit(this.diagnostics, problem, this.document.unit().name(),
                        this.options.syntaxLimits().maxPathDepth(), "path segments",
                        "raise the limit with `SyntaxLimits.withMaxPathDepth(int)`");
                case PATH, ROOT, REPORTED -> throw new IllegalStateException(
                        "a successful or reported path has no model problem");
            }
        }

        /**
         * Reports non-NFC decoded names retained by a successful path reading.
         *
         * @param reading successful path reading
         */
        private void reportNonNfc(@NotNull final PathReader.Reading reading) {
            for (final SyntaxToken token : reading.notNormalized()) {
                if (!this.lintEnabled(XiniPathCodes.NON_NFC_NAME, token.span()) || !this.reserveDiagnostic()) {
                    continue;
                }
                final String decoded = this.document.level() == XiniLevel.XINI
                        ? Objects.requireNonNull(PathSegment.tryDecode(token.text()), "decoded segment") : token.text();
                ModelReports.nonNfcName(this.diagnostics, token.span(), decoded);
            }
        }

        /**
         * Reports one reopened section if policy enables the lint.
         *
         * @param first first header
         * @param later later header
         */
        private void reportSectionReopened(@NotNull final SectionDeclaration first,
                                           @NotNull final SectionDeclaration later) {
            if (this.lintEnabled(XiniPathCodes.SECTION_REOPENED, later.pathSpan()) && this.reserveDiagnostic()) {
                ModelReports.sectionReopened(this.diagnostics, first, later);
            }
        }

        /**
         * Records and reports a confusable sibling spelling for a newly seen path.
         *
         * @param later newly seen declaration
         */
        private void reportConfusable(@NotNull final Declaration later) {
            final XiniPath parent = Objects.requireNonNull(later.path().parent(), "parent");
            final NameKey key = new NameKey(parent, PathSegment.of(later.path().last()).confusableKey());
            final Declaration first = this.confusable.putIfAbsent(key, later);
            if (first != null && !first.path().equals(later.path())
                    && this.lintEnabled(XiniPathCodes.CONFUSABLE_KEYS, later.keySpan())
                    && this.reserveDiagnostic()) {
                ModelReports.confusableKeys(this.diagnostics, first, later);
            }
        }

        /**
         * Reports each distinct key path that is also a section.
         */
        private void reportValuesThatAreSections() {
            if (!this.lintApplies(XiniPathCodes.VALUE_AND_SECTION)
                    || !this.diagnostics.isEnabled(XiniPathCodes.VALUE_AND_SECTION, null)) {
                return;
            }
            this.cancellation.checkCancelled();
            final SectionIndex.Builder builder = SectionIndex.builder(this.paths.size(), this.sections.size());
            for (final XiniPath path : this.paths) {
                final Declaration first = Objects.requireNonNull(this.firstDeclarations.get(path), "first declaration");
                builder.key(path, Integer.toUnsignedLong(first.keySpan().start()), first.ordinal());
            }
            for (final SectionDeclaration section : this.sections) {
                builder.header(section.path(), Integer.toUnsignedLong(section.pathSpan().start()), section.ordinal());
            }
            final SectionIndex index = builder.build();
            this.cancellation.checkCancelled();
            int reference = 0;
            for (final XiniPath path : this.paths) {
                if ((reference & 1_023) == 0) {
                    this.cancellation.checkCancelled();
                }
                final Declaration declaration = Objects.requireNonNull(
                        this.firstDeclarations.get(path), "first declaration");
                if (index.isSection(path)
                        && this.lintEnabled(XiniPathCodes.VALUE_AND_SECTION, declaration.keySpan())
                        && this.reserveDiagnostic()) {
                    final long witness = index.witness(path);
                    if ((witness & SectionIndex.HEADER_BIT) != 0) {
                        final SectionDeclaration section = this.sections.get((int) (witness
                                & SectionIndex.REFERENCE_MASK));
                        ModelReports.valueAndSection(this.diagnostics, declaration, section.pathSpan(),
                                "the section is opened here");
                    } else {
                        final Declaration below = this.declarations.get((int) witness);
                        ModelReports.valueAndSection(this.diagnostics, declaration, below.keySpan(),
                                "a key below it is defined here");
                    }
                }
                reference++;
            }
        }

        /**
         * Reports whether one path lint applies at the current language level.
         *
         * @param code configurable path lint
         * @return whether XINI defaults or an explicit INI policy select it
         */
        private boolean lintApplies(@NotNull final XiniPathCodes code) {
            if (this.document.level() == XiniLevel.XINI) {
                return true;
            }
            return this.diagnostics.policy().configuredLevel(code.id()) != null
                    || this.diagnostics.policy().configuredLevel(
                    Objects.requireNonNull(code.lint(), "lint").name()) != null;
        }

        /**
         * Reports whether a lint applies and survives policy and source suppression.
         *
         * @param code configurable path lint
         * @param span primary source span
         * @return whether an occurrence would be emitted
         */
        private boolean lintEnabled(@NotNull final XiniPathCodes code, @NotNull final Span span) {
            return this.lintApplies(code) && this.diagnostics.isEnabled(code, span);
        }

        /**
         * Reserves one diagnostic slot or emits the single diagnostic-limit report.
         *
         * @return whether the caller may emit its diagnostic
         */
        private boolean reserveDiagnostic() {
            if (this.diagnosticCount < MAX_DIAGNOSTICS) {
                this.diagnosticCount++;
                return true;
            }
            if (!this.diagnosticLimitReached) {
                ModelReports.limit(this.diagnostics, null, this.document.unit().name(), MAX_DIAGNOSTICS,
                        "diagnostics", null);
                this.diagnosticCount++;
                this.diagnosticLimitReached = true;
            }
            return false;
        }

        /**
         * Reports a configured limit unless this walk has reached its diagnostic bound.
         *
         * @param span optional refused source span
         * @param maximum configured maximum
         * @param unit count unit
         * @param help actionable guidance
         */
        private void reportLimit(@Nullable final Span span, final long maximum, @NotNull final String unit,
                                 @NotNull final String help) {
            if (this.reserveDiagnostic()) {
                ModelReports.limit(this.diagnostics, span, this.document.unit().name(), maximum, unit, help);
            }
        }

        /**
         * Reports malformed UTF-16 unless this walk has reached its diagnostic bound.
         *
         * @param span malformed token span
         * @param byteOffset byte offset of the malformed unit
         */
        private void reportMalformedUtf16(@NotNull final Span span, final long byteOffset) {
            if (this.reserveDiagnostic()) {
                ModelReports.malformedUtf16(this.diagnostics, span, byteOffset);
            }
        }
    }

    /**
     * Keys the first confusable spelling by normalized parent and folded final name.
     *
     * @param parent normalized parent path
     * @param folded lower-case final name without hyphens or underscores
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NameKey(@NotNull XiniPath parent, @NotNull String folded) {
    }

    /**
     * Carries a parsed value with its token span.
     *
     * @param value parsed value, or {@code null} for no delimiter
     * @param span value token span, or {@code null}
     * @param reference symbol reference represented by the value, or {@code null}
     * @param deferredComposite whether a rejected composite needs declared-type conformance
     * @param findingsTruncated whether first-pass findings were truncated
     * @param elementMismatchReported whether first-pass reporting emitted a mismatch
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ValueResult(@Nullable XiniValue value, @Nullable Span span,
                               @Nullable SymbolReference reference, boolean deferredComposite,
                               boolean findingsTruncated, boolean elementMismatchReported) {
    }
}
