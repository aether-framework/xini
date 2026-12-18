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

package de.splatgames.aether.xini.script.audit;

import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.source.ContentHash;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * Writes an audit report as text: one line per row, fields in a fixed order, strings quoted and escaped.
 *
 * <p>The text is a function of the rows alone. It uses line feeds only, no locale-dependent formatting and no hash
 * order. Every string that comes from input is quoted, so a name can never pass for a field, and characters that a
 * terminal would act on or that reorder a line (controls, line separators, bidirectional controls, lone surrogates)
 * are written as a backslash and {@code u{XXXX}}. Values never appear: a symbol's value is shown only when the file
 * itself or the platform defines it and no secret key reads it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AuditRender {

    /**
     * The first line of every text; the number changes when the layout does.
     */
    static final String FIRST_LINE = "xini-audit 1";

    /**
     * Upper-case hexadecimal digits for escapes.
     */
    @NotNull
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /**
     * Characters reserved for a row on average, to size the buffer of a small report once.
     */
    private static final int ROW_ESTIMATE = 128;

    /**
     * The largest buffer reserved in advance; a larger report grows its buffer as it is written.
     */
    private static final int MAX_RESERVED = 1 << 16;

    /**
     * Prevents instances; the class holds static helpers only.
     */
    private AuditRender() {
    }

    /**
     * Renders a report.
     *
     * @param report the report
     * @return the text, ending with a line feed
     */
    @NotNull
    static String render(@NotNull final XiniAuditReport report) {
        final long rows = 2L + report.files().size() * 3L + report.scripts().size() + report.includes().size()
                + report.overrides().size() + report.secrets().size();
        final StringBuilder text = new StringBuilder((int) Math.min(MAX_RESERVED, rows * ROW_ESTIMATE));
        text.append(FIRST_LINE).append('\n');
        text.append("summary complete ").append(report.isComplete()).append(" contains-scripts ")
                .append(report.containsScripts()).append(" files ").append(report.files().size())
                .append(" includes ").append(report.includes().size()).append(" scripts ")
                .append(report.scripts().size()).append(" overrides ").append(report.overrides().size())
                .append(" secrets ").append(report.secrets().size()).append('\n');
        for (final AuditedFile file : report.files()) {
            file(text, file);
        }
        for (final AuditedInclude include : report.includes()) {
            include(text, include);
        }
        for (final AuditedOverride override : report.overrides()) {
            override(text, override);
        }
        for (final XiniPath path : report.secrets()) {
            quote(text.append("secret "), path.toString()).append('\n');
        }
        return text.toString();
    }

    /**
     * Writes a file row and the rows nested in it.
     *
     * @param text the text so far
     * @param file the file row
     */
    private static void file(@NotNull final StringBuilder text, @NotNull final AuditedFile file) {
        quote(text.append("file "), file.resource().toString()).append(" rank ").append(file.rank())
                .append(" level ").append(word(file.level())).append(" module ");
        optional(text, file.module() == null ? null : file.module().text()).append('\n');
        text.append("  modes requested ").append(file.requested().keyword()).append(" written ")
                .append(file.requestWritten()).append(" grant ").append(file.grant().keyword()).append(" effective ")
                .append(file.effective().keyword()).append('\n');
        final ContentHash hash = file.contentHash();
        text.append("  content hash ").append(hash == null ? "none" : hash.hex()).append(" raw-bytes ")
                .append(file.rawBytes()).append(" truncated ").append(file.truncated()).append('\n');
        for (final String capability : file.capabilities()) {
            quote(text.append("  capability "), capability).append('\n');
        }
        for (final AuditedFile.Extern extern : file.externs()) {
            position(quote(text.append("  extern "), extern.name()), extern.line(), extern.column());
            quote(text.append(" signature "), extern.declared().toString()).append(" volatile ")
                    .append(extern.isVolatile()).append(" bound ").append(extern.bound()).append(" used ")
                    .append(extern.used()).append('\n');
        }
        for (final AuditedFile.Symbol symbol : file.symbols()) {
            symbol(text, symbol);
        }
        for (final AuditedFile.SymbolReference reference : file.symbolReferences()) {
            quote(quote(text.append("  symbol-reference "), reference.path().toString()).append(" symbol "),
                    reference.symbol());
            position(text, reference.line(), reference.column()).append('\n');
        }
        for (final XiniPath path : file.secrets()) {
            quote(text.append("  secret "), path.toString()).append('\n');
        }
        for (final AuditedScript script : file.scripts()) {
            script(text, script);
        }
    }

    /**
     * Writes a symbol row; the value only when the file or the platform defines it and it is not masked.
     *
     * @param text the text so far
     * @param symbol the symbol row
     */
    private static void symbol(@NotNull final StringBuilder text, @NotNull final AuditedFile.Symbol symbol) {
        final XiniSymbols.Origin origin = symbol.origin();
        quote(text.append("  symbol "), symbol.name()).append(" origin ").append(origin == null ? "none" : word(origin))
                .append(" condition ").append(symbol.condition()).append(" reference ").append(symbol.reference())
                .append(" script ").append(symbol.script()).append(" value ");
        final SymbolValue value = symbol.value();
        if (symbol.masked()) {
            text.append("masked");
        } else if (!symbol.defined()) {
            text.append("undefined");
        } else if (origin == XiniSymbols.Origin.HOST) {
            text.append("host value");
        } else if (value instanceof final SymbolValue.Constant constant) {
            switch (constant.type()) {
                case BOOL -> text.append(constant.booleanValue());
                case LONG -> text.append(constant.longValue());
                case STRING -> quote(text, constant.stringValue());
            }
        } else {
            text.append("none");
        }
        text.append('\n');
    }

    /**
     * Writes a script row with the lists of what its body uses.
     *
     * @param text the text so far
     * @param script the script row
     */
    private static void script(@NotNull final StringBuilder text, @NotNull final AuditedScript script) {
        position(text.append("  script ").append(word(script.kind())), script.line(), script.column());
        optional(text.append(" path "), script.path() == null ? null : script.path().toString());
        optional(text.append(" owner "), script.owner());
        optional(text.append(" name "), script.name());
        text.append(" mode ").append(script.mode().keyword()).append(" analysed ").append(script.analysed())
                .append(" secret ").append(script.secret());
        list(text.append(" host-functions "), script.hostFunctions());
        list(text.append(" capabilities "), script.capabilities());
        text.append(" writes [");
        for (int index = 0; index < script.writes().size(); index++) {
            quote(text.append(index == 0 ? "" : ", "), script.writes().get(index).toString());
        }
        list(text.append("] symbols "), script.symbols());
        final AuditedScript.Effects effects = script.effects();
        final int start = text.append(" effects [").length();
        flag(text, start, effects.readsSecret(), "reads-secret");
        flag(text, start, effects.readsDynamically(), "reads-dynamically");
        flag(text, start, effects.usesHost(), "uses-host");
        flag(text, start, effects.isVolatile(), "volatile");
        flag(text, start, effects.writesOpen(), "writes-open");
        text.append("]\n");
    }

    /**
     * Writes an include row.
     *
     * @param text the text so far
     * @param include the include row
     */
    private static void include(@NotNull final StringBuilder text, @NotNull final AuditedInclude include) {
        position(quote(text.append("include from "), include.includer().toString()), include.line(),
                include.column());
        quote(quote(text.append(" written "), include.written()).append(" request "), include.request())
                .append(" optional ").append(include.optional()).append(" outcome ").append(word(include.outcome()));
        optional(text.append(" target "), include.target() == null ? null : include.target().toString());
        text.append(" failure ").append(include.failure() == null ? "none" : word(include.failure())).append('\n');
    }

    /**
     * Writes an override row.
     *
     * @param text the text so far
     * @param override the override row
     */
    private static void override(@NotNull final StringBuilder text, @NotNull final AuditedOverride override) {
        quote(text.append("override "), override.path().toString());
        quote(text.append(" from "), override.overridden().toString()).append(" line ")
                .append(override.overriddenLine());
        position(quote(text.append(" by "), override.overriding().toString()), override.line(), override.column());
        text.append(" mode ").append(override.mode().keyword()).append(" script ").append(override.script())
                .append(" refused ").append(override.refused()).append('\n');
    }

    /**
     * Writes a position as {@code at line:column}.
     *
     * @param text the text so far
     * @param line the one-based line
     * @param column the one-based column
     * @return {@code text}
     */
    @NotNull
    private static StringBuilder position(@NotNull final StringBuilder text, final int line, final int column) {
        return text.append(" at ").append(line).append(':').append(column);
    }

    /**
     * Writes a quoted string, or {@code none} for an absent one.
     *
     * @param text the text so far
     * @param value the string, or {@code null}
     * @return {@code text}
     */
    @NotNull
    private static StringBuilder optional(@NotNull final StringBuilder text, @Nullable final String value) {
        return value == null ? text.append("none") : quote(text, value);
    }

    /**
     * Writes a list of quoted strings in brackets.
     *
     * @param text the text so far
     * @param values the strings
     */
    private static void list(@NotNull final StringBuilder text, @NotNull final List<String> values) {
        text.append('[');
        for (int index = 0; index < values.size(); index++) {
            quote(text.append(index == 0 ? "" : ", "), values.get(index));
        }
        text.append(']');
    }

    /**
     * Writes the name of a flag that is set, after a comma unless it is the first.
     *
     * @param text the text so far
     * @param start the length of the text before the first flag
     * @param set whether the flag is set
     * @param name the name of the flag
     */
    private static void flag(@NotNull final StringBuilder text, final int start, final boolean set,
                             @NotNull final String name) {
        if (set) {
            text.append(text.length() == start ? "" : ", ").append(name);
        }
    }

    /**
     * Returns the lower-case, hyphenated name of a constant.
     *
     * @param constant the constant
     * @return the name, such as {@code missing-optional} for {@code MISSING_OPTIONAL}
     */
    @NotNull
    private static String word(@NotNull final Enum<?> constant) {
        return constant.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    /**
     * Writes a string in double quotes, escaping what a terminal would act on.
     *
     * <p>A backslash and a quote get a backslash. A control character, a line or paragraph separator, a bidirectional
     * control and a lone surrogate become a backslash and {@code u{XXXX}} with four upper-case hexadecimal digits. A
     * surrogate pair is copied as it is.
     *
     * @param text the text so far
     * @param value the string
     * @return {@code text}
     */
    @NotNull
    static StringBuilder quote(@NotNull final StringBuilder text, @NotNull final String value) {
        text.append('"');
        final int length = value.length();
        for (int index = 0; index < length; index++) {
            final char unit = value.charAt(index);
            if (unit == '\\' || unit == '"') {
                text.append('\\').append(unit);
            } else if (Character.isHighSurrogate(unit) && index + 1 < length
                    && Character.isLowSurrogate(value.charAt(index + 1))) {
                text.append(unit).append(value.charAt(++index));
            } else if (escaped(unit)) {
                text.append("\\u{").append(HEX[unit >> 12 & 0xF]).append(HEX[unit >> 8 & 0xF])
                        .append(HEX[unit >> 4 & 0xF]).append(HEX[unit & 0xF]).append('}');
            } else {
                text.append(unit);
            }
        }
        return text.append('"');
    }

    /**
     * Reports whether a code unit is written as an escape.
     *
     * @param unit the code unit, not part of a surrogate pair
     * @return {@code true} for C0 and C1 controls, delete, line and paragraph separators, bidirectional controls and
     *         surrogates
     */
    private static boolean escaped(final char unit) {
        return unit < 0x20 || unit >= 0x7F && unit <= 0x9F || unit == 0x061C || unit == 0x200E || unit == 0x200F
                || unit >= 0x2028 && unit <= 0x202E || unit >= 0x2066 && unit <= 0x2069 || Character.isSurrogate(unit);
    }
}
