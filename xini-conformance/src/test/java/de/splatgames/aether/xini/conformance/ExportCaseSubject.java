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

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.read.XiniEntry;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniExportException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.function.UnaryOperator;

/**
 * Exports a loaded case as JSON and as flattened XINI with the options of its manifest.
 *
 * <p>Kinds {@code json} and {@code flat} hold the exported text, or one line {@code refused <code>} per diagnostic when
 * the export is refused. The manifest member {@code export} maps one to one to the {@code with} methods of
 * {@link XiniExport}; {@code indent} applies to JSON only and {@code origins} to flattened XINI only.
 *
 * <p>The check requires that the flattened XINI of the case, written with secrets revealed and computed keys omitted,
 * loads to the same values, types and kept modifiers, that every JSON text parses, and - for a case holding the secret
 * marker - that no masked export shows it while a revealing one does, and that its masked flattened XINI does not
 * load, with one {@code XINI1033} per placeholder. Unless the case omits computed keys or writes
 * their source, the flattened XINI with computed keys evaluated reloads every computed key as its evaluated value.
 * A host may set the script ceiling and nothing else.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExportCaseSubject implements CaseSubject {

    /**
     * Shared stateless subject.
     */
    @NotNull
    private static final ExportCaseSubject INSTANCE = new ExportCaseSubject();

    /**
     * Modifiers that flattened XINI keeps; the others describe the files and do not survive flattening.
     */
    @NotNull
    private static final Set<XiniModifier> KEPT = Set.of(XiniModifier.READ_ONLY, XiniModifier.VOLATILE,
            XiniModifier.SECRET, XiniModifier.REQUIRED, XiniModifier.DEPRECATED);

    /**
     * Name of the reloaded flattened file.
     */
    @NotNull
    private static final String FLAT_NAME = "flat.xini";

    /**
     * A key line whose value is the placeholder of a masked key, with or without an origin comment.
     */
    @NotNull
    private static final Pattern PLACEHOLDER_LINE = Pattern.compile(".* = <redacted>( # .*)?");

    /**
     * Prevents subjects other than the shared instance.
     */
    private ExportCaseSubject() {
    }

    /**
     * Returns the shared export subject.
     *
     * @return stateless subject
     */
    @NotNull
    static ExportCaseSubject create() {
        return INSTANCE;
    }

    /**
     * Exports the case in one format.
     *
     * <p>Besides the two export formats a case may expect {@code tree}, one line per top-level entry of
     * {@link XiniSnapshot#toTree(XiniExport.Computed)} under the manifest's {@code computed} option, and
     * {@code values}, one line per listed key with the {@code toString()} of its {@link XiniSnapshot#getValue(String)}.
     * A refused view is {@code refused <code>} lines; a refused value is {@code <key> refused <code>}.
     *
     * @param subject case and parsed manifest
     * @param kind {@code json}, {@code flat}, {@code tree} or {@code values}
     * @return the exported text, or the refusal lines
     * @throws AssertionError if the kind is not produced by export cases or the input does not load
     */
    @NotNull
    @Override
    public String snapshot(@NotNull final ConformanceCase subject, @NotNull final String kind) {
        return switch (kind) {
            case "json" -> export(config(subject), options(XiniExport.json(), subject.manifest().export()));
            case "flat" -> export(config(subject), options(XiniExport.flatXini(), subject.manifest().export()));
            case "tree" -> tree(config(subject), subject.manifest().export());
            case "values" -> values(config(subject));
            default -> throw new AssertionError(subject.name() + ": export cases do not produce kind '" + kind + "'");
        };
    }

    /**
     * Renders the tree view of a snapshot, one line per top-level entry.
     *
     * @param snapshot loaded snapshot
     * @param options the manifest's export options, of which only {@code computed} applies
     * @return the lines, or the refusal lines of the view
     */
    @NotNull
    private static String tree(@NotNull final XiniSnapshot snapshot, @NotNull final Map<String, String> options) {
        final String computed = options.get("computed");
        final XiniExport.Computed policy = computed == null ? XiniExport.Computed.EVALUATE
                : XiniExport.Computed.valueOf(computed.toUpperCase(Locale.ROOT));
        final Map<String, Object> tree;
        try {
            tree = snapshot.toTree(policy);
        } catch (final XiniException exception) {
            return refusals("", exception);
        }
        final StringBuilder text = new StringBuilder();
        for (final Map.Entry<String, Object> entry : tree.entrySet()) {
            text.append(entry.getKey()).append(" = ").append(entry.getValue()).append('\n');
        }
        return text.toString();
    }

    /**
     * Renders the display text of every listed value of a snapshot.
     *
     * @param snapshot loaded snapshot
     * @return one line per key
     */
    @NotNull
    private static String values(@NotNull final XiniSnapshot snapshot) {
        final StringBuilder text = new StringBuilder();
        for (final String key : snapshot.keys()) {
            try {
                final String shown = snapshot.getValue(key).toString();
                text.append(key).append(" = ").append(shown).append('\n');
            } catch (final XiniException exception) {
                text.append(refusals(key + " ", exception));
            }
        }
        return text.toString();
    }

    /**
     * Renders the codes of a refusal, one line per diagnostic.
     *
     * @param prefix text before each line
     * @param exception the refusal
     * @return the lines
     */
    @NotNull
    private static String refusals(@NotNull final String prefix, @NotNull final XiniException exception) {
        final StringBuilder text = new StringBuilder();
        for (final XiniDiagnostic diagnostic : exception.diagnostics()) {
            text.append(prefix).append("refused ").append(diagnostic.code()).append('\n');
        }
        return text.toString();
    }

    /**
     * Accepts a host, whose script ceiling the load applies; any other host member fails the case.
     *
     * @return {@code true}
     */
    @Override
    public boolean acceptsHost() {
        return true;
    }

    /**
     * Reports whether the case loads with an error.
     *
     * @param subject case and parsed manifest
     * @return error presence
     */
    @Override
    public boolean hasErrors(@NotNull final ConformanceCase subject) {
        return load(subject).hasErrors();
    }

    /**
     * Requires the reload of the flattened text, parseable JSON and the secret rules.
     *
     * @param subject case and parsed manifest
     * @throws AssertionError if one of the rules is broken
     */
    @Override
    public void check(@NotNull final ConformanceCase subject) {
        if (subject.manifest().expectErrors()) {
            return;
        }
        final XiniSnapshot snapshot = config(subject);
        if (!"source".equals(subject.manifest().export().get("computed"))) {
            final String json = export(snapshot, options(XiniExport.json(), subject.manifest().export()));
            if (!json.startsWith("refused ")) {
                Json.parse(json);
            }
        }
        final String flat = export(snapshot, reloadable(subject.manifest().export()));
        assertReloads(subject, flat);
        final String computedOption = subject.manifest().export().get("computed");
        if (!"source".equals(computedOption) && !"omit".equals(computedOption)) {
            final String evaluated = export(snapshot, options(XiniExport.flatXini(), subject.manifest().export())
                    .withSecrets(XiniExport.Secrets.REVEAL));
            if (!evaluated.startsWith("refused ") && scriptsRun(subject)) {
                final int compared = assertEvaluatedReloads(subject.name(), snapshot, evaluated);
                if (compared < 1 && holdsComputedKey(subject)) {
                    throw new AssertionError(subject.name() + ": no positive control - the input holds a computed "
                            + "key and none was compared");
                }
            }
        }
        if (holdsMarker(subject)) {
            for (final XiniExport.Secrets secrets : List.of(XiniExport.Secrets.REDACT, XiniExport.Secrets.OMIT)) {
                for (final XiniExport format : List.of(XiniExport.json(), XiniExport.flatXini())) {
                    for (final XiniExport.Computed computed
                            : List.of(XiniExport.Computed.OMIT, XiniExport.Computed.EVALUATE)) {
                        final String text = export(snapshot, format.withSecrets(secrets).withComputed(computed));
                        if (SecretViews.containsWindow(text, SecretViews.MARKER)) {
                            throw new AssertionError(subject.name() + ": the secret marker leaked into "
                                    + format.format() + " under " + secrets + " with computed keys " + computed);
                        }
                    }
                }
            }
            if (!flat.contains(SecretViews.MARKER)) {
                throw new AssertionError(subject.name() + ": no positive control - the revealing export lacks the "
                        + "marker");
            }
            assertRedactedRefused(subject.name(), export(snapshot, XiniExport.flatXini()
                    .withComputed(XiniExport.Computed.OMIT)));
            assertRedactedRefused(subject.name() + " with origins", export(snapshot, XiniExport.flatXini()
                    .withComputed(XiniExport.Computed.OMIT).withOrigins(true)));
        }
    }

    /**
     * Requires that a flattened export with masked keys does not load, with one {@code XINI1033} on each placeholder
     * line and no other error.
     *
     * @param name case name
     * @param masked flattened XINI written with secrets redacted
     * @throws AssertionError if the text holds no placeholder, its load reports another error, or the lines of the
     *                        code differ from the lines of the placeholders
     */
    private static void assertRedactedRefused(@NotNull final String name, @NotNull final String masked) {
        final List<String> lines = masked.lines().toList();
        final Set<Integer> placeholders = new TreeSet<>();
        for (int index = 0; index < lines.size(); index++) {
            if (PLACEHOLDER_LINE.matcher(lines.get(index)).matches()) {
                placeholders.add(index + 1);
            }
        }
        if (placeholders.isEmpty()) {
            throw new AssertionError(name + ": no positive control - the masked export holds no placeholder");
        }
        final UnchangedSave.Loaded loaded = UnchangedSave.load(
                Map.of(FLAT_NAME, masked.getBytes(StandardCharsets.UTF_8)), FLAT_NAME, UnaryOperator.identity());
        final List<Integer> refused = new ArrayList<>();
        for (final Diagnostic diagnostic : loaded.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, loaded.key(),
                Accumulator.DIAGNOSTICS)) {
            final boolean redacted = "XINI1033".equals(diagnostic.code().id());
            if (!redacted && diagnostic.severity().isError()) {
                throw new AssertionError(name + ": the load of the masked export reports "
                        + diagnostic.code().id() + " besides the placeholders");
            }
            if (redacted) {
                refused.add(lineOf(masked, diagnostic.anchorSpan().start()));
            }
        }
        refused.sort(null);
        if (!refused.equals(List.copyOf(placeholders))) {
            throw new AssertionError(name + ": the masked export holds placeholders on lines " + placeholders
                    + ", but its load reports XINI1033 on lines " + refused);
        }
    }

    /**
     * Returns the 1-based line of an offset.
     *
     * @param text   the text
     * @param offset the offset into the text
     * @return the line that holds the offset
     */
    private static int lineOf(@NotNull final String text, final int offset) {
        int line = 1;
        for (int index = 0; index < offset && index < text.length(); index++) {
            if (text.charAt(index) == '\n') {
                line++;
            }
        }
        return line;
    }

    /**
     * Builds the flattened export that is reloaded: the case's own options, with secrets revealed and computed keys
     * omitted so that the reload compares like with like.
     *
     * @param options export options of the manifest
     * @return flattened XINI options
     */
    @NotNull
    static XiniExport reloadable(@NotNull final Map<String, String> options) {
        return options(XiniExport.flatXini(), options).withSecrets(XiniExport.Secrets.REVEAL)
                .withComputed(XiniExport.Computed.OMIT);
    }

    /**
     * Applies the manifest export options to a base format.
     *
     * @param base {@link XiniExport#json()} or {@link XiniExport#flatXini()}
     * @param options options by name in canonical spelling
     * @return configured options
     */
    @NotNull
    static XiniExport options(@NotNull final XiniExport base, @NotNull final Map<String, String> options) {
        XiniExport result = base;
        for (final Map.Entry<String, String> option : options.entrySet()) {
            final String value = option.getValue().toUpperCase(Locale.ROOT);
            result = switch (option.getKey()) {
                case "secrets" -> result.withSecrets(XiniExport.Secrets.valueOf(value));
                case "computed" -> result.withComputed(XiniExport.Computed.valueOf(value));
                case "order" -> result.withOrder(XiniExport.Order.valueOf(value));
                case "volatile" -> result.withVolatileValues(XiniExport.VolatileValues.valueOf(value));
                case "indent" -> base.format() == XiniExport.Format.JSON
                        ? result.withIndent(Integer.parseInt(value)) : result;
                case "origins" -> base.format() == XiniExport.Format.FLAT_XINI
                        ? result.withOrigins(Boolean.parseBoolean(option.getValue())) : result;
                default -> throw new IllegalArgumentException("unknown export option " + option.getKey());
            };
        }
        return result;
    }

    /**
     * Exports a snapshot, turning a refusal into one line per diagnostic code.
     *
     * @param snapshot snapshot to export
     * @param options export options
     * @return the text, or {@code refused <code>} lines
     */
    @NotNull
    static String export(@NotNull final XiniSnapshot snapshot, @NotNull final XiniExport options) {
        try {
            return snapshot.export(options);
        } catch (final XiniExportException exception) {
            final StringBuilder text = new StringBuilder();
            for (final XiniDiagnostic diagnostic : exception.diagnostics()) {
                text.append("refused ").append(diagnostic.code()).append('\n');
            }
            return text.toString();
        }
    }

    /**
     * Requires that the flattened text loads to the values, types and kept modifiers of the case.
     *
     * <p>Computed keys are left out of the comparison: the flattened text omits them. Secrets are compared revealed.
     *
     * @param subject case and parsed manifest
     * @param flat flattened XINI written with the case's export options, secrets revealed and computed keys omitted
     * @throws AssertionError if a path, type, value or kept modifier differs
     */
    private static void assertReloads(@NotNull final ConformanceCase subject, @NotNull final String flat) {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        for (final String file : subject.files()) {
            files.put(file, subject.bytes(file));
        }
        assertReloads(subject.name(), files, subject.manifest().root(), flat);
    }

    /**
     * Requires that a flattened text loads to the values, types and kept modifiers of the given files.
     *
     * @param name case name for the message
     * @param files case files by name
     * @param root root file name
     * @param flat flattened XINI text
     * @throws AssertionError if a path, type, value or kept modifier differs
     */
    static void assertReloads(@NotNull final String name,
                              @NotNull final Map<String, byte[]> files,
                              @NotNull final String root,
                              @NotNull final String flat) {
        final Map<String, ResolvedEntry> before = byPath(snapshot(files, root));
        final Map<String, ResolvedEntry> after = byPath(snapshot(
                Map.of(FLAT_NAME, flat.getBytes(StandardCharsets.UTF_8)), FLAT_NAME));
        if (!before.keySet().equals(after.keySet())) {
            throw new AssertionError(name + ": the flattened text has the keys " + after.keySet()
                    + " instead of " + before.keySet());
        }
        for (final Map.Entry<String, ResolvedEntry> item : before.entrySet()) {
            final ResolvedEntry left = item.getValue();
            final ResolvedEntry right = Objects.requireNonNull(after.get(item.getKey()));
            final XiniValue leftValue = unwrap(left.value());
            final XiniValue rightValue = unwrap(right.value());
            final boolean same = leftValue == null ? rightValue == null
                    : rightValue != null && leftValue.type().equals(rightValue.type())
                    && Objects.equals(leftValue.toJava(), rightValue.toJava());
            if (!same || !left.modifiers().retain(KEPT).asSet().equals(right.modifiers().retain(KEPT).asSet())
                    || !Objects.equals(left.modifiers().deprecation(), right.modifiers().deprecation())) {
                throw new AssertionError(name + ": key " + item.getKey()
                        + " does not reload from the flattened text to the same value, type and modifiers");
            }
        }
    }

    /**
     * Loads files through the model pipeline and returns the resolved snapshot.
     *
     * @param files names mapped to exact bytes
     * @param root root name
     * @return resolved snapshot
     */
    @NotNull
    private static XiniResolvedSnapshot snapshot(@NotNull final Map<String, byte[]> files, @NotNull final String root) {
        final UnchangedSave.Loaded loaded = UnchangedSave.load(files, root, UnaryOperator.identity());
        return loaded.evaluator().get(XiniModelQueries.SNAPSHOT, loaded.key());
    }

    /**
     * Indexes the non-computed entries of a snapshot by their dotted path.
     *
     * @param snapshot resolved snapshot
     * @return entries in snapshot order
     */
    @NotNull
    private static Map<String, ResolvedEntry> byPath(@NotNull final XiniResolvedSnapshot snapshot) {
        final Map<String, ResolvedEntry> result = new LinkedHashMap<>();
        for (final ResolvedEntry entry : snapshot.entries()) {
            if (!(unwrap(entry.value()) instanceof XiniValue.Script)) {
                result.put(entry.path().toString(), entry);
            }
        }
        return result;
    }

    /**
     * Reveals a secret value; every other value is returned as is.
     *
     * @param value value or {@code null}
     * @return the revealed value, or {@code null}
     */
    @Nullable
    private static XiniValue unwrap(@Nullable final XiniValue value) {
        return SecretPayloads.unmask(value);
    }

    /**
     * Reports whether the script ceiling of the case's host lets scripts run.
     *
     * @param subject case and parsed manifest
     * @return {@code false} when the ceiling denies scripts or allows only their text
     */
    private static boolean scriptsRun(@NotNull final ConformanceCase subject) {
        final CaseHost host = subject.manifest().host();
        return host.equals(CaseHost.NONE) || ceiling(subject.name(), host) == ScriptMode.ALLOW;
    }

    /**
     * Reports whether a case file writes a computed key.
     *
     * @param subject case and parsed manifest
     * @return presence of a script value in a file
     */
    private static boolean holdsComputedKey(@NotNull final ConformanceCase subject) {
        for (final String file : subject.files()) {
            if (new String(subject.bytes(file), StandardCharsets.UTF_8).contains("${")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a case file holds the secret marker.
     *
     * @param subject case and parsed manifest
     * @return marker presence
     */
    private static boolean holdsMarker(@NotNull final ConformanceCase subject) {
        for (final String file : subject.files()) {
            if (new String(subject.bytes(file), StandardCharsets.UTF_8).contains(SecretViews.MARKER)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Loads the case and returns its snapshot.
     *
     * @param subject case and parsed manifest
     * @return snapshot of the loaded configuration
     * @throws AssertionError if the case does not load
     */
    @NotNull
    private static XiniSnapshot config(@NotNull final ConformanceCase subject) {
        final XiniLoadResult result = load(subject);
        if (result.hasErrors()) {
            throw new AssertionError(subject.name() + ": an export case loads without an error, got "
                    + result.codes());
        }
        return result.config().snapshot();
    }

    /**
     * Loads the case through the facade from memory files under its profile and the script ceiling of its host.
     *
     * @param subject case and parsed manifest
     * @return load result
     * @throws AssertionError if the host sets anything but a plain script ceiling
     */
    @NotNull
    private static XiniLoadResult load(@NotNull final ConformanceCase subject) {
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        for (final String file : subject.files()) {
            files.putBytes(file, subject.bytes(file));
        }
        final XiniLoader.Builder base = Xini.loader().profile(subject.manifest().profile());
        final CaseHost host = subject.manifest().host();
        final XiniLoader.Builder loader = host.equals(CaseHost.NONE) ? base
                : base.scripts(ceiling(subject.name(), host));
        return loader.build().tryLoad(XiniSource.memory(files, subject.manifest().root()));
    }

    /**
     * Returns the script ceiling of a host that sets nothing else.
     *
     * @param name case name for messages
     * @param host host of the case
     * @return the ceiling every file of the case is granted
     * @throws AssertionError if the host sets a member other than a plain {@code ceiling}
     */
    @NotNull
    private static ScriptMode ceiling(@NotNull final String name, @NotNull final CaseHost host) {
        final ScriptMode ceiling = host.ceiling().fallback();
        final CaseHost plain = new CaseHost(ScriptCeiling.of(ceiling), CaseHost.NONE.markerRequired(),
                CaseHost.NONE.forcedLevel(), CaseHost.NONE.iniSectionSeparator(), CaseHost.NONE.symbols(),
                CaseHost.NONE.overridable(), CaseHost.NONE.platform(), CaseHost.NONE.grants());
        if (!host.equals(plain)) {
            throw new AssertionError(name + ": an export case's host sets only 'ceiling'");
        }
        return ceiling;
    }

    /**
     * Requires that every computed key of a snapshot reloads from a flattened text as the plain value it evaluates to.
     *
     * <p>A secret computed key is skipped, because the facade shows it masked only.
     *
     * @param name case name for messages
     * @param snapshot loaded snapshot whose scripts run
     * @param flat flattened XINI written with computed keys evaluated and secrets revealed
     * @return the number of computed keys compared
     * @throws AssertionError if a computed key is missing from the reloaded text, is still a script there, or differs
     *                        in type or value
     */
    static int assertEvaluatedReloads(@NotNull final String name, @NotNull final XiniSnapshot snapshot,
                                      @NotNull final String flat) {
        final Map<String, ResolvedEntry> after = new LinkedHashMap<>();
        for (final ResolvedEntry entry : snapshot(Map.of(FLAT_NAME, flat.getBytes(StandardCharsets.UTF_8)), FLAT_NAME)
                .entries()) {
            after.put(entry.path().toString(), entry);
        }
        int compared = 0;
        for (final XiniEntry entry : snapshot.entries()) {
            if (!entry.isComputed() || entry.value() instanceof XiniValue.Secret) {
                continue;
            }
            final ResolvedEntry reloaded = after.get(entry.path().toString());
            final XiniValue value = reloaded == null ? null : reloaded.value();
            if (value == null || value instanceof XiniValue.Script || !value.type().equals(entry.value().type())
                    || !Objects.equals(value.toJava(), entry.value().toJava())) {
                throw new AssertionError(name + ": computed key " + entry.path()
                        + " does not reload from the flattened text as its evaluated value");
            }
            compared++;
        }
        return compared;
    }
}
