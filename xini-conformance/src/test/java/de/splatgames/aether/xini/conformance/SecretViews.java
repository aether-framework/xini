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

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.exception.XiniAccessException;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.read.XiniEntry;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.read.XiniRender;
import de.splatgames.aether.xini.read.XiniResult;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.audit.XiniAudit;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Inventories current facade views and searches each masked view for secret fragments.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SecretViews {

    /**
     * Fixed marker used by the committed secret corpus.
     */
    static final String MARKER = "QZJVWKQZJVWK";

    /**
     * Alphabet reserved to generated secret markers.
     */
    static final String ALPHABET = "QZJVWK";

    /**
     * Minimum fragment length treated as a disclosure.
     */
    static final int WINDOW = 4;

    /**
     * Maximum depth followed through section and throwable graphs.
     */
    static final int MAX_DEPTH = 8;

    /**
     * Selects ANSI control-sequence introducer escapes through their final byte.
     */
    private static final Pattern SGR = Pattern.compile("\u001B\\[[0-9;?]*[ -/]*[@-~]");

    /**
     * Selects operating-system command escapes terminated by BEL or string terminator.
     */
    private static final Pattern OSC = Pattern.compile("\u001B\\][^\u0007\u001B]*(?:\u0007|\u001B\\\\)");

    /**
     * Prevents construction of the view inventory.
     *
     * @throws AssertionError always
     */
    private SecretViews() {
        throw new AssertionError("no instances");
    }

    /**
     * Removes terminal control sequences before disclosure matching.
     *
     * @param rendered rendered text
     * @return text without complete SGR and OSC sequences
     * @throws NullPointerException if {@code rendered} is {@code null}
     */
    @NotNull
    static String strip(@NotNull final String rendered) {
        Objects.requireNonNull(rendered, "rendered");
        return SGR.matcher(OSC.matcher(rendered).replaceAll("")).replaceAll("");
    }

    /**
     * Builds every overlapping disclosure window of a marker.
     *
     * @param marker marker text
     * @return immutable windows in source order
     * @throws NullPointerException if {@code marker} is {@code null}
     * @throws IllegalArgumentException if {@code marker} is shorter than four UTF-16 units
     */
    @NotNull
    @Unmodifiable
    static List<String> windows(@NotNull final String marker) {
        Objects.requireNonNull(marker, "marker");
        if (marker.length() < WINDOW) {
            throw new IllegalArgumentException("marker must contain at least " + WINDOW + " characters");
        }
        final List<String> result = new ArrayList<>(marker.length() - WINDOW + 1);
        for (int start = 0; start <= marker.length() - WINDOW; start++) {
            result.add(marker.substring(start, start + WINDOW));
        }
        return List.copyOf(result);
    }

    /**
     * Reports whether terminal-normalized text contains any disclosure window.
     *
     * @param text candidate text
     * @param marker secret marker
     * @return whether a four-character marker fragment occurs
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code marker} is shorter than four UTF-16 units
     */
    static boolean containsWindow(@NotNull final String text, @NotNull final String marker) {
        final String plain = strip(Objects.requireNonNull(text, "text"));
        for (final String window : windows(Objects.requireNonNull(marker, "marker"))) {
            if (plain.contains(window)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Searches every current result, diagnostic, exception and successful configuration view.
     *
     * @param marker secret marker
     * @param result non-throwing load result
     * @return immutable descriptions of leaking views in inventory order
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if a caught facade exception cannot be serialized and read back
     */
    @NotNull
    @Unmodifiable
    static List<String> leaks(@NotNull final String marker, @NotNull final XiniLoadResult result) {
        Objects.requireNonNull(marker, "marker");
        Objects.requireNonNull(result, "result");
        final List<String> leaks = new ArrayList<>();
        inspectResult(marker, "result", result, true, leaks);
        return List.copyOf(leaks);
    }

    /**
     * Searches the throwing load route and source summary.
     *
     * @param marker secret marker
     * @param source facade source descriptor
     * @return immutable descriptions of leaking views in inventory order
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if a caught facade exception cannot be serialized and read back
     */
    @NotNull
    @Unmodifiable
    static List<String> leaksOfLoad(@NotNull final String marker, @NotNull final XiniSource source) {
        Objects.requireNonNull(marker, "marker");
        Objects.requireNonNull(source, "source");
        final List<String> leaks = new ArrayList<>();
        add(leaks, marker, "source.toString", source);
        try {
            inspectConfig(marker, "load.config", Xini.load(source), leaks);
        } catch (final XiniException exception) {
            leaks.addAll(leaksOfException(marker, "load.exception", exception));
        }
        return List.copyOf(leaks);
    }

    /**
     * Searches every view of an audit: its rendering, its summary, every row with each of its components, and every
     * diagnostic.
     *
     * <p>Components are read through the record accessors, so a row component added later is searched without a
     * change here.
     *
     * @param marker secret marker
     * @param audit audit to inspect
     * @return immutable descriptions of leaking views in inventory order
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if a row component cannot be read
     */
    @NotNull
    @Unmodifiable
    static List<String> leaksOfAudit(@NotNull final String marker, @NotNull final XiniAudit audit) {
        Objects.requireNonNull(marker, "marker");
        Objects.requireNonNull(audit, "audit");
        final List<String> leaks = new ArrayList<>();
        add(leaks, marker, "audit.render", audit.render());
        add(leaks, marker, "audit.toString", audit);
        add(leaks, marker, "audit.files", audit.files());
        add(leaks, marker, "audit.capabilities", audit.capabilities());
        add(leaks, marker, "audit.secrets", audit.secrets());
        inspectRows(marker, "audit.includes", audit.includes(), leaks);
        inspectRows(marker, "audit.scripts", audit.scripts(), leaks);
        inspectRows(marker, "audit.hostFunctions", audit.hostFunctions(), leaks);
        inspectRows(marker, "audit.symbols", audit.symbols(), leaks);
        inspectRows(marker, "audit.symbolReferences", audit.symbolReferences(), leaks);
        inspectRows(marker, "audit.overrides", audit.overrides(), leaks);
        inspectDiagnostics(marker, "audit.diagnostics", audit.diagnostics(), leaks);
        return List.copyOf(leaks);
    }

    /**
     * Searches each audit row through its text form and through every component it has.
     *
     * @param marker secret marker
     * @param path route prefix
     * @param rows audit rows, each a record
     * @param leaks mutable leak sink
     * @throws AssertionError if a row is no record or a component cannot be read
     */
    private static void inspectRows(@NotNull final String marker,
                                    @NotNull final String path,
                                    @NotNull final List<? extends Record> rows,
                                    @NotNull final List<String> leaks) {
        add(leaks, marker, path, rows);
        for (int index = 0; index < rows.size(); index++) {
            final Record row = rows.get(index);
            final String item = path + '[' + index + ']';
            add(leaks, marker, item + ".toString", row);
            for (final RecordComponent component : row.getClass().getRecordComponents()) {
                try {
                    add(leaks, marker, item + '.' + component.getName(), component.getAccessor().invoke(row));
                } catch (final ReflectiveOperationException exception) {
                    throw new AssertionError(item + ": component " + component.getName() + " cannot be read",
                            exception);
                }
            }
        }
    }

    /**
     * Searches scalar, rendered, throwable-chain and serialized exception views.
     *
     * @param marker secret marker
     * @param view route by which the exception was reached
     * @param thrown caught throwable
     * @return immutable descriptions of leaking views in inventory order
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if a facade exception cannot be serialized and read back
     */
    @NotNull
    @Unmodifiable
    static List<String> leaksOfException(@NotNull final String marker,
                                         @NotNull final String view,
                                         @NotNull final Throwable thrown) {
        Objects.requireNonNull(marker, "marker");
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(thrown, "thrown");
        final List<String> leaks = new ArrayList<>();
        inspectThrowable(marker, view, thrown, true, leaks);
        return List.copyOf(leaks);
    }

    /**
     * Reports whether a typed string getter reveals the complete marker for at least one key.
     *
     * @param marker secret marker
     * @param config loaded configuration
     * @return whether one typed getter returns the marker unchanged
     * @throws NullPointerException if an argument is {@code null}
     */
    static boolean revealed(@NotNull final String marker, @NotNull final XiniConfig config) {
        Objects.requireNonNull(marker, "marker");
        Objects.requireNonNull(config, "config");
        for (final String key : config.keys()) {
            try {
                if (config.getString(key).contains(marker)) {
                    return true;
                }
            } catch (final XiniException ignored) {
                // A denied or differently typed key cannot provide this positive control.
            }
        }
        return false;
    }

    /**
     * Searches one load-result projection, optionally including its throwing accessor.
     *
     * @param marker secret marker
     * @param path route prefix
     * @param result result to inspect
     * @param throwingAccess whether to invoke {@code configOrThrow}
     * @param leaks mutable leak sink
     */
    private static void inspectResult(@NotNull final String marker,
                                      @NotNull final String path,
                                      @NotNull final XiniLoadResult result,
                                      final boolean throwingAccess,
                                      @NotNull final List<String> leaks) {
        add(leaks, marker, path + ".render", result.render());
        add(leaks, marker, path + ".render(plain)", result.render(XiniRender.plain()));
        add(leaks, marker, path + ".render(terminal)", result.render(XiniRender.terminal()));
        add(leaks, marker, path + ".render(max=1)",
                result.render(XiniRender.plain().withMaxDiagnostics(1)));
        add(leaks, marker, path + ".toString", result);
        add(leaks, marker, path + ".codes", result.codes());
        inspectDiagnostics(marker, path + ".diagnostics", result.diagnostics(), leaks);
        if (!result.hasErrors()) {
            inspectConfig(marker, path + ".config", result.config(), leaks);
        } else if (throwingAccess) {
            try {
                result.configOrThrow();
                throw new AssertionError(path + ".configOrThrow returned for a failed result");
            } catch (final XiniLoadException exception) {
                leaks.addAll(leaksOfException(marker, path + ".configOrThrow", exception));
            }
        }
    }

    /**
     * Searches diagnostics through all scalar and rendering views.
     *
     * @param marker secret marker
     * @param path route prefix
     * @param diagnostics diagnostics to inspect
     * @param leaks mutable leak sink
     */
    private static void inspectDiagnostics(@NotNull final String marker,
                                           @NotNull final String path,
                                           @NotNull final List<XiniDiagnostic> diagnostics,
                                           @NotNull final List<String> leaks) {
        add(leaks, marker, path, diagnostics);
        for (int index = 0; index < diagnostics.size(); index++) {
            final XiniDiagnostic diagnostic = diagnostics.get(index);
            final String item = path + '[' + index + ']';
            add(leaks, marker, item + ".code", diagnostic.code());
            add(leaks, marker, item + ".severity", diagnostic.severity());
            add(leaks, marker, item + ".message", diagnostic.message());
            add(leaks, marker, item + ".file", diagnostic.file());
            add(leaks, marker, item + ".render", diagnostic.render());
            add(leaks, marker, item + ".toString", diagnostic);
        }
    }

    /**
     * Searches successful configuration, snapshot, file, section, entry and typed-failure views.
     *
     * @param marker secret marker
     * @param path route prefix
     * @param config loaded configuration
     * @param leaks mutable leak sink
     */
    private static void inspectConfig(@NotNull final String marker,
                                      @NotNull final String path,
                                      @NotNull final XiniConfig config,
                                      @NotNull final List<String> leaks) {
        add(leaks, marker, path + ".toString", config);
        final XiniSnapshot snapshot = config.snapshot();
        add(leaks, marker, path + ".snapshot.toString", snapshot);
        add(leaks, marker, path + ".snapshot.renderWarnings", snapshot.renderWarnings());
        inspectDiagnostics(marker, path + ".snapshot.warnings", snapshot.warnings(), leaks);
        final List<XiniFile> files = snapshot.files();
        add(leaks, marker, path + ".snapshot.files", files);
        for (int index = 0; index < files.size(); index++) {
            final XiniFile file = files.get(index);
            final String item = path + ".snapshot.files[" + index + ']';
            add(leaks, marker, item + ".toString", file);
            add(leaks, marker, item + ".name", file.name());
            add(leaks, marker, item + ".path", file.path());
            add(leaks, marker, item + ".module", file.module());
            add(leaks, marker, item + ".contentHash", file.contentHash());
        }
        inspectSections(marker, path, config, leaks);
        inspectSections(marker, path + ".snapshot", snapshot, leaks);
        inspectTypedReads(marker, path, config, leaks);
        inspectExports(marker, path + ".snapshot.export", snapshot, leaks);
    }

    /**
     * Searches every masked export: both formats, both masking secret policies, computed keys evaluated and omitted.
     *
     * <p>A refused export is followed into its exception views, which must stay free of the marker as well.
     *
     * @param marker secret marker
     * @param path route prefix
     * @param snapshot snapshot to export
     * @param leaks mutable leak sink
     */
    private static void inspectExports(@NotNull final String marker,
                                       @NotNull final String path,
                                       @NotNull final XiniSnapshot snapshot,
                                       @NotNull final List<String> leaks) {
        for (final XiniExport format : List.of(XiniExport.json(), XiniExport.flatXini())) {
            for (final XiniExport.Secrets secrets : List.of(XiniExport.Secrets.REDACT, XiniExport.Secrets.OMIT)) {
                for (final XiniExport.Computed computed
                        : List.of(XiniExport.Computed.EVALUATE, XiniExport.Computed.OMIT)) {
                    final XiniExport options = format.withSecrets(secrets).withComputed(computed);
                    attempt(leaks, marker, path + '(' + format.format() + ',' + secrets + ',' + computed + ')',
                            () -> snapshot.export(options));
                }
            }
        }
    }

    /**
     * Walks section views iteratively to the inventory depth bound.
     *
     * @param marker secret marker
     * @param path route prefix
     * @param root root section
     * @param leaks mutable leak sink
     */
    private static void inspectSections(@NotNull final String marker,
                                        @NotNull final String path,
                                        @NotNull final XiniSection root,
                                        @NotNull final List<String> leaks) {
        final ArrayDeque<XiniSection> sections = new ArrayDeque<>();
        final ArrayDeque<String> paths = new ArrayDeque<>();
        final ArrayDeque<Integer> depths = new ArrayDeque<>();
        sections.add(root);
        paths.add(path);
        depths.add(0);
        while (!sections.isEmpty()) {
            final XiniSection section = sections.removeFirst();
            final String sectionPath = paths.removeFirst();
            final int depth = depths.removeFirst();
            inspectSection(marker, sectionPath, section, leaks);
            final List<? extends XiniSection> children = section.sections();
            add(leaks, marker, sectionPath + ".sections", children);
            if (depth >= MAX_DEPTH) {
                continue;
            }
            for (final XiniSection child : children) {
                sections.addLast(child);
                paths.addLast(sectionPath + ".section(" + child.path() + ')');
                depths.addLast(depth + 1);
            }
        }
    }

    /**
     * Searches scalar, collection and entry views of one section.
     *
     * @param marker secret marker
     * @param path route prefix
     * @param section section to inspect
     * @param leaks mutable leak sink
     */
    private static void inspectSection(@NotNull final String marker,
                                       @NotNull final String path,
                                       @NotNull final XiniSection section,
                                       @NotNull final List<String> leaks) {
        add(leaks, marker, path + ".toString", section);
        add(leaks, marker, path + ".name", section.name());
        add(leaks, marker, path + ".path", section.path());
        final List<String> keys = section.keys();
        final List<String> ownKeys = section.ownKeys();
        add(leaks, marker, path + ".keys", keys);
        add(leaks, marker, path + ".ownKeys", ownKeys);
        attempt(leaks, marker, path + ".toMap", section::toMap);
        attempt(leaks, marker, path + ".toTree", section::toTree);
        final List<XiniEntry> entries = section.entries();
        final List<XiniEntry> ownEntries = section.ownEntries();
        add(leaks, marker, path + ".entries", entries);
        add(leaks, marker, path + ".ownEntries", ownEntries);
        inspectEntries(marker, path + ".entries", entries, leaks);
        inspectEntries(marker, path + ".ownEntries", ownEntries, leaks);
        for (final String key : keys) {
            try {
                inspectEntry(marker, path + ".entry(" + key + ')', section.entry(key), leaks);
            } catch (final XiniException exception) {
                leaks.addAll(leaksOfException(marker, path + ".entry(" + key + ").exception", exception));
            }
            try {
                final XiniEntry entry = section.findEntry(key);
                if (entry != null) {
                    inspectEntry(marker, path + ".findEntry(" + key + ')', entry, leaks);
                }
            } catch (final XiniException exception) {
                leaks.addAll(leaksOfException(marker, path + ".findEntry(" + key + ").exception", exception));
            }
        }
    }

    /**
     * Searches an ordered list of immutable entry views.
     *
     * @param marker secret marker
     * @param path route prefix
     * @param entries entries to inspect
     * @param leaks mutable leak sink
     */
    private static void inspectEntries(@NotNull final String marker,
                                       @NotNull final String path,
                                       @NotNull final List<XiniEntry> entries,
                                       @NotNull final List<String> leaks) {
        for (int index = 0; index < entries.size(); index++) {
            inspectEntry(marker, path + '[' + index + ']', entries.get(index), leaks);
        }
    }

    /**
     * Searches one immutable entry and its masked value carrier.
     *
     * @param marker secret marker
     * @param path route prefix
     * @param entry entry to inspect
     * @param leaks mutable leak sink
     */
    private static void inspectEntry(@NotNull final String marker,
                                     @NotNull final String path,
                                     @NotNull final XiniEntry entry,
                                     @NotNull final List<String> leaks) {
        add(leaks, marker, path + ".toString", entry);
        add(leaks, marker, path + ".key", entry.key());
        add(leaks, marker, path + ".path", entry.path());
        add(leaks, marker, path + ".type", entry.type());
        add(leaks, marker, path + ".origin", entry.origin());
        add(leaks, marker, path + ".overridden", entry.overridden());
        try {
            inspectValue(marker, path + ".value", entry.value(), leaks);
        } catch (final XiniException exception) {
            leaks.addAll(leaksOfException(marker, path + ".value.exception", exception));
        }
    }

    /**
     * Searches every non-revealing method of an untyped value.
     *
     * @param marker secret marker
     * @param path route prefix
     * @param value value to inspect
     * @param leaks mutable leak sink
     */
    private static void inspectValue(@NotNull final String marker,
                                     @NotNull final String path,
                                     @NotNull final XiniValue value,
                                     @NotNull final List<String> leaks) {
        add(leaks, marker, path + ".toString", value);
        add(leaks, marker, path + ".text", value.text());
        add(leaks, marker, path + ".sourceText", value.sourceText());
        add(leaks, marker, path + ".toJava", value.toJava());
        add(leaks, marker, path + ".kind", value.kind());
        add(leaks, marker, path + ".type", value.type());
    }

    /**
     * Exercises untyped reads, failing typed accessors and captured-result views for every root key.
     *
     * @param marker secret marker
     * @param path route prefix
     * @param config root configuration
     * @param leaks mutable leak sink
     */
    private static void inspectTypedReads(@NotNull final String marker,
                                          @NotNull final String path,
                                          @NotNull final XiniConfig config,
                                          @NotNull final List<String> leaks) {
        for (final String key : config.keys()) {
            try {
                inspectValue(marker, path + ".getValue(" + key + ')', config.getValue(key), leaks);
            } catch (final XiniException exception) {
                leaks.addAll(leaksOfException(marker, path + ".getValue(" + key + ").exception", exception));
            }
            try {
                final XiniValue value = config.findValue(key);
                if (value != null) {
                    inspectValue(marker, path + ".findValue(" + key + ')', value, leaks);
                }
            } catch (final XiniException exception) {
                leaks.addAll(leaksOfException(marker, path + ".findValue(" + key + ").exception", exception));
            }
            try {
                inspectValue(marker, path + ".getValue(" + key + ",fallback)",
                        config.getValue(key, XiniValue.of("fallback")), leaks);
            } catch (final XiniException exception) {
                leaks.addAll(leaksOfException(marker,
                        path + ".getValue(" + key + ",fallback).exception", exception));
            }
            inspectStrictFailures(marker, path, config, key, leaks);
            inspectLenientFailures(marker, path, config, key, leaks);
            final XiniResult<Integer> result = config.tryGet(key, Integer.class);
            final String resultPath = path + ".tryGet(" + key + ",Integer)";
            add(leaks, marker, resultPath + ".toString", result);
            add(leaks, marker, resultPath + ".render", result.render());
            add(leaks, marker, resultPath + ".codes", result.codes());
            inspectDiagnostics(marker, resultPath + ".diagnostics", result.diagnostics(), leaks);
            if (result.hasErrors()) {
                try {
                    result.valueOrThrow();
                    throw new AssertionError(resultPath + ".valueOrThrow returned for a failed result");
                } catch (final XiniException exception) {
                    leaks.addAll(leaksOfException(marker, resultPath + ".valueOrThrow", exception));
                }
            }
        }
    }

    /**
     * Captures every strict accessor failure shape currently exposed by the facade.
     *
     * @param marker secret marker
     * @param path route prefix
     * @param config configuration to read
     * @param key relative key
     * @param leaks mutable leak sink
     */
    private static void inspectStrictFailures(@NotNull final String marker,
                                              @NotNull final String path,
                                              @NotNull final XiniConfig config,
                                              @NotNull final String key,
                                              @NotNull final List<String> leaks) {
        failure(leaks, marker, path + ".getBoolean(" + key + ')', () -> config.getBoolean(key));
        failure(leaks, marker, path + ".getInt(" + key + ')', () -> config.getInt(key));
        failure(leaks, marker, path + ".getLong(" + key + ')', () -> config.getLong(key));
        failure(leaks, marker, path + ".getFloat(" + key + ')', () -> config.getFloat(key));
        failure(leaks, marker, path + ".getDouble(" + key + ')', () -> config.getDouble(key));
        failure(leaks, marker, path + ".getBigInt(" + key + ')', () -> config.getBigInt(key));
        failure(leaks, marker, path + ".getDecimal(" + key + ')', () -> config.getDecimal(key));
        failure(leaks, marker, path + ".getDuration(" + key + ')', () -> config.getDuration(key));
        failure(leaks, marker, path + ".getSize(" + key + ')', () -> config.getSize(key));
        failure(leaks, marker, path + ".getDate(" + key + ')', () -> config.getDate(key));
        failure(leaks, marker, path + ".getTime(" + key + ')', () -> config.getTime(key));
        failure(leaks, marker, path + ".getDateTime(" + key + ')', () -> config.getDateTime(key));
        failure(leaks, marker, path + ".getOffsetDateTime(" + key + ')',
                () -> config.getOffsetDateTime(key));
        failure(leaks, marker, path + ".getEnum(" + key + ",Probe)",
                () -> config.getEnum(key, Probe.class));
        failure(leaks, marker, path + ".getList(" + key + ",Integer)",
                () -> config.getList(key, Integer.class));
        failure(leaks, marker, path + ".getMap(" + key + ",Integer)",
                () -> config.getMap(key, Integer.class));
        failure(leaks, marker, path + ".get(" + key + ",Integer)",
                () -> config.get(key, Integer.class));
    }

    /**
     * Captures the lenient accessor failure shapes assigned to the inventory.
     *
     * @param marker secret marker
     * @param path route prefix
     * @param config configuration to read
     * @param key relative key
     * @param leaks mutable leak sink
     */
    private static void inspectLenientFailures(@NotNull final String marker,
                                               @NotNull final String path,
                                               @NotNull final XiniConfig config,
                                               @NotNull final String key,
                                               @NotNull final List<String> leaks) {
        failure(leaks, marker, path + ".lenient.getBoolean(" + key + ')',
                () -> config.lenient().getBoolean(key));
        failure(leaks, marker, path + ".lenient.getInt(" + key + ')',
                () -> config.lenient().getInt(key));
        failure(leaks, marker, path + ".lenient.getEnum(" + key + ",Probe)",
                () -> config.lenient().getEnum(key, Probe.class));
        failure(leaks, marker, path + ".lenient.getList(" + key + ",Integer)",
                () -> config.lenient().getList(key, Integer.class));
    }

    /**
     * Records only the failure views of a typed accessor, leaving successful revealing values uninspected.
     *
     * @param leaks mutable leak sink
     * @param marker secret marker
     * @param path route prefix
     * @param action accessor invocation
     */
    private static void failure(@NotNull final List<String> leaks,
                                @NotNull final String marker,
                                @NotNull final String path,
                                @NotNull final Supplier<?> action) {
        try {
            final Object ignored = action.get();
        } catch (final XiniException exception) {
            leaks.addAll(leaksOfException(marker, path + ".exception", exception));
        }
    }

    /**
     * Searches an operation result and follows a facade exception without swallowing other failures.
     *
     * @param leaks mutable leak sink
     * @param marker secret marker
     * @param path route prefix
     * @param action operation producing a masked view
     */
    private static void attempt(@NotNull final List<String> leaks,
                                @NotNull final String marker,
                                @NotNull final String path,
                                @NotNull final Supplier<?> action) {
        try {
            add(leaks, marker, path, action.get());
        } catch (final XiniException exception) {
            leaks.addAll(leaksOfException(marker, path + ".exception", exception));
        }
    }

    /**
     * Searches a bounded throwable graph and optionally round-trips the root facade exception.
     *
     * @param marker secret marker
     * @param path route prefix
     * @param thrown root throwable
     * @param serialization whether the root is serialized
     * @param leaks mutable leak sink
     */
    private static void inspectThrowable(@NotNull final String marker,
                                         @NotNull final String path,
                                         @NotNull final Throwable thrown,
                                         final boolean serialization,
                                         @NotNull final List<String> leaks) {
        final StringWriter trace = new StringWriter();
        thrown.printStackTrace(new PrintWriter(trace));
        add(leaks, marker, path + ".printStackTrace", trace);

        final ArrayDeque<Throwable> throwables = new ArrayDeque<>();
        final ArrayDeque<String> paths = new ArrayDeque<>();
        final ArrayDeque<Integer> depths = new ArrayDeque<>();
        final IdentityHashMap<Throwable, Boolean> seen = new IdentityHashMap<>();
        throwables.add(thrown);
        paths.add(path);
        depths.add(0);
        while (!throwables.isEmpty()) {
            final Throwable current = throwables.removeFirst();
            final String currentPath = paths.removeFirst();
            final int depth = depths.removeFirst();
            if (seen.put(current, Boolean.TRUE) != null) {
                continue;
            }
            add(leaks, marker, currentPath + ".getMessage", current.getMessage());
            add(leaks, marker, currentPath + ".getLocalizedMessage", current.getLocalizedMessage());
            add(leaks, marker, currentPath + ".toString", current);
            if (current instanceof final XiniException exception) {
                inspectXiniException(marker, currentPath, exception, leaks);
            }
            if (depth >= MAX_DEPTH) {
                continue;
            }
            final Throwable cause = current.getCause();
            if (cause != null) {
                throwables.addLast(cause);
                paths.addLast(currentPath + ".cause");
                depths.addLast(depth + 1);
            }
            final Throwable[] suppressed = current.getSuppressed();
            for (int index = 0; index < suppressed.length; index++) {
                throwables.addLast(suppressed[index]);
                paths.addLast(currentPath + ".suppressed[" + index + ']');
                depths.addLast(depth + 1);
            }
        }
        if (serialization && thrown instanceof final XiniException exception) {
            final byte[] bytes = serialize(exception);
            add(leaks, marker, path + ".serialized", new String(bytes, StandardCharsets.ISO_8859_1));
            inspectThrowable(marker, path + ".deserialized", deserialize(bytes), false, leaks);
        }
    }

    /**
     * Searches properties specific to facade exceptions.
     *
     * @param marker secret marker
     * @param path route prefix
     * @param exception facade exception
     * @param leaks mutable leak sink
     */
    private static void inspectXiniException(@NotNull final String marker,
                                             @NotNull final String path,
                                             @NotNull final XiniException exception,
                                             @NotNull final List<String> leaks) {
        add(leaks, marker, path + ".summary", exception.summary());
        add(leaks, marker, path + ".code", exception.code());
        add(leaks, marker, path + ".render", exception.render());
        add(leaks, marker, path + ".render(terminal)", exception.render(XiniRender.terminal()));
        inspectDiagnostics(marker, path + ".diagnostics", exception.diagnostics(), leaks);
        if (exception instanceof final XiniLoadException load) {
            inspectResult(marker, path + ".result", load.result(), false, leaks);
        }
        if (exception instanceof final XiniAccessException access) {
            add(leaks, marker, path + ".path", access.path());
        }
        if (exception instanceof final XiniTypeException type) {
            add(leaks, marker, path + ".expected", type.expected());
            add(leaks, marker, path + ".found", type.found());
        }
        if (exception instanceof final XiniMissingKeyException missing) {
            add(leaks, marker, path + ".suggestion", missing.suggestion());
        }
    }

    /**
     * Serializes one caught facade exception to exact bytes.
     *
     * @param exception facade exception
     * @return serialized bytes
     * @throws AssertionError if serialization fails
     */
    @NotNull
    private static byte[] serialize(@NotNull final XiniException exception) {
        try {
            final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
                output.writeObject(exception);
            }
            return bytes.toByteArray();
        } catch (final IOException failure) {
            throw new AssertionError("facade exception is not serializable", failure);
        }
    }

    /**
     * Reads one serialized facade exception.
     *
     * @param bytes serialized bytes
     * @return deserialized facade exception
     * @throws AssertionError if deserialization fails or yields another type
     */
    @NotNull
    private static XiniException deserialize(@NotNull final byte[] bytes) {
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
            final Object restored = input.readObject();
            if (restored instanceof final XiniException exception) {
                return exception;
            }
            throw new AssertionError("serialized facade exception restored as " + restored.getClass().getName());
        } catch (final IOException | ClassNotFoundException failure) {
            throw new AssertionError("facade exception cannot be deserialized", failure);
        }
    }

    /**
     * Records one leaking textual projection with a bounded escaped excerpt.
     *
     * @param leaks mutable leak sink
     * @param marker secret marker
     * @param path route prefix
     * @param value projected value, or {@code null}
     */
    private static void add(@NotNull final List<String> leaks,
                            @NotNull final String marker,
                            @NotNull final String path,
                            @Nullable final Object value) {
        final String plain = strip(String.valueOf(value));
        if (containsWindow(plain, marker)) {
            leaks.add(path + ": " + excerpt(plain));
        }
    }

    /**
     * Bounds a leak excerpt before making physical line endings visible.
     *
     * @param text stripped leaking text
     * @return at most 120 source units with carriage returns and line feeds escaped
     */
    @NotNull
    private static String excerpt(@NotNull final String text) {
        int end = Math.min(120, text.length());
        if (end > 0 && end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end).replace("\r", "\\r").replace("\n", "\\n");
    }

    /**
     * Enum target used to force exact and lenient enum failures.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Probe {
        /**
         * First non-secret enum constant.
         */
        A,
        /**
         * Second non-secret enum constant.
         */
        B
    }
}
