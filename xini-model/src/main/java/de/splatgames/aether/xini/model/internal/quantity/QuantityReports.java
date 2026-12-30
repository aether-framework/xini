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

package de.splatgames.aether.xini.model.internal.quantity;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.diagnostic.XiniPreprocessCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniTypeCodes;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.model.internal.entry.TypeAnnotations;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Binds quantity-declaration facts to source-positioned diagnostics.
 *
 * <p>Every source-derived argument is bounded before it enters a message. Unit declarations contain names and factors
 * rather than key values, so no configuration value or secret can reach these reports.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QuantityReports {

    /**
     * Prevents construction of the static diagnostic binder.
     */
    private QuantityReports() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports a base annotation that is not a non-optional sized integer.
     *
     * @param diagnostics active collector
     * @param span written type-reference span
     * @param type written type text
     * @throws NullPointerException if an argument is {@code null}
     */
    static void baseNotInteger(@NotNull final Diagnostics diagnostics, @NotNull final Span span,
                               @NotNull final String type) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        diagnostics.report(XiniTypeCodes.QUANTITY_BASE_NOT_INTEGER, Objects.requireNonNull(span, "span"),
                Arg.type("type", ModelReports.bounded(Objects.requireNonNull(type, "type"))));
    }

    /**
     * Reports a quantity name reserved by another script-language role.
     *
     * @param diagnostics active collector
     * @param span declaration-name span
     * @param name normalized quantity name
     * @param reason fixed reservation reason
     * @param newer whether a file of a newer version of the language may take the name
     * @throws NullPointerException if an argument is {@code null}
     */
    @SuppressWarnings("CheckReturnValue")
    static void nameReserved(@NotNull final Diagnostics diagnostics, @NotNull final Span span,
                             @NotNull final String name, @NotNull final String reason, final boolean newer) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        final Diagnostic.Builder builder = Diagnostic.builder(XiniTypeCodes.QUANTITY_NAME_RESERVED,
                XiniTypeCodes.QUANTITY_NAME_RESERVED.message(
                        Arg.type("name", ModelReports.bounded(Objects.requireNonNull(name, "name"))),
                        Arg.text("reason", Objects.requireNonNull(reason, "reason"))))
                .primary(Objects.requireNonNull(span, "span"), null);
        if (newer) {
            builder.help("raise the header to `#xini 1." + TypeAnnotations.RANKED_SINCE
                    + "`, where a file may use this name");
        }
        diagnostics.emit(builder.build());
    }

    /**
     * Reports a later declaration of one normalized quantity name.
     *
     * @param diagnostics active collector
     * @param span later declaration-name span
     * @param first first declaration-name span
     * @param name normalized quantity name
     * @throws NullPointerException if an argument is {@code null}
     */
    static void declaredTwice(@NotNull final Diagnostics diagnostics, @NotNull final Span span,
                              @NotNull final Span first, @NotNull final String name) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        diagnostics.emit(Diagnostic.builder(XiniTypeCodes.QUANTITY_DECLARED_TWICE,
                        XiniTypeCodes.QUANTITY_DECLARED_TWICE.message(
                                Arg.type("name", ModelReports.bounded(Objects.requireNonNull(name, "name")))))
                .primary(Objects.requireNonNull(span, "span"), null)
                .secondary(Objects.requireNonNull(first, "first"), "first declared here")
                .build());
    }

    /**
     * Reports a declaration whose name an earlier file of the same module already declares.
     *
     * @param diagnostics active collector
     * @param span later declaration-name span
     * @param first declaration-name span in the earlier file
     * @param name normalized quantity name
     * @param module module name of both files
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    static void declaredInModule(@NotNull final Diagnostics diagnostics, @NotNull final Span span,
                                 @NotNull final Span first, @NotNull final String name, @NotNull final String module) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        diagnostics.emit(Diagnostic.builder(XiniTypeCodes.QUANTITY_DECLARED_IN_MODULE,
                        XiniTypeCodes.QUANTITY_DECLARED_IN_MODULE.message(
                                Arg.type("name", ModelReports.bounded(Objects.requireNonNull(name, "name"))),
                                Arg.code("module", ModelReports.bounded(Objects.requireNonNull(module, "module")))))
                .primary(Objects.requireNonNull(span, "span"), null)
                .secondary(Objects.requireNonNull(first, "first"), "first declared here")
                .help("the files of a module share one namespace; rename one of the types")
                .build());
    }

    /**
     * Reports a unit name reserved by a built-in literal form.
     *
     * @param diagnostics active collector
     * @param span unit-name span
     * @param unit unit name
     * @param reason fixed reservation reason
     * @throws NullPointerException if an argument is {@code null}
     */
    static void unitNameReserved(@NotNull final Diagnostics diagnostics, @NotNull final Span span,
                                 @NotNull final String unit, @NotNull final String reason) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        diagnostics.report(XiniTypeCodes.UNIT_NAME_RESERVED, Objects.requireNonNull(span, "span"),
                Arg.code("unit", ModelReports.bounded(Objects.requireNonNull(unit, "unit"))),
                Arg.text("reason", Objects.requireNonNull(reason, "reason")));
    }

    /**
     * Warns that a unit name is a reserved word of scripts and names the multiplication that scripts write instead.
     *
     * @param diagnostics active collector
     * @param span unit-name span
     * @param unit case-exact unit name
     * @param type quantity name
     * @throws NullPointerException if an argument is {@code null}
     */
    static void unitNameScriptWord(@NotNull final Diagnostics diagnostics, @NotNull final Span span,
                                   @NotNull final String unit, @NotNull final String type) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        final String shown = ModelReports.bounded(Objects.requireNonNull(unit, "unit"));
        diagnostics.report(XiniTypeCodes.UNIT_NAME_SCRIPT_WORD, Objects.requireNonNull(span, "span"),
                Arg.code("unit", shown), Arg.type("type", ModelReports.bounded(Objects.requireNonNull(type, "type"))),
                Arg.code("example", "n * 1" + shown));
    }

    /**
     * Reports a repeated exact or ASCII-case-equivalent unit name.
     *
     * @param diagnostics active collector
     * @param span later unit-name span
     * @param first first unit-name span
     * @param unit later unit name
     * @param type quantity name
     * @param caseOnly whether the names differ only by ASCII case
     * @throws NullPointerException if a reference argument is {@code null}
     */
    static void unitDefinedTwice(@NotNull final Diagnostics diagnostics, @NotNull final Span span,
                                 @NotNull final Span first, @NotNull final String unit,
                                 @NotNull final String type, final boolean caseOnly) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Diagnostic.Builder builder = Diagnostic.builder(XiniTypeCodes.UNIT_DEFINED_TWICE,
                        XiniTypeCodes.UNIT_DEFINED_TWICE.message(
                                Arg.code("unit", ModelReports.bounded(Objects.requireNonNull(unit, "unit"))),
                                Arg.type("type", ModelReports.bounded(Objects.requireNonNull(type, "type")))))
                .primary(Objects.requireNonNull(span, "span"), null)
                .secondary(Objects.requireNonNull(first, "first"), "first defined here");
        if (caseOnly) {
            builder = builder.note("unit names must differ in more than ASCII case");
        }
        diagnostics.emit(builder.build());
    }

    /**
     * Reports a declaration whose resolved factors contain no base unit.
     *
     * @param diagnostics active collector
     * @param span quantity-name span
     * @param type quantity name
     * @throws NullPointerException if an argument is {@code null}
     */
    static void withoutBaseUnit(@NotNull final Diagnostics diagnostics, @NotNull final Span span,
                                @NotNull final String type) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        diagnostics.report(XiniTypeCodes.QUANTITY_WITHOUT_BASE_UNIT, Objects.requireNonNull(span, "span"),
                Arg.type("type", ModelReports.bounded(Objects.requireNonNull(type, "type"))));
    }

    /**
     * Reports two distinct unit names with one resolved factor.
     *
     * @param diagnostics active collector
     * @param span later unit-name span
     * @param first earlier unit-name span
     * @param earlier earlier unit name
     * @param later later unit name
     * @param type quantity name
     * @throws NullPointerException if an argument is {@code null}
     */
    static void sameFactor(@NotNull final Diagnostics diagnostics, @NotNull final Span span,
                           @NotNull final Span first, @NotNull final String earlier,
                           @NotNull final String later, @NotNull final String type) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        diagnostics.emit(Diagnostic.builder(XiniTypeCodes.UNITS_SAME_FACTOR,
                        XiniTypeCodes.UNITS_SAME_FACTOR.message(
                                Arg.code("a", ModelReports.bounded(Objects.requireNonNull(earlier, "earlier"))),
                                Arg.code("b", ModelReports.bounded(Objects.requireNonNull(later, "later"))),
                                Arg.type("type", ModelReports.bounded(Objects.requireNonNull(type, "type")))))
                .primary(Objects.requireNonNull(span, "span"), null)
                .secondary(Objects.requireNonNull(first, "first"), "same factor here")
                .build());
    }

    /**
     * Reports a factor that cannot resolve under declaration rules.
     *
     * @param diagnostics active collector
     * @param span factor-token span
     * @param unit unit being defined
     * @param reason bounded explanation of the failed factor rule
     * @throws NullPointerException if an argument is {@code null}
     */
    static void invalidFactor(@NotNull final Diagnostics diagnostics, @NotNull final Span span,
                              @NotNull final String unit, @NotNull final String reason) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        diagnostics.report(XiniTypeCodes.INVALID_UNIT_FACTOR, Objects.requireNonNull(span, "span"),
                Arg.code("unit", ModelReports.bounded(Objects.requireNonNull(unit, "unit"))),
                Arg.text("reason", Objects.requireNonNull(reason, "reason")));
    }

    /**
     * Reports a quantity type named like a conditional symbol of its file.
     *
     * <p>The message carries the symbol name only. The labels say which layer supplies the symbol and never show a
     * value of it.
     *
     * @param diagnostics active collector
     * @param span declaration-name span
     * @param name normalized quantity name, which is also the symbol name
     * @param origin layer that supplies the symbol
     * @param definition active {@code #define} name span in this file, or {@code null}
     * @throws NullPointerException if a non-nullable argument is {@code null}
     */
    @SuppressWarnings("CheckReturnValue")
    static void nameIsSymbol(@NotNull final Diagnostics diagnostics, @NotNull final Span span,
                             @NotNull final String name, @Nullable final XiniSymbols.Origin origin,
                             @Nullable final Span definition) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        final Diagnostic.Builder builder = Diagnostic.builder(XiniPreprocessCodes.ITEM_NAMED_LIKE_SYMBOL,
                        XiniPreprocessCodes.ITEM_NAMED_LIKE_SYMBOL.message(
                                Arg.code("name", ModelReports.bounded(Objects.requireNonNull(name, "name"))),
                                Arg.text("declaration", "a quantity type")))
                .primary(Objects.requireNonNull(span, "span"), null);
        if (origin == XiniSymbols.Origin.FILE && definition != null) {
            builder.secondary(definition, "symbol defined here");
        } else if (origin == XiniSymbols.Origin.HOST) {
            builder.note("defined by the host");
        } else if (origin == XiniSymbols.Origin.BUILT_IN) {
            builder.note("built in");
        }
        diagnostics.emit(builder.build());
    }

    /**
     * Warns that a unit declaration carries {@code pub} in a file without a module name.
     *
     * @param diagnostics active collector
     * @param pub the {@code pub} keyword
     * @throws NullPointerException if an argument is {@code null}
     */
    static void pubWithoutModule(@NotNull final Diagnostics diagnostics, @NotNull final SyntaxToken pub) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        final Diagnostic.Builder builder = Diagnostic.builder(XiniTypeCodes.PUB_WITHOUT_MODULE,
                XiniTypeCodes.PUB_WITHOUT_MODULE.message()).primary(pub.span(), null);
        final TextEdit edit = TextFixes.without(pub);
        if (edit != null) {
            final Diagnostic.Builder _ = builder.suggest(TextFixes.likely("Remove `pub`", edit));
        }
        diagnostics.emit(builder.build());
    }
}
