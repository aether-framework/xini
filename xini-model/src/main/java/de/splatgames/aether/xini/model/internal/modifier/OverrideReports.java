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
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.diagnostic.XiniModifierCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniOverrideCodes;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Builds override diagnostics with bounded metadata, stable labels, and include-entry notes.
 *
 * <p>Methods receive declarations, paths, file names, and modifier arguments but never declaration values. Two-site
 * diagnostics add include-entry notes for both represented resources so renderers need not infer a foreign lineage.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class OverrideReports {

    /**
     * A key that needs no quotation marks and is one segment.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final Pattern PLAIN_KEY = Pattern.compile("[A-Za-z][A-Za-z0-9_-]*");

    /**
     * Prevents construction of the static helper.
     */
    private OverrideReports() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports a key blocked by a lower final section.
     *
     * @param diagnostics active collector
     * @param upper refused declaration
     * @param upperResource overriding file identity
     * @param seal lower final section
     * @param graph source graph
     * @return whether the diagnostic was enabled and emitted
     */
    static boolean sectionFinal(@NotNull final Diagnostics diagnostics, @NotNull final Declaration upper,
                                @NotNull final ResourceId upperResource,
                                @NotNull final SectionDeclaration seal,
                                @NotNull final XiniSourceGraph graph) {
        if (!diagnostics.isEnabled(XiniOverrideCodes.SECTION_FINAL, upper.keySpan())) {
            return false;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniOverrideCodes.SECTION_FINAL,
                        XiniOverrideCodes.SECTION_FINAL.message(
                                Arg.code("section", ModelReports.bounded(seal.path().toString())),
                                Arg.code("path", ModelReports.bounded(upper.path().toString()))))
                .primary(upper.keySpan(), "definition refused here")
                .secondary(site(seal, XiniModifier.FINAL), "section sealed here");
        ModelReports.enteringNote(builder, upperResource, graph);
        ModelReports.enteringNote(builder, seal.resource(), graph);
        diagnostics.emit(builder.build());
        return true;
    }

    /**
     * Reports an upper required declaration when lower standing data already exists.
     *
     * @param diagnostics active collector
     * @param upper refused required declaration
     * @param upperResource upper file identity
     * @param lower lowest-ranked standing value declaration
     * @param lowerResource lower file identity
     * @param lowerFile bounded lower file display name
     * @param graph source graph
     * @return whether the diagnostic was enabled and emitted
     */
    static boolean requiredAlreadyDefined(@NotNull final Diagnostics diagnostics,
                                          @NotNull final Declaration upper,
                                          @NotNull final ResourceId upperResource,
                                          @NotNull final Declaration lower,
                                          @NotNull final ResourceId lowerResource,
                                          @NotNull final String lowerFile,
                                          @NotNull final XiniSourceGraph graph) {
        if (!diagnostics.isEnabled(XiniOverrideCodes.REQUIRED_ALREADY_DEFINED, upper.keySpan())) {
            return false;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniOverrideCodes.REQUIRED_ALREADY_DEFINED,
                        XiniOverrideCodes.REQUIRED_ALREADY_DEFINED.message(
                                Arg.code("path", ModelReports.bounded(upper.path().toString())),
                                Arg.path("file", ModelReports.boundedFileName(lowerFile))))
                .primary(upper.keySpan(), "required declaration refused here")
                .secondary(lower.keySpan(), "value already defined here");
        ModelReports.enteringNote(builder, upperResource, graph);
        ModelReports.enteringNote(builder, lowerResource, graph);
        diagnostics.emit(builder.build());
        return true;
    }

    /**
     * Reports a written override condition without a lower public occurrence.
     *
     * @param diagnostics active collector
     * @param declaration offending declaration
     * @param suggestion bounded sibling suggestion, or {@code null}
     * @param replaceable whether the file can override that sibling
     * @param graph source graph
     * @param rank rank of the file that holds the declaration
     * @return whether the diagnostic was enabled and emitted
     */
    static boolean overridesNothing(@NotNull final Diagnostics diagnostics,
                                    @NotNull final Declaration declaration,
                                    @Nullable final String suggestion, final boolean replaceable,
                                    @NotNull final XiniSourceGraph graph, final int rank) {
        final Span primary = Objects.requireNonNullElse(
                declaration.modifiers().site(XiniModifier.OVERRIDE), declaration.keySpan());
        if (!diagnostics.isEnabled(XiniOverrideCodes.OVERRIDES_NOTHING, primary)) {
            return false;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniOverrideCodes.OVERRIDES_NOTHING,
                        XiniOverrideCodes.OVERRIDES_NOTHING.message(
                                Arg.code("path", ModelReports.bounded(declaration.path().toString()))))
                .primary(primary, null);
        if (suggestion != null) {
            final Diagnostic.Builder _ = builder.child(ModelReports.note(NoteKind.HELP, "did you mean {name}?",
                    Arg.code("name", ModelReports.bounded(suggestion))));
        }
        final Span key = declaration.keySpan();
        if (replaceable && suggestion != null && key.range().length() == declaration.path().last().length()
                && PLAIN_KEY.matcher(suggestion).matches()) {
            final Diagnostic.Builder _ = builder.suggest(TextFixes.likely("Change to `" + suggestion + "`",
                    TextEdit.replace(key, suggestion)));
        } else if (suggestion == null && declaration.span().contains(primary)) {
            withoutOverride(builder, primary, graph, rank);
        }
        diagnostics.emit(builder.build());
        return true;
    }

    /**
     * Offers to remove a word that has no effect.
     *
     * @param builder open diagnostic
     * @param word place of the word {@code override}
     * @param graph source graph
     * @param rank rank of the file that holds the word
     * @since 0.2.0
     */
    private static void withoutOverride(@NotNull final Diagnostic.Builder builder, @NotNull final Span word,
                                        @NotNull final XiniSourceGraph graph, final int rank) {
        final String text = graph.documents().get(rank).unit().text().asString();
        if (!text.startsWith(XiniModifier.OVERRIDE.keyword(), word.start())) {
            return;
        }
        final TextEdit edit = TextFixes.without(word, text.substring(word.end(), TextFixes.lineEnd(text, word.end())));
        if (edit != null) {
            final Diagnostic.Builder _ = builder.suggest(TextFixes.likely("Remove `override`", edit));
        }
    }

    /**
     * Reports an attempted replacement of a closed lower definition.
     *
     * @param diagnostics active collector
     * @param upper refused declaration
     * @param upperResource upper file identity
     * @param lower refusing declaration
     * @param lowerResource lower file identity
     * @param graph source graph
     * @param only whether no other definition below refuses the replacement, so that opening this one is enough
     * @param overrides whether the upper key needs no {@code override} or already has it
     * @return whether the diagnostic was enabled and emitted
     */
    static boolean notOpen(@NotNull final Diagnostics diagnostics, @NotNull final Declaration upper,
                           @NotNull final ResourceId upperResource, @NotNull final Declaration lower,
                           @NotNull final ResourceId lowerResource, @NotNull final XiniSourceGraph graph,
                           final boolean only, final boolean overrides) {
        if (!diagnostics.isEnabled(XiniOverrideCodes.NOT_OPEN, upper.keySpan())) {
            return false;
        }
        final Span lowerSite = lower.effectiveModifiers().contains(XiniModifier.FINAL)
                ? Objects.requireNonNullElse(lower.effectiveModifiers().site(XiniModifier.FINAL), lower.keySpan())
                : lower.keySpan();
        final Diagnostic.Builder builder = Diagnostic.builder(XiniOverrideCodes.NOT_OPEN,
                        XiniOverrideCodes.NOT_OPEN.message(
                                Arg.code("path", ModelReports.bounded(upper.path().toString()))))
                .primary(upper.keySpan(), "override refused here")
                .secondary(lowerSite, "closed definition here");
        final Arg key = Arg.code("key", ModelReports.bounded(lower.path().toString()));
        final XiniDocument document = graph.find(lowerResource);
        final String name = document == null ? ModelReports.displayName(lowerResource)
                : ModelReports.boundedFileName(document.unit().name());
        final Arg file = Arg.text("file", name);
        if (lower.effectiveModifiers().contains(XiniModifier.FINAL)) {
            final Diagnostic.Builder _ = builder.child(
                    ModelReports.note(NoteKind.HELP, "{key} is `final` in {file}", key, file));
        } else if (only && !lower.effectiveModifiers().contains(XiniModifier.LOCAL)) {
            if (document != null && document.level() == XiniLevel.INI) {
                final Diagnostic.Builder _ = builder.help(
                        name + " is a plain INI file, and a script cannot replace a key of it");
            } else if (overrides) {
                final Diagnostic.Builder _ = builder.child(
                        ModelReports.note(NoteKind.HELP, "add `open` to {key} in {file}", key, file));
            } else {
                final XiniDocument above = graph.find(upperResource);
                if (above != null && above.level() == XiniLevel.XINI
                        && !upper.effectiveModifiers().contains(XiniModifier.REQUIRED)) {
                    final Diagnostic.Builder _ = builder.child(ModelReports.note(NoteKind.HELP,
                            "add `open` to {key} in {file} and write `override` before {key} here", key, file));
                }
            }
        }
        ModelReports.enteringNote(builder, upperResource, graph);
        ModelReports.enteringNote(builder, lowerResource, graph);
        diagnostics.emit(builder.build());
        return true;
    }

    /**
     * Reports a script-involved override that omits a written override condition.
     *
     * @param diagnostics active collector
     * @param upper refused declaration
     * @param upperResource upper file identity
     * @param witness declaration that makes the override script-involved
     * @param witnessResource witness file identity
     * @param graph source graph
     * @return whether the diagnostic was enabled and emitted
     */
    static boolean overrideRequired(@NotNull final Diagnostics diagnostics,
                                    @NotNull final Declaration upper,
                                    @NotNull final ResourceId upperResource,
                                    @NotNull final Declaration witness,
                                    @NotNull final ResourceId witnessResource,
                                    @NotNull final XiniSourceGraph graph) {
        if (!diagnostics.isEnabled(XiniOverrideCodes.OVERRIDE_REQUIRED, upper.keySpan())) {
            return false;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniOverrideCodes.OVERRIDE_REQUIRED,
                        XiniOverrideCodes.OVERRIDE_REQUIRED.message())
                .primary(upper.keySpan(), "write `override` here")
                .suggest(override(upper));
        if (!upper.keySpan().equals(witness.keySpan())) {
            final Diagnostic.Builder _ = builder.secondary(witness.keySpan(), "script definition involved here");
        }
        ModelReports.enteringNote(builder, upperResource, graph);
        if (!upperResource.equals(witnessResource)) {
            ModelReports.enteringNote(builder, witnessResource, graph);
        }
        diagnostics.emit(builder.build());
        return true;
    }

    /**
     * Reports a restricted grant that excludes the overriding file.
     *
     * @param diagnostics active collector
     * @param upper refused declaration
     * @param upperResource upper file identity
     * @param upperDocument upper document
     * @param upperName declared module name, or {@code null}
     * @param lower refusing declaration
     * @param lowerResource lower file identity
     * @param graph source graph
     * @return whether the diagnostic was enabled and emitted
     */
    static boolean notPermitted(@NotNull final Diagnostics diagnostics,
                                @NotNull final Declaration upper,
                                @NotNull final ResourceId upperResource,
                                @NotNull final XiniDocument upperDocument,
                                @Nullable final ModuleName upperName,
                                @NotNull final Declaration lower,
                                @NotNull final ResourceId lowerResource,
                                @NotNull final XiniSourceGraph graph) {
        if (!diagnostics.isEnabled(XiniOverrideCodes.NOT_PERMITTED, upper.keySpan())) {
            return false;
        }
        final Arg file = upperName == null
                ? Arg.path("file", ModelReports.boundedFileName(upperDocument.unit().name()))
                : Arg.code("file", ModelReports.bounded(upperName.text()));
        final String overridingFile = upperName == null
                ? ModelReports.boundedFileName(upperDocument.unit().name())
                : ModelReports.bounded(upperName.text());
        final String permittedFile = ModelReports.bounded(
                lower.effectiveModifiers().openTargets().getFirst().text());
        final String permittedLabel = lower.effectiveModifiers().openTargets().size() == 1
                ? "only \"" + permittedFile + "\" is permitted here" : "restricted grant written here";
        final Span lowerSite = Objects.requireNonNullElse(
                lower.effectiveModifiers().site(XiniModifier.OPEN), lower.keySpan());
        final Diagnostic.Builder builder = Diagnostic.builder(XiniOverrideCodes.NOT_PERMITTED,
                        XiniOverrideCodes.NOT_PERMITTED.message(file,
                                Arg.code("path", ModelReports.bounded(upper.path().toString()))))
                .primary(upper.keySpan(), "override from the file named \"" + overridingFile + "\"")
                .secondary(lowerSite, permittedLabel);
        ModelReports.enteringNote(builder, upperResource, graph);
        ModelReports.enteringNote(builder, lowerResource, graph);
        diagnostics.emit(builder.build());
        return true;
    }

    /**
     * Reports an accepted explicit override of a file outside the viewer's include closure.
     *
     * @param diagnostics active collector
     * @param upper overriding declaration
     * @param upperResource upper file identity
     * @param upperFile upper file display name
     * @param lower overridden declaration
     * @param lowerResource lower file identity
     * @param lowerFile lower file display name
     * @param graph source graph
     * @return whether the diagnostic was enabled and emitted
     */
    static boolean siblingOverride(@NotNull final Diagnostics diagnostics,
                                   @NotNull final Declaration upper,
                                   @NotNull final ResourceId upperResource,
                                   @NotNull final String upperFile,
                                   @NotNull final Declaration lower,
                                   @NotNull final ResourceId lowerResource,
                                   @NotNull final String lowerFile,
                                   @NotNull final XiniSourceGraph graph) {
        if (!diagnostics.isEnabled(XiniOverrideCodes.SIBLING_OVERRIDE, upper.keySpan())) {
            return false;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniOverrideCodes.SIBLING_OVERRIDE,
                        XiniOverrideCodes.SIBLING_OVERRIDE.message(
                                Arg.path("file", ModelReports.boundedFileName(upperFile)),
                                Arg.path("other", ModelReports.boundedFileName(lowerFile))))
                .primary(upper.keySpan(), "explicit override here")
                .secondary(lower.keySpan(), "sibling definition here");
        ModelReports.enteringNote(builder, upperResource, graph);
        ModelReports.enteringNote(builder, lowerResource, graph);
        final Diagnostic.Builder _ = builder.help("include the defining file from the overriding file");
        diagnostics.emit(builder.build());
        return true;
    }

    /**
     * Reports an accepted override of a deprecated lower definition.
     *
     * @param diagnostics active collector
     * @param upper overriding declaration
     * @param upperResource upper file identity
     * @param lower deprecated declaration
     * @param lowerResource lower file identity
     * @param message bounded deprecation message
     * @param graph source graph
     * @return whether the diagnostic was enabled and emitted
     */
    static boolean deprecatedOverride(@NotNull final Diagnostics diagnostics,
                                      @NotNull final Declaration upper,
                                      @NotNull final ResourceId upperResource,
                                      @NotNull final Declaration lower,
                                      @NotNull final ResourceId lowerResource,
                                      @NotNull final String message,
                                      @NotNull final XiniSourceGraph graph) {
        if (!diagnostics.isEnabled(XiniModifierCodes.DEPRECATED_OVERRIDE, upper.keySpan())) {
            return false;
        }
        final Span lowerSite = Objects.requireNonNullElse(
                lower.effectiveModifiers().site(XiniModifier.DEPRECATED), lower.keySpan());
        final Diagnostic.Builder builder = Diagnostic.builder(XiniModifierCodes.DEPRECATED_OVERRIDE,
                        XiniModifierCodes.DEPRECATED_OVERRIDE.message(
                                Arg.code("path", ModelReports.bounded(upper.path().toString())),
                                Arg.text("message", ModelReports.bounded(message))))
                .primary(upper.keySpan(), "override here")
                .secondary(lowerSite, "deprecated here")
                .tag(DiagnosticTag.DEPRECATED);
        ModelReports.enteringNote(builder, upperResource, graph);
        ModelReports.enteringNote(builder, lowerResource, graph);
        diagnostics.emit(builder.build());
        return true;
    }

    /**
     * Reports an accepted data override that omits a written override condition.
     *
     * @param diagnostics active collector
     * @param upper overriding declaration
     * @return whether the diagnostic was enabled and emitted
     */
    static boolean implicitOverride(@NotNull final Diagnostics diagnostics,
                                    @NotNull final Declaration upper) {
        if (!diagnostics.isEnabled(XiniModifierCodes.IMPLICIT_OVERRIDE, upper.keySpan())) {
            return false;
        }
        diagnostics.emit(Diagnostic.builder(XiniModifierCodes.IMPLICIT_OVERRIDE,
                        XiniModifierCodes.IMPLICIT_OVERRIDE.message(
                                Arg.code("path", ModelReports.bounded(upper.path().toString()))))
                .primary(upper.keySpan(), null)
                .suggest(override(upper)).build());
        return true;
    }

    /**
     * Builds the change that writes {@code override} in front of a declaration.
     *
     * @param declaration the declaration
     * @return the change, which puts the word before the first modifier
     * @since 0.2.0
     */
    @NotNull
    private static Suggestion override(@NotNull final Declaration declaration) {
        int start = declaration.keySpan().start();
        for (final XiniModifier modifier : declaration.modifiers().asSet()) {
            final Span site = declaration.modifiers().site(modifier);
            // a modifier of the section stands in its header
            if (site != null && site.start() < start && declaration.span().contains(site)) {
                start = site.start();
            }
        }
        return TextFixes.likely("Add `override`",
                TextEdit.insert(declaration.keySpan().unit(), start, "override "));
    }

    /**
     * Reports one standing required declaration left without a higher value.
     *
     * @param diagnostics active collector
     * @param declaration unfulfilled declaration
     * @param declaringResource declaring file identity
     * @param graph source graph
     * @return whether the diagnostic was enabled and emitted
     */
    static boolean requiredUnfulfilled(@NotNull final Diagnostics diagnostics,
                                       @NotNull final Declaration declaration,
                                       @NotNull final ResourceId declaringResource,
                                       @NotNull final XiniSourceGraph graph) {
        if (!diagnostics.isEnabled(XiniModifierCodes.REQUIRED_UNFULFILLED, declaration.keySpan())) {
            return false;
        }
        final XiniDocument root = graph.documents().getLast();
        final Diagnostic.Builder builder = Diagnostic.builder(XiniModifierCodes.REQUIRED_UNFULFILLED,
                        XiniModifierCodes.REQUIRED_UNFULFILLED.message(
                                Arg.code("path", ModelReports.bounded(declaration.path().toString()))))
                .primary(declaration.keySpan(), null)
                .note("load root is " + ModelReports.boundedFileName(root.unit().name()));
        ModelReports.enteringNote(builder, declaringResource, graph);
        diagnostics.emit(builder.build());
        return true;
    }

    /**
     * Reports a section-level override condition without a lower public occurrence in its subtree.
     *
     * @param diagnostics active collector
     * @param section offending section declaration
     * @param graph source graph
     * @param rank rank of the file that holds the section
     * @return whether the diagnostic was enabled and emitted
     */
    public static boolean sectionOverridesNothing(@NotNull final Diagnostics diagnostics,
                                                  @NotNull final SectionDeclaration section,
                                                  @NotNull final XiniSourceGraph graph, final int rank) {
        final Span primary = site(section, XiniModifier.OVERRIDE);
        if (!diagnostics.isEnabled(XiniOverrideCodes.OVERRIDES_NOTHING, primary)) {
            return false;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniOverrideCodes.OVERRIDES_NOTHING,
                        XiniOverrideCodes.OVERRIDES_NOTHING.message(
                                Arg.code("path", ModelReports.bounded(section.path().toString()))))
                .primary(primary, null);
        withoutOverride(builder, primary, graph, rank);
        diagnostics.emit(builder.build());
        return true;
    }

    /**
     * Reports a section-level required condition without a higher public value in its subtree.
     *
     * @param diagnostics active collector
     * @param section unfulfilled section declaration
     * @param graph source graph
     * @return whether the diagnostic was enabled and emitted
     */
    public static boolean sectionRequiredUnfulfilled(@NotNull final Diagnostics diagnostics,
                                              @NotNull final SectionDeclaration section,
                                              @NotNull final XiniSourceGraph graph) {
        final Span primary = site(section, XiniModifier.REQUIRED);
        if (!diagnostics.isEnabled(XiniModifierCodes.REQUIRED_UNFULFILLED, primary)) {
            return false;
        }
        final XiniDocument root = graph.documents().getLast();
        final Diagnostic diagnostic = Diagnostic.builder(XiniModifierCodes.REQUIRED_UNFULFILLED,
                        XiniModifierCodes.REQUIRED_UNFULFILLED.message(
                                Arg.code("path", ModelReports.bounded(section.path().toString()))))
                .primary(primary, null)
                .note("load root is " + ModelReports.boundedFileName(root.unit().name()))
                .build();
        diagnostics.emit(diagnostic);
        return true;
    }

    /**
     * Reports a local key that collides with a public key visible from its file.
     *
     * @param diagnostics active collector
     * @param local local declaration
     * @param localResource local file identity
     * @param visible visible public declaration
     * @param visibleResource visible file identity
     * @param visibleFile visible file display name
     * @param graph source graph
     * @return whether the diagnostic was enabled and emitted
     */
    public static boolean localHides(@NotNull final Diagnostics diagnostics, @NotNull final Declaration local,
                              @NotNull final ResourceId localResource,
                              @NotNull final Declaration visible,
                              @NotNull final ResourceId visibleResource,
                              @NotNull final String visibleFile,
                              @NotNull final XiniSourceGraph graph) {
        if (!diagnostics.isEnabled(XiniOverrideCodes.LOCAL_HIDES_KEY, local.keySpan())) {
            return false;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniOverrideCodes.LOCAL_HIDES_KEY,
                        XiniOverrideCodes.LOCAL_HIDES_KEY.message(
                                Arg.code("path", ModelReports.bounded(local.path().toString())),
                                Arg.path("file", ModelReports.boundedFileName(visibleFile))))
                .primary(local.keySpan(), "local key here")
                .secondary(visible.keySpan(), "visible key here");
        ModelReports.enteringNote(builder, localResource, graph);
        ModelReports.enteringNote(builder, visibleResource, graph);
        diagnostics.emit(builder.build());
        return true;
    }

    /**
     * Returns a written section modifier site with a stable fallback.
     *
     * @param section section declaration
     * @param modifier expected written modifier
     * @return retained modifier site or section path span
     */
    @NotNull
    private static Span site(@NotNull final SectionDeclaration section,
                             @NotNull final XiniModifier modifier) {
        return Objects.requireNonNullElse(section.modifiers().site(modifier), section.pathSpan());
    }

    /**
     * Returns a resource identity at one graph rank.
     *
     * @param graph source graph
     * @param rank valid document rank
     * @return canonical identity
     */
    @NotNull
    public static ResourceId resource(@NotNull final XiniSourceGraph graph, final int rank) {
        return Objects.requireNonNull(graph.documents().get(rank).image(), "loaded image").resource();
    }

    /**
     * Returns the display name at one graph rank.
     *
     * @param graph source graph
     * @param rank valid document rank
     * @return source-unit display name
     */
    @NotNull
    public static String file(@NotNull final XiniSourceGraph graph, final int rank) {
        return graph.documents().get(rank).unit().name();
    }

    /**
     * Returns the parent path, using the root for a one-segment path.
     *
     * @param path non-root key path
     * @return parent path
     */
    @NotNull
    static XiniPath parent(@NotNull final XiniPath path) {
        return Objects.requireNonNull(path.parent(), "non-root path parent");
    }
}
