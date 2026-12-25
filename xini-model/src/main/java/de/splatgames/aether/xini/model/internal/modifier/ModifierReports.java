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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.diagnostic.XiniModifierCodes;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.syntax.diagnostic.XiniModifierSyntaxCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Binds modifier facts to diagnostics without accepting a configuration value or value span.
 *
 * <p>Every user-controlled argument is bounded before binding. This shape prevents modifier checks from quoting a
 * secret value by construction. The helper is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModifierReports {

    /**
     * Prevents construction of the static binder.
     */
    private ModifierReports() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports one exclusive pair with caller-selected primary and secondary sites.
     *
     * @param diagnostics active collector
     * @param code pair diagnostic code
     * @param first first modifier in source order
     * @param second second modifier in source order
     * @param primary primary site
     * @param secondary secondary site
     * @param secondaryText explanation of the secondary site
     * @param target {@code key} or {@code section} for {@code XINI1302}; otherwise ignored
     * @throws NullPointerException if a required reference argument is {@code null}
     */
    static void exclusive(@NotNull final Diagnostics diagnostics, @NotNull final XiniModifierCodes code,
                          @NotNull final XiniModifier first, @NotNull final XiniModifier second,
                          @NotNull final Span primary, @NotNull final Span secondary,
                          @NotNull final String secondaryText, @Nullable final String target) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        final Diagnostic.Builder builder;
        if (code == XiniModifierCodes.VOLATILE_READ_ONLY) {
            builder = Diagnostic.builder(code, code.message(Arg.text("target",
                    ModelReports.bounded(Objects.requireNonNull(target, "target")))));
        } else if (code == XiniModifierCodes.INCOMPATIBLE_MODIFIERS) {
            builder = Diagnostic.builder(code, code.message(
                    Arg.code("a", ModelReports.bounded(first.keyword())),
                    Arg.code("b", ModelReports.bounded(second.keyword()))));
        } else {
            builder = Diagnostic.builder(code, code.message());
        }
        diagnostics.emit(builder.primary(Objects.requireNonNull(primary, "primary"), null)
                .secondary(Objects.requireNonNull(secondary, "secondary"),
                        ModelReports.bounded(Objects.requireNonNull(secondaryText, "secondaryText")))
                .build());
    }

    /**
     * Reports a volatile/read-only pair assembled only across file layers.
     *
     * @param diagnostics active collector
     * @param primary highest-ranked key span
     * @param readOnlySite retained read-only modifier site
     * @param volatileSite retained volatile modifier site
     * @throws NullPointerException if an argument is {@code null}
     */
    public static void exclusiveAcrossFiles(@NotNull final Diagnostics diagnostics, @NotNull final Span primary,
                                     @NotNull final Span readOnlySite, @NotNull final Span volatileSite) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        diagnostics.emit(Diagnostic.builder(XiniModifierCodes.VOLATILE_READ_ONLY,
                        XiniModifierCodes.VOLATILE_READ_ONLY.message(Arg.text("target", "key")))
                .primary(Objects.requireNonNull(primary, "primary"), null)
                .secondary(Objects.requireNonNull(readOnlySite, "readOnlySite"), "read-only here")
                .secondary(Objects.requireNonNull(volatileSite, "volatileSite"), "volatile here")
                .build());
    }

    /**
     * Reports a secret key with keys below its path that are not secret.
     *
     * @param diagnostics active collector
     * @param path path of the secret key
     * @param primary primary site
     * @param secondary secondary site
     * @param atSecret whether the primary site is the secret key and the secondary site the open section or key;
     *                 otherwise it is the other way round
     * @throws NullPointerException if a reference argument is {@code null}
     * @since 0.2.0
     */
    public static void openBelowSecretKey(@NotNull final Diagnostics diagnostics, @NotNull final XiniPath path,
                                          @NotNull final Span primary, @NotNull final Span secondary,
                                          final boolean atSecret) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        final String name = ModelReports.bounded(Objects.requireNonNull(path, "path").toString());
        diagnostics.emit(Diagnostic.builder(XiniModifierCodes.SECRET_KEY_OPEN_SECTION,
                        XiniModifierCodes.SECRET_KEY_OPEN_SECTION.message(Arg.code("path", name)))
                .primary(Objects.requireNonNull(primary, "primary"), null)
                .secondary(Objects.requireNonNull(secondary, "secondary"),
                        atSecret ? "not secret" : "only this key is secret")
                .child(ModelReports.note(NoteKind.HELP, "write {section} to make every key below it secret",
                        Arg.code("section", "secret [" + name + "]")))
                .build());
    }

    /**
     * Reports a known modifier on an unsupported declaration form.
     *
     * @param diagnostics active collector
     * @param site modifier site
     * @param name modifier keyword
     * @param kind declaration form description
     * @throws NullPointerException if an argument is {@code null}
     */
    static void notApplicable(@NotNull final Diagnostics diagnostics, @NotNull final Span site,
                              @NotNull final String name, @NotNull final String kind) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        diagnostics.report(XiniModifierCodes.NOT_APPLICABLE, Objects.requireNonNull(site, "site"),
                Arg.code("name", ModelReports.bounded(Objects.requireNonNull(name, "name"))),
                Arg.text("kind", ModelReports.bounded(Objects.requireNonNull(kind, "kind"))));
    }

    /**
     * Reports a required data declaration that has a delimiter.
     *
     * @param diagnostics active collector
     * @param site required modifier site
     * @throws NullPointerException if an argument is {@code null}
     */
    static void requiredWithValue(@NotNull final Diagnostics diagnostics, @NotNull final Span site) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        diagnostics.emit(Diagnostic.builder(XiniModifierCodes.REQUIRED_WITH_VALUE,
                        XiniModifierCodes.REQUIRED_WITH_VALUE.message())
                .primary(Objects.requireNonNull(site, "site"), null)
                .help("remove the value, or remove `required`")
                .build());
    }

    /**
     * Reports a required data declaration without a type annotation.
     *
     * @param diagnostics active collector
     * @param keySpan key span
     * @param lastSegment final key-path segment
     * @throws NullPointerException if an argument is {@code null}
     */
    static void requiredWithoutType(@NotNull final Diagnostics diagnostics, @NotNull final Span keySpan,
                                    @NotNull final String lastSegment) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        diagnostics.emit(Diagnostic.builder(XiniModifierCodes.REQUIRED_WITHOUT_TYPE,
                        XiniModifierCodes.REQUIRED_WITHOUT_TYPE.message())
                .primary(Objects.requireNonNull(keySpan, "keySpan"), null)
                .help("write the type behind the key: `required "
                        + ModelReports.bounded(Objects.requireNonNull(lastSegment, "lastSegment")) + ": string`")
                .build());
    }

    /**
     * Reports an optional type on a required declaration.
     *
     * @param diagnostics active collector
     * @param typeSpan written type span
     * @param typeText written type text
     * @param requiredSite required modifier site
     * @throws NullPointerException if an argument is {@code null}
     */
    static void requiredOptional(@NotNull final Diagnostics diagnostics, @NotNull final Span typeSpan,
                                 @NotNull final String typeText, @NotNull final Span requiredSite) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        diagnostics.emit(Diagnostic.builder(XiniModifierCodes.INCOMPATIBLE_MODIFIERS,
                        XiniModifierCodes.INCOMPATIBLE_MODIFIERS.message(
                                Arg.code("a", "required"),
                                Arg.code("b", ModelReports.bounded(Objects.requireNonNull(typeText, "typeText")))))
                .primary(Objects.requireNonNull(typeSpan, "typeSpan"), null)
                .secondary(Objects.requireNonNull(requiredSite, "requiredSite"), "`required` is written here")
                .build());
    }

    /**
     * Re-reports one model-decoded modifier argument under the syntax-layer code.
     *
     * @param diagnostics active collector
     * @param problem positioned argument problem
     * @throws NullPointerException if an argument is {@code null}
     */
    public static void malformedArgument(@NotNull final Diagnostics diagnostics,
                                  @NotNull final ModifierReader.Problem problem) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(problem, "problem");
        diagnostics.report(XiniModifierSyntaxCodes.MALFORMED_MODIFIER_ARGUMENT, problem.span(),
                Arg.code("name", ModelReports.bounded(problem.modifier())),
                Arg.text("expected", ModelReports.bounded(problem.expected())));
    }
}
