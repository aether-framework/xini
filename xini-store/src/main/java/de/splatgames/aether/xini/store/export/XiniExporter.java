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

package de.splatgames.aether.xini.store.export;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.entry.ScriptReference;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.SecretValues;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.internal.Bounded;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Exports a resolved configuration as JSON or as flattened XINI.
 *
 * <p>The exporter is a pure function of one snapshot, one value supplier and one {@link XiniExport}. It reads the
 * snapshot, applies every policy once - secrets, computed keys, volatile values, order - and hands the prepared
 * {@link ExportDocument} to an {@link ExportSink}. It never changes a file, never runs a script and performs no
 * I/O. Evaluated values of computed keys and in-memory values of volatile keys come from the {@link ExportValues}
 * the caller passes.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=exportJson :
 * final ExportResult result = XiniExporter.export(
 *         snapshot, ExportValues.NONE, XiniExport.json().withIndent(0), Cancellation.NONE);
 * return result.text();
 * }
 * <!-- @formatter:on -->
 *
 * <p>Flattened XINI can also name where each key comes from:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=exportFlat :
 * final ExportResult result = XiniExporter.export(
 *         snapshot, ExportValues.NONE, XiniExport.flatXini().withOrigins(true), Cancellation.NONE);
 * return result.text();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A snapshot that is not loaded, was truncated by a limit, or holds a XINI-level key without a value is
 *       refused with {@code XINI4104}; nothing is written. A key of an INI-level file without an equals sign is
 *       written with the empty string, the value every reader of the facade gets for it.</li>
 *   <li>A key whose effective modifiers contain {@code secret} - its own, or inherited from its section - is masked
 *       according to {@link XiniExport#secrets()} before any value is looked at. A masked key is never evaluated and
 *       raises no computed-key error. Only {@link XiniExport.Secrets#REVEAL} releases the value.</li>
 *   <li>Under {@link XiniExport.Computed#SOURCE} the scripts of a file under script mode {@code text} are not
 *       analysed. Once the snapshot holds a {@code secret} key, or {@link ExportValues#writesSecret()} says that the
 *       load declares anything secret, each of them is masked the same way, because it may read a secret.</li>
 *   <li>Under {@link XiniExport.Computed#EVALUATE} every computed key that is not masked needs script mode
 *       {@code allow} in its file, else one {@code XINI4100} lists up to 16 keys; the supplier must return a data
 *       value for it, else {@code XINI4101} names the key. Under {@link XiniExport.Computed#SOURCE} a file under
 *       script mode {@code deny} raises {@code XINI4102} per key, and a key whose script names a script item
 *       ({@code fn}, {@code const}, {@code struct}, {@code enum}) raises {@code XINI4106}, because the flattened file
 *       does not carry the item and could not be loaded again; a key that names only built-in functions, host
 *       functions and other keys is written. All problems of the keys are reported together,
 *       in the order of the keys, and none of them leaves partial output.</li>
 *   <li>A symbol reference such as {@code ${HOST}} is data in every mode and is written as its constant.</li>
 *   <li>A value that the format cannot write is refused with {@code XINI4103}; an export that would exceed
 *       {@link XiniExport#maxLength()} is refused with {@code XINI4105} before the text is built.</li>
 *   <li>Output is deterministic: the same snapshot, supplier answers and options yield the same text.</li>
 * </ul>
 *
 * <p>Malformed or unsupported data never throws: the result carries diagnostics. Only a {@code null} argument, and an
 * exception thrown by the caller's own {@link ExportValues} or {@link Cancellation}, leave the method with an
 * exception.
 *
 * <h2>Thread safety and cost</h2>
 * The class has no state; concurrent calls are independent. The work is linear in the number of keys and in the size
 * of their values, apart from the sort of {@link XiniExport.Order#SORTED}. Cancellation is polled at least every 1,024
 * keys and values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniExport
 * @see ExportSink
 */
@ApiStatus.Experimental
public final class XiniExporter {

    /**
     * Number of keys between cancellation checks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * The modifiers a flattened file can carry.
     */
    private static final Set<XiniModifier> KEPT = Set.of(XiniModifier.READ_ONLY, XiniModifier.VOLATILE,
            XiniModifier.SECRET, XiniModifier.DEPRECATED, XiniModifier.REQUIRED);

    /**
     * The shared mask content.
     */
    @NotNull
    private static final ExportContent.Redacted REDACTED = new ExportContent.Redacted();

    /**
     * Prevents construction of the stateless namespace.
     */
    private XiniExporter() {
        throw new AssertionError("no instances");
    }

    /**
     * Exports a snapshot with the sink of the format in the options.
     *
     * @param snapshot the resolved configuration
     * @param values the supplier of volatile and evaluated values
     * @param options the options; {@link XiniExport#format()} selects {@link ExportSink#json()} or
     *         {@link ExportSink#flatXini()}
     * @param cancellation the cancellation token
     * @return the exported text, or the diagnostics that refused the export
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @see #export(XiniResolvedSnapshot, ExportValues, XiniExport, ExportSink, Cancellation)
     */
    @NotNull
    public static ExportResult export(@NotNull final XiniResolvedSnapshot snapshot, @NotNull final ExportValues values,
                                      @NotNull final XiniExport options, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(options, "options");
        final ExportSink sink = options.format() == XiniExport.Format.JSON ? ExportSink.json() : ExportSink.flatXini();
        return export(snapshot, values, options, sink, cancellation);
    }

    /**
     * Exports a snapshot through a given sink.
     *
     * <p>The options govern which keys and values the document holds; the sink decides the layout. A host sink
     * receives the same document as the library sinks.
     *
     * @param snapshot the resolved configuration
     * @param values the supplier of volatile and evaluated values
     * @param options the options
     * @param sink the sink that lays the document out
     * @param cancellation the cancellation token
     * @return the exported text, or the diagnostics that refused the export
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static ExportResult export(@NotNull final XiniResolvedSnapshot snapshot, @NotNull final ExportValues values,
                                      @NotNull final XiniExport options, @NotNull final ExportSink sink,
                                      @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(values, "values");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final Diagnostic incomplete = incomplete(snapshot, cancellation);
        if (incomplete != null) {
            return ExportResult.refused(List.of(incomplete));
        }
        final List<ResolvedEntry> ordered = new ArrayList<>(snapshot.entries());
        if (options.order() == XiniExport.Order.SORTED) {
            ordered.sort(Comparator.comparing(ResolvedEntry::path));
        }
        final List<ExportEntry> entries = new ArrayList<>(ordered.size());
        final List<XiniPath> notEvaluable = new ArrayList<>();
        final List<Diagnostic> perKey = new ArrayList<>();
        final List<SourceNeeds> sources = new ArrayList<>();
        final boolean secretsWritten = options.computed() == XiniExport.Computed.SOURCE && (values.writesSecret()
                || ordered.stream().anyMatch(entry -> entry.isSecret() || entry.value() instanceof XiniValue.Secret));
        int steps = 0;
        for (final ResolvedEntry entry : ordered) {
            steps++;
            if (steps % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final ExportEntry prepared = prepare(entry, values, options, secretsWritten, notEvaluable,
                    perKey, sources);
            if (prepared != null) {
                entries.add(prepared);
            }
        }
        if (!notEvaluable.isEmpty() || !perKey.isEmpty()) {
            final List<Diagnostic> diagnostics = new ArrayList<>(perKey.size() + 1);
            if (!notEvaluable.isEmpty()) {
                diagnostics.add(ExportReports.computedNotEvaluable(notEvaluable));
            }
            diagnostics.addAll(perKey);
            return ExportResult.refused(diagnostics);
        }
        final List<XiniPath> headers = new ArrayList<>(snapshot.sectionDeclarations().size());
        for (final SectionDeclaration declaration : snapshot.sectionDeclarations()) {
            headers.add(declaration.path());
        }
        final List<XiniType> scriptTypes = new ArrayList<>();
        for (final SourceNeeds needs : sources) {
            for (final ScriptReference reference : needs.references()) {
                if (reference instanceof final ScriptReference.Quantity quantity) {
                    scriptTypes.add(quantity.type());
                }
            }
        }
        final ExportDocument document = ExportDocument.create(options, entries, headers, scriptTypes, cancellation);
        final List<Diagnostic> refusals = refusals(sources, entries, document);
        if (!refusals.isEmpty()) {
            return ExportResult.refused(refusals);
        }
        return sink.write(document, cancellation);
    }

    /**
     * Checks that the snapshot can be exported at all.
     *
     * @param snapshot the snapshot
     * @param cancellation the cancellation token
     * @return the {@code XINI4104} diagnostic, or {@code null} when the snapshot is complete
     */
    @Nullable
    private static Diagnostic incomplete(@NotNull final XiniResolvedSnapshot snapshot,
                                         @NotNull final Cancellation cancellation) {
        if (!snapshot.isLoaded()) {
            return ExportReports.incomplete("not loaded");
        }
        if (snapshot.isTruncated()) {
            return ExportReports.incomplete("truncated by a limit");
        }
        int steps = 0;
        for (final ResolvedEntry entry : snapshot.entries()) {
            steps++;
            if (steps % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            if (entry.value() == null && entry.origin().file().level() != XiniLevel.INI) {
                return ExportReports.incomplete("`" + Bounded.path(entry.path().toString()) + "` has no value");
            }
        }
        return null;
    }

    /**
     * Applies the policies to one key.
     *
     * <p>Masking is decided first, from the entry, so that no secret value is looked at, evaluated or spelled for a
     * key that is redacted or omitted. A script that would be written as source although it may read a secret counts
     * as secret.
     *
     * @param entry the key
     * @param values the value supplier
     * @param options the options
     * @param secretsWritten whether sources are written and the load declares something secret
     * @param notEvaluable collects the paths of computed keys that cannot be evaluated
     * @param perKey collects the per-key diagnostics
     * @param sources collects what the keys written as source need
     * @return the prepared entry, or {@code null} when the key is not written or a problem was collected
     */
    @Nullable
    private static ExportEntry prepare(@NotNull final ResolvedEntry entry, @NotNull final ExportValues values,
                                       @NotNull final XiniExport options, final boolean secretsWritten,
                                       @NotNull final List<XiniPath> notEvaluable,
                                       @NotNull final List<Diagnostic> perKey,
                                       @NotNull final List<SourceNeeds> sources) {
        final XiniValue stored = entry.value();
        final XiniValue raw = stored != null ? stored : XiniValue.of("");
        final XiniValue payload = unwrap(raw);
        final boolean secret = entry.isSecret() || raw instanceof XiniValue.Secret
                || secretsWritten && payload instanceof XiniValue.Script
                && entry.origin().file().scriptMode() == ScriptMode.TEXT;
        final ModifierSet modifiers = entry.modifiers().retain(KEPT);
        if (secret && options.secrets() != XiniExport.Secrets.REVEAL) {
            if (options.secrets() == XiniExport.Secrets.OMIT) {
                return null;
            }
            final XiniType masked = entry.declaredType();
            return new ExportEntry(entry.path(), REDACTED, masked != null && spellable(masked) ? masked : null,
                    modifiers, entry.origin());
        }
        final XiniType declared = entry.declaredType();
        if (payload instanceof final XiniValue.Script script) {
            return prepareComputed(entry, script, declared, modifiers, values, options, notEvaluable, perKey,
                    sources);
        }
        XiniValue value = payload;
        if (options.volatileValues() == XiniExport.VolatileValues.CURRENT
                && modifiers.contains(XiniModifier.VOLATILE)) {
            final XiniValue current = values.current(entry);
            if (current != null) {
                final XiniValue unwrapped = unwrap(current);
                if (!(unwrapped instanceof XiniValue.Script)) {
                    value = unwrapped;
                }
            }
        }
        return new ExportEntry(entry.path(), new ExportContent.Value(value),
                declared != null ? declared : value.type(), modifiers, entry.origin());
    }

    /**
     * Tells whether a flattened file can name a type on its own.
     *
     * <p>A built-in type, a quantity type, which the flattened file declares, and lists, maps and optionals of them
     * can be named. A type declared by a script, such as a {@code struct} or an {@code enum}, cannot: a masked key of
     * such a type is written without a type, so that the file is refused only for its placeholder.
     *
     * @param type the declared type
     * @return whether every part of the type can be written in the flattened file
     * @since 0.2.0
     */
    private static boolean spellable(@NotNull final XiniType type) {
        XiniType current = type;
        while (true) {
            final XiniType inner = current.nonOptional();
            final XiniValueKind kind = inner.kind();
            if (kind != XiniValueKind.LIST && kind != XiniValueKind.MAP) {
                return kind == XiniValueKind.QUANTITY || inner.equals(XiniType.builtIn(inner.name()));
            }
            final XiniType next = kind == XiniValueKind.LIST ? inner.elementType() : inner.valueType();
            if (next == null) {
                return false;
            }
            current = next;
        }
    }

    /**
     * Applies the computed-key policy to one key that is not masked.
     *
     * @param entry the key
     * @param script the script value
     * @param declared the declared type, or {@code null}
     * @param modifiers the modifiers to keep
     * @param values the value supplier
     * @param options the options
     * @param notEvaluable collects the paths of computed keys that cannot be evaluated
     * @param perKey collects the per-key diagnostics
     * @param sources collects what the keys written as source need
     * @return the prepared entry, or {@code null} when the key is not written or a problem was collected
     * @throws IllegalStateException if the computed-key policy is unknown
     */
    @Nullable
    private static ExportEntry prepareComputed(@NotNull final ResolvedEntry entry,
                                               @NotNull final XiniValue.Script script,
                                               @Nullable final XiniType declared, @NotNull final ModifierSet modifiers,
                                               @NotNull final ExportValues values, @NotNull final XiniExport options,
                                               @NotNull final List<XiniPath> notEvaluable,
                                               @NotNull final List<Diagnostic> perKey,
                                               @NotNull final List<SourceNeeds> sources) {
        final ScriptMode mode = entry.origin().file().scriptMode();
        switch (options.computed()) {
            case OMIT -> {
                return null;
            }
            case SOURCE -> {
                if (mode == ScriptMode.DENY) {
                    perKey.add(ExportReports.sourceUnavailable(entry.path(),
                            entry.winner().declaration().keySpan()));
                    return null;
                }
                final ExportEntry written = new ExportEntry(entry.path(),
                        new ExportContent.Source(script.script().source()), declared, modifiers, entry.origin());
                sources.add(new SourceNeeds(entry, written, List.copyOf(values.scriptReferences(entry))));
                return written;
            }
            case EVALUATE -> {
                if (mode != ScriptMode.ALLOW) {
                    notEvaluable.add(entry.path());
                    return null;
                }
                final XiniValue result = values.evaluate(entry);
                final XiniValue evaluated = result == null ? null : unwrap(result);
                if (evaluated == null || evaluated instanceof XiniValue.Script) {
                    perKey.add(ExportReports.computedValueMissing(entry.path(),
                            entry.winner().declaration().keySpan()));
                    return null;
                }
                return new ExportEntry(entry.path(), new ExportContent.Value(evaluated),
                        declared != null ? declared : evaluated.type(), modifiers, entry.origin());
            }
        }
        throw new IllegalStateException("unknown computed policy");
    }

    /**
     * What one key that is written as source needs from the rest of the document.
     *
     * @param entry the key of the snapshot
     * @param written the entry as it is written
     * @param references what its script takes from files
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SourceNeeds(@NotNull ResolvedEntry entry, @NotNull ExportEntry written,
                               @NotNull List<ScriptReference> references) {
    }

    /**
     * Decides which keys written as source cannot be carried.
     *
     * <p>A key is carried when everything its script and its declared type take from files is supplied again by the
     * document: a key written in the same definition, a unit type written under its own name. Anything else refuses,
     * and so does a script that a file shows as text next to scripts that run, because the document has one script
     * mode and a text would start to run.
     *
     * @param sources the keys written as source with their references
     * @param entries the entries of the document
     * @param document the document
     * @return one diagnostic per refused key, in the order of the keys
     */
    @NotNull
    private static List<Diagnostic> refusals(@NotNull final List<SourceNeeds> sources,
                                             @NotNull final List<ExportEntry> entries,
                                             @NotNull final ExportDocument document) {
        final Set<XiniPath> kept = new java.util.HashSet<>();
        for (final ExportEntry written : entries) {
            if (!(written.content() instanceof ExportContent.Redacted)) {
                kept.add(written.path());
            }
        }
        final List<Diagnostic> refusals = new ArrayList<>();
        for (final SourceNeeds needs : sources) {
            final String reason = reason(needs, kept, document);
            if (reason != null) {
                final ResolvedEntry entry = needs.entry();
                refusals.add(ExportReports.itemNotCarried(entry.path(), entry.winner().declaration().keySpan(),
                        entry.isSecret() ? null : reason));
            }
        }
        return refusals;
    }

    /**
     * Finds the first reason why a key written as source cannot be carried.
     *
     * @param needs the key
     * @param kept the paths of the keys the document writes with a value or a script
     * @param document the document
     * @return the reason, or {@code null} when the key can be carried
     */
    @Nullable
    private static String reason(@NotNull final SourceNeeds needs, @NotNull final Set<XiniPath> kept,
                                 @NotNull final ExportDocument document) {
        final XiniType declared = needs.written().type();
        if (declared != null && declared.nonOptional().kind() == XiniValueKind.QUANTITY
                && !document.quantityName(declared).equals(declared.nonOptional().name())) {
            return "its type " + declared.nonOptional().name() + " is written under another name";
        }
        if (document.runsScript()
                && needs.entry().origin().file().scriptMode() != ScriptMode.ALLOW) {
            return "its file shows scripts as text, while the document runs the scripts of other keys";
        }
        for (final ScriptReference reference : needs.references()) {
            switch (reference) {
                case final ScriptReference.Key key -> {
                    if (!kept.contains(key.path())) {
                        return reference.describe() + ", which the export does not write";
                    }
                }
                case final ScriptReference.Quantity quantity -> {
                    if (!document.quantityName(quantity.type()).equals(quantity.type().nonOptional().name())) {
                        return reference.describe() + ", which is written under another name";
                    }
                }
                case final ScriptReference.Unit unit -> {
                    int declaring = 0;
                    for (final XiniType type : document.quantityTypes()) {
                        if (type.findUnit(unit.name()) != null) {
                            declaring++;
                        }
                    }
                    if (declaring > 1) {
                        return unit.describe() + ", which more than one unit type of the written file declares";
                    }
                }
                case final ScriptReference.Minor minor -> {
                    if (minor.minor() != document.versionMinor()) {
                        return minor.describe() + ", while the written header tells " + document.versionMinor();
                    }
                }
                case final ScriptReference.Item item -> {
                    return item.describe() + ", which a flattened export does not carry";
                }
                case final ScriptReference.BuiltInType builtIn -> {
                    if (document.declares(builtIn.name())) {
                        return reference.describe() + ", while the written file declares a unit type of that name";
                    }
                }
                case final ScriptReference.Unsupported unsupported -> {
                    return unsupported.describe();
                }
            }
        }
        return null;
    }

    /**
     * Removes a secret carrier.
     *
     * @param value the value
     * @return the revealed payload of a secret carrier, else the value itself
     */
    @NotNull
    private static XiniValue unwrap(@NotNull final XiniValue value) {
        return SecretValues.unmask(value);
    }
}
