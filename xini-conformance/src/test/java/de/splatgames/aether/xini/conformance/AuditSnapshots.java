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

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.audit.AuditedFile;
import de.splatgames.aether.xini.script.audit.AuditedInclude;
import de.splatgames.aether.xini.script.audit.AuditedOverride;
import de.splatgames.aether.xini.script.audit.AuditedScript;
import de.splatgames.aether.xini.script.audit.XiniAuditReport;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Produces the {@code audit} snapshot of a script-checked load: the rows of the audit query, names, flags and
 * positions only.
 *
 * <p>The snapshot reads {@link XiniScriptQueries#AUDIT} on the evaluator of the load, so it audits exactly the load
 * whose diagnostics and types the other kinds print, with the host grants of the case. It prints no value at all:
 * neither the value of a key nor the value of a symbol, not even one the audit shows, and no content hash. A symbol
 * row says whether the audit withholds its value ({@code masked=true}), which is the fact the masking rules are about.
 * No script text and no source line are part of any row.
 *
 * <p>Of the effects of a script row the snapshot prints {@code reads-secret}, {@code reads-dynamically},
 * {@code uses-host}, {@code volatile} and {@code writes-open}, each only when it is set.
 *
 * <p>The first line summarises the report; then come the files in load order with their capabilities, host functions,
 * symbols, symbol references, secret paths and script sites, then the include requests, the overrides and the secret
 * paths of the load, each in the order of the report. Text that comes from the files is quoted and escaped; a missing
 * component prints {@code -}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AuditSnapshots {

    /**
     * Snapshot kind of the audit rows.
     */
    static final String AUDIT = "audit";

    /**
     * Text printed for an absent component.
     */
    private static final String NONE = "-";

    /**
     * Prevents instantiation of the snapshot utility.
     */
    private AuditSnapshots() {
    }

    /**
     * Lists the audit rows of a load.
     *
     * @param load completed load
     * @return audit snapshot, one row per line
     * @throws NullPointerException if {@code load} is {@code null}
     */
    @NotNull
    static String audit(@NotNull final ScriptLoad load) {
        return render(report(load));
    }

    /**
     * Returns the audit report of a load.
     *
     * @param load completed load
     * @return the report of the audit query
     * @throws NullPointerException if {@code load} is {@code null}
     */
    @NotNull
    static XiniAuditReport report(@NotNull final ScriptLoad load) {
        Objects.requireNonNull(load, "load");
        return load.evaluator().get(XiniScriptQueries.AUDIT, load.key());
    }

    /**
     * Renders the rows of one report.
     *
     * @param report audit report
     * @return audit snapshot, one row per line
     * @throws NullPointerException if {@code report} is {@code null}
     */
    @NotNull
    static String render(@NotNull final XiniAuditReport report) {
        Objects.requireNonNull(report, "report");
        final StringBuilder text = new StringBuilder();
        text.append("audit complete=").append(report.isComplete()).append(" contains-scripts=")
                .append(report.containsScripts()).append('\n');
        for (final AuditedFile file : report.files()) {
            file(text, file);
        }
        for (final AuditedInclude include : report.includes()) {
            text.append("include ").append(include.includer()).append(' ')
                    .append(include.line()).append(':').append(include.column()).append(' ');
            quote(text, include.written()).append(" request=");
            quote(text, include.request()).append(" optional=").append(include.optional())
                    .append(" outcome=").append(word(include.outcome().name()))
                    .append(" target=").append(include.target() == null ? NONE : include.target().toString())
                    .append(" failure=").append(include.failure() == null ? NONE : word(include.failure().name()))
                    .append('\n');
        }
        for (final AuditedOverride override : report.overrides()) {
            quote(text.append("override "), override.path().toString())
                    .append(" overridden=").append(override.overridden()).append(':')
                    .append(override.overriddenLine())
                    .append(" overriding=").append(override.overriding()).append(' ')
                    .append(override.line()).append(':').append(override.column())
                    .append(" mode=").append(override.mode().keyword())
                    .append(" script=").append(override.script())
                    .append(" refused=").append(override.refused()).append('\n');
        }
        for (final XiniPath path : report.secrets()) {
            quote(text.append("secret "), path.toString()).append('\n');
        }
        return text.toString();
    }

    /**
     * Writes a file row and the rows nested in it.
     *
     * @param text snapshot so far
     * @param file file row
     */
    private static void file(@NotNull final StringBuilder text, @NotNull final AuditedFile file) {
        text.append("file ").append(file.resource()).append(" rank=").append(file.rank())
                .append(" level=").append(word(file.level().name()))
                .append(" module=").append(file.module() == null ? NONE : file.module().text())
                .append(" requested=").append(file.requested().keyword())
                .append(" written=").append(file.requestWritten())
                .append(" grant=").append(file.grant().keyword())
                .append(" effective=").append(file.effective().keyword())
                .append(" truncated=").append(file.truncated()).append('\n');
        for (final String capability : file.capabilities()) {
            quote(text.append("  capability "), capability).append('\n');
        }
        for (final AuditedFile.Extern extern : file.externs()) {
            quote(text.append("  extern "), extern.name()).append(' ')
                    .append(extern.line()).append(':').append(extern.column()).append(" signature=");
            quote(text, extern.declared().toString()).append(" volatile=").append(extern.isVolatile())
                    .append(" bound=").append(extern.bound()).append(" used=").append(extern.used()).append('\n');
        }
        for (final AuditedFile.Symbol symbol : file.symbols()) {
            quote(text.append("  symbol "), symbol.name())
                    .append(" origin=").append(symbol.origin() == null ? NONE : word(symbol.origin().name()))
                    .append(" defined=").append(symbol.defined())
                    .append(" masked=").append(symbol.masked())
                    .append(" condition=").append(symbol.condition())
                    .append(" reference=").append(symbol.reference())
                    .append(" script=").append(symbol.script()).append('\n');
        }
        for (final AuditedFile.SymbolReference reference : file.symbolReferences()) {
            quote(text.append("  symbol-reference "), reference.path().toString()).append(" symbol=");
            quote(text, reference.symbol()).append(' ')
                    .append(reference.line()).append(':').append(reference.column()).append('\n');
        }
        for (final XiniPath path : file.secrets()) {
            quote(text.append("  secret "), path.toString()).append('\n');
        }
        for (final AuditedScript script : file.scripts()) {
            script(text, script);
        }
    }

    /**
     * Writes a script row with the lists of what its body uses.
     *
     * @param text snapshot so far
     * @param script script row
     */
    private static void script(@NotNull final StringBuilder text, @NotNull final AuditedScript script) {
        text.append("  script ").append(word(script.kind().name())).append(' ')
                .append(script.line()).append(':').append(script.column());
        optional(text.append(" path="), script.path() == null ? null : script.path().toString());
        optional(text.append(" owner="), script.owner());
        optional(text.append(" name="), script.name());
        text.append(" mode=").append(script.mode().keyword()).append(" analysed=").append(script.analysed())
                .append(" secret=").append(script.secret());
        list(text.append(" host-functions="), script.hostFunctions());
        list(text.append(" capabilities="), script.capabilities());
        list(text.append(" writes="), script.writes().stream().map(XiniPath::toString).toList());
        list(text.append(" symbols="), script.symbols());
        final AuditedScript.Effects effects = script.effects();
        final List<String> flags = new ArrayList<>();
        if (effects.readsSecret()) {
            flags.add("reads-secret");
        }
        if (effects.readsDynamically()) {
            flags.add("reads-dynamically");
        }
        if (effects.usesHost()) {
            flags.add("uses-host");
        }
        if (effects.isVolatile()) {
            flags.add("volatile");
        }
        if (effects.writesOpen()) {
            flags.add("writes-open");
        }
        text.append(" effects=").append(flags).append('\n');
    }

    /**
     * Appends a quoted list of names.
     *
     * @param text snapshot so far
     * @param items names in report order
     */
    private static void list(@NotNull final StringBuilder text, @NotNull final List<String> items) {
        text.append('[');
        for (int index = 0; index < items.size(); index++) {
            if (index > 0) {
                text.append(", ");
            }
            quote(text, items.get(index));
        }
        text.append(']');
    }

    /**
     * Appends a quoted text, or {@code -} when it is absent.
     *
     * @param text snapshot so far
     * @param value text, or {@code null}
     */
    private static void optional(@NotNull final StringBuilder text, @Nullable final String value) {
        if (value == null) {
            text.append(NONE);
        } else {
            quote(text, value);
        }
    }

    /**
     * Appends a text in double quotes with the escape of the core snapshots.
     *
     * @param text snapshot so far
     * @param value text from a file
     * @return {@code text}
     */
    @NotNull
    private static StringBuilder quote(@NotNull final StringBuilder text, @NotNull final String value) {
        return text.append('"').append(CoreSnapshots.escape(value)).append('"');
    }

    /**
     * Returns an enum constant name as a lower-case word with hyphens.
     *
     * @param name enum constant name
     * @return lower-case word
     */
    @NotNull
    private static String word(@NotNull final String name) {
        return name.toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
