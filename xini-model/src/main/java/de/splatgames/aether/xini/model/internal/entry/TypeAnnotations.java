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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.EditDistance;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.diagnostic.XiniTypeCodes;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.internal.quantity.NameableQuantities;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.TypeRef;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.syntax.diagnostic.XiniTypeSyntaxCodes;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.entry.TypeAnnotationView;
import de.splatgames.aether.xini.syntax.view.entry.TypeReferenceView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Translates syntactic type annotations to retained references and resolved model types.
 *
 * <p>Both translations are iterative and bounded by the syntax and reference depth limits. Malformed input is reported
 * and represented by a null reference or type rather than thrown to the query provider.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TypeAnnotations {

    /**
     * Maximum distinct unknown names reported for one annotation.
     */
    private static final int MAX_UNKNOWN_NAMES = 4;

    /**
     * Prevents construction of the stateless translator.
     */
    private TypeAnnotations() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads one optional annotation and performs generic-arity validation.
     *
     * @param entry parsed entry
     * @param diagnostics active collector
     * @param sourceName display name of the document containing the annotation
     * @return span, usable reference and report count
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Reading read(@NotNull final EntryView entry, @NotNull final Diagnostics diagnostics,
                        @NotNull final String sourceName) {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(sourceName, "sourceName");
        final TypeAnnotationView annotation = entry.type();
        if (annotation == null) {
            return new Reading(null, null, 0);
        }
        final TypeReferenceView root = annotation.type();
        final Span typeSpan = root == null ? annotation.syntax().span() : root.syntax().span();
        if (!annotation.isWellFormed() || root == null) {
            return new Reading(typeSpan, null, 0);
        }

        final ArrayDeque<ReadFrame> stack = new ArrayDeque<>();
        final Map<Object, TypeRef> built = new HashMap<>();
        stack.addLast(new ReadFrame(root, false));
        while (!stack.isEmpty()) {
            final ReadFrame frame = stack.removeLast();
            final TypeReferenceView view = frame.view();
            if (!frame.visited()) {
                final String expected = arityExpectation(view);
                if (expected != null) {
                    final SyntaxToken name = Objects.requireNonNull(view.nameToken(), "nameToken");
                    diagnostics.report(XiniTypeSyntaxCodes.MALFORMED_TYPE, name.span(), Arg.text("expected", expected));
                    return new Reading(typeSpan, null, 1);
                }
                stack.addLast(new ReadFrame(view, true));
                final List<TypeReferenceView> arguments = view.arguments();
                for (int index = arguments.size() - 1; index >= 0; index--) {
                    stack.addLast(new ReadFrame(arguments.get(index), false));
                }
                continue;
            }
            try {
                final TypeRef reference = build(view, built);
                built.put(view.syntax(), reference);
            } catch (final IllegalArgumentException exceeded) {
                ModelReports.limit(diagnostics, typeSpan, sourceName, TypeRef.MAX_TEXT_LENGTH,
                        "type annotation characters", null);
                return new Reading(typeSpan, null, 1);
            }
        }
        return new Reading(typeSpan, Objects.requireNonNull(built.get(root.syntax()), "root reference"), 0);
    }

    /**
     * Resolves one retained reference and reports semantic annotation errors.
     *
     * <p>A bare name is looked up among the built-in types, then among the quantity types of the annotating file, then
     * through the resolver. A qualified name {@code module::Name} is looked up only among the {@code pub} quantity
     * types of the uniquely named file in the annotating file's visible set; it never reaches the resolver.
     *
     * @param reference retained annotation
     * @param quantities quantity types the annotating file can name
     * @param modules module table of the load, used to explain an ambiguous module name
     * @param types resolver for names declared by scripts
     * @param typeSpan complete annotation span used for semantic labels
     * @param diagnostics active collector
     * @param maximumReports maximum diagnostics this resolution may emit
     * @return resolved type including optionality, the declaration of the quantity type it names and its
     *         emitted-report count
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code maximumReports} is negative
     */
    @NotNull
    public static Resolution resolve(@NotNull final TypeRef reference, @NotNull final NameableQuantities quantities,
                              @NotNull final ModuleTable modules, @NotNull final TypeResolver types,
                              @NotNull final Span typeSpan, @NotNull final Diagnostics diagnostics,
                              final int maximumReports) {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(quantities, "quantities");
        Objects.requireNonNull(modules, "modules");
        Objects.requireNonNull(types, "types");
        Objects.requireNonNull(typeSpan, "typeSpan");
        Objects.requireNonNull(diagnostics, "diagnostics");
        if (maximumReports < 0) {
            throw new IllegalArgumentException("maximumReports must not be negative: " + maximumReports);
        }
        final ArrayDeque<ResolveFrame> stack = new ArrayDeque<>();
        final Map<TypeRef, XiniType> resolved = new HashMap<>();
        final Set<String> unknown = new HashSet<>();
        final int[] reports = {0};
        final QuantityDeclaration[] named = {null};
        boolean invalid = false;
        boolean nestedOptionalReported = false;
        boolean mapKeyReported = false;
        stack.addLast(new ResolveFrame(reference, false));
        while (!stack.isEmpty()) {
            final ResolveFrame frame = stack.removeLast();
            final TypeRef current = frame.reference();
            if (!frame.visited()) {
                if (current.optionalMarks() == 2 && !nestedOptionalReported) {
                    if (reserve(diagnostics, XiniTypeCodes.NESTED_OPTIONAL, typeSpan, reports, maximumReports)) {
                        diagnostics.report(XiniTypeCodes.NESTED_OPTIONAL, typeSpan);
                    }
                    nestedOptionalReported = true;
                    invalid = true;
                }
                stack.addLast(new ResolveFrame(current, true));
                if (current.form() == TypeRef.Form.MAP) {
                    final TypeRef key = current.arguments().getFirst();
                    if (!isStringKey(key) && !mapKeyReported) {
                        if (reserve(diagnostics, XiniTypeCodes.MAP_KEY_NOT_STRING, typeSpan, reports, maximumReports)) {
                            diagnostics.report(XiniTypeCodes.MAP_KEY_NOT_STRING, typeSpan);
                        }
                        mapKeyReported = true;
                        invalid = true;
                    }
                    stack.addLast(new ResolveFrame(current.arguments().get(1), false));
                } else if (current.form() == TypeRef.Form.LIST) {
                    stack.addLast(new ResolveFrame(current.arguments().getFirst(), false));
                }
                continue;
            }
            XiniType type = switch (current.form()) {
                case NAME -> resolveName(current, quantities, modules, types, typeSpan, diagnostics,
                        unknown, reports, maximumReports, named);
                case LIST -> {
                    final XiniType element = resolved.get(current.arguments().getFirst());
                    yield element == null ? null : XiniType.listOf(element);
                }
                case MAP -> {
                    final XiniType value = resolved.get(current.arguments().get(1));
                    yield isStringKey(current.arguments().getFirst()) && value != null ? XiniType.mapOf(value) : null;
                }
            };
            if (type == null) {
                invalid = true;
            } else if (current.optionalMarks() > 0) {
                type = type.optional();
            }
            resolved.put(current, type);
        }
        return invalid ? new Resolution(null, null, reports[0])
                : new Resolution(resolved.get(reference), named[0], reports[0]);
    }

    /**
     * Returns a fixed arity expectation when a syntactic reference cannot become a {@link TypeRef}.
     *
     * @param view syntactic reference
     * @return expected form text, or {@code null}
     */
    @Nullable
    private static String arityExpectation(@NotNull final TypeReferenceView view) {
        final String name = Objects.requireNonNull(view.name(), "name");
        final int size = view.arguments().size();
        if (view.qualifier().isEmpty() && name.equals("List")) {
            return view.hasArguments() && size == 1 ? null : "one type argument for List";
        }
        if (view.qualifier().isEmpty() && name.equals("Map")) {
            return view.hasArguments() && size == 2 ? null : "two type arguments for Map";
        }
        return view.hasArguments() ? "no type arguments" : null;
    }

    /**
     * Builds one reference whose children have already been built.
     *
     * @param view syntactic reference
     * @param built child-reference table
     * @return retained reference
     */
    @NotNull
    private static TypeRef build(@NotNull final TypeReferenceView view, @NotNull final Map<Object, TypeRef> built) {
        final String name = Objects.requireNonNull(view.name(), "name");
        TypeRef result;
        if (name.equals("List") && view.qualifier().isEmpty()) {
            result = TypeRef.listOf(Objects.requireNonNull(built.get(view.arguments().getFirst().syntax()), "element"));
        } else if (name.equals("Map") && view.qualifier().isEmpty()) {
            result = TypeRef.mapOf(Objects.requireNonNull(built.get(view.arguments().get(0).syntax()), "key"),
                    Objects.requireNonNull(built.get(view.arguments().get(1).syntax()), "value"));
        } else if (view.qualifier().isEmpty()) {
            result = TypeRef.named(name);
        } else {
            final StringBuilder module = new StringBuilder();
            for (final SyntaxToken part : view.qualifier()) {
                if (!module.isEmpty()) {
                    module.append('.');
                }
                module.append(part.text());
            }
            result = TypeRef.qualified(module.toString(), name);
        }
        final int marks = Math.min(2, view.optionalMarks());
        for (int index = 0; index < marks; index++) {
            result = result.optional();
        }
        return result;
    }

    /**
     * Tests the exact map-key form supported by the model.
     *
     * @param key written key reference
     * @return whether it is unqualified, unmarked {@code string}
     */
    private static boolean isStringKey(@NotNull final TypeRef key) {
        return key.form() == TypeRef.Form.NAME && key.module() == null && key.name().equals("string")
                && key.optionalMarks() == 0;
    }

    /**
     * Resolves one name and reports an unknown spelling at most once.
     *
     * @param reference written name
     * @param quantities quantity types the annotating file can name
     * @param modules module table of the load
     * @param types named-type resolver
     * @param typeSpan annotation span
     * @param diagnostics active collector
     * @param unknown names already reported
     * @param reports emitted-report counter
     * @param maximumReports maximum diagnostics this resolution may emit
     * @param named receives the declaration of a quantity type that the name resolves to
     * @return resolved valid named or built-in type, or {@code null}
     */
    @Nullable
    private static XiniType resolveName(@NotNull final TypeRef reference,
                                        @NotNull final NameableQuantities quantities,
                                        @NotNull final ModuleTable modules,
                                        @NotNull final TypeResolver types, @NotNull final Span typeSpan,
                                        @NotNull final Diagnostics diagnostics, @NotNull final Set<String> unknown,
                                        @NotNull final int[] reports, final int maximumReports,
                                        @NotNull final QuantityDeclaration[] named) {
        if (reference.module() != null) {
            return resolveQualified(reference, quantities, modules, typeSpan, diagnostics, unknown, reports,
                    maximumReports, named);
        }
        XiniType result = XiniType.builtIn(reference.name());
        if (result == null) {
            final QuantityDeclaration quantity = quantities.own().find(reference.name());
            if (quantity != null) {
                named[0] = quantity;
                return quantity.type();
            }
            result = types.resolve(reference.name());
            if (result != null && (result.kind() != XiniValueKind.TYPED || result.isOptional())) {
                result = null;
            }
        }
        if (result != null) {
            return result;
        }
        final String displayed = reference.name();
        if (unknown.size() < MAX_UNKNOWN_NAMES && unknown.add(displayed)
                && reserve(diagnostics, XiniTypeCodes.UNKNOWN_TYPE, typeSpan, reports, maximumReports)) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniTypeCodes.UNKNOWN_TYPE,
                            XiniTypeCodes.UNKNOWN_TYPE.message(Arg.type("name", ModelReports.bounded(displayed))))
                    .primary(typeSpan, null);
            final String suggestion = suggestion(reference.name());
            final Diagnostic diagnostic = suggestion == null ? builder.build()
                    : builder.help("did you mean `" + suggestion + "`?").build();
            diagnostics.emit(diagnostic);
        }
        return null;
    }

    /**
     * Resolves {@code module::Name} against the public quantity types of the named file.
     *
     * <p>An unknown module, an unknown name and a declaration without {@code pub} are three different reports; a
     * poisoned public declaration resolves to nothing without a second report, as its own diagnostics already say
     * what is wrong. The resolver for script-declared types is never asked.
     *
     * @param reference written qualified name
     * @param quantities quantity types the annotating file can name
     * @param modules module table of the load
     * @param typeSpan annotation span
     * @param diagnostics active collector
     * @param unknown names already reported
     * @param reports emitted-report counter
     * @param maximumReports maximum diagnostics this resolution may emit
     * @param named receives the declaration of the resolved quantity type
     * @return the quantity type, or {@code null}
     */
    @Nullable
    @SuppressWarnings("CheckReturnValue")
    private static XiniType resolveQualified(@NotNull final TypeRef reference,
                                             @NotNull final NameableQuantities quantities,
                                             @NotNull final ModuleTable modules, @NotNull final Span typeSpan,
                                             @NotNull final Diagnostics diagnostics,
                                             @NotNull final Set<String> unknown, @NotNull final int[] reports,
                                             final int maximumReports,
                                             @NotNull final QuantityDeclaration[] named) {
        final String moduleText = Objects.requireNonNull(reference.module(), "module");
        final String displayed = moduleText + "::" + reference.name();
        final String name = Normalizer.normalize(reference.name(), Normalizer.Form.NFC);
        final ModuleName moduleName = ModuleName.check(moduleText) == null ? ModuleName.of(moduleText) : null;
        final NameableQuantities.Lookup lookup = moduleName == null ? NameableQuantities.Lookup.NoModule.INSTANCE
                : quantities.qualified(moduleName, name);
        if (lookup instanceof final NameableQuantities.Lookup.Found found) {
            named[0] = found.declaration();
            return found.declaration().type();
        }
        if (unknown.size() >= MAX_UNKNOWN_NAMES || !unknown.add(displayed)) {
            return null;
        }
        if (lookup instanceof final NameableQuantities.Lookup.Private hidden) {
            if (reserve(diagnostics, XiniTypeCodes.QUANTITY_NOT_PUBLIC, typeSpan, reports, maximumReports)) {
                final String file = ModelReports.displayName(hidden.module().resource());
                diagnostics.emit(Diagnostic.builder(XiniTypeCodes.QUANTITY_NOT_PUBLIC,
                                XiniTypeCodes.QUANTITY_NOT_PUBLIC.message(
                                        Arg.type("name", ModelReports.bounded(name)),
                                        Arg.code("module", ModelReports.bounded(moduleText))))
                        .primary(typeSpan, null)
                        .secondary(hidden.declaration().nameSpan(), "declared here without `pub`")
                        .help("add `pub` to the declaration in " + file)
                        .build());
            }
            return null;
        }
        if (reserve(diagnostics, XiniTypeCodes.UNKNOWN_TYPE, typeSpan, reports, maximumReports)) {
            final Diagnostic.Builder builder = Diagnostic.builder(XiniTypeCodes.UNKNOWN_TYPE,
                            XiniTypeCodes.UNKNOWN_TYPE.message(Arg.type("name", ModelReports.bounded(displayed))))
                    .primary(typeSpan, null);
            if (lookup instanceof final NameableQuantities.Lookup.NoType missing) {
                final String suggestion = EditDistance.bestMatch(name, missing.module().publicNames());
                if (suggestion != null) {
                    builder.help("did you mean `" + ModelReports.bounded(moduleText) + "::"
                            + ModelReports.bounded(suggestion) + "`?");
                }
            } else if (moduleName != null && modules.isDuplicated(moduleName)) {
                builder.note("`" + ModelReports.bounded(moduleText) + "` names more than one file");
            } else if (moduleName != null) {
                builder.note("no file named `" + ModelReports.bounded(moduleText) + "` is included by this file");
            }
            diagnostics.emit(builder.build());
        }
        return null;
    }

    /**
     * Finds an edit-distance or longest-prefix built-in suggestion.
     *
     * @param name unknown unqualified name
     * @return suggested accepted spelling, or {@code null}
     */
    @Nullable
    private static String suggestion(@NotNull final String name) {
        final String edit = EditDistance.bestMatch(name, XiniType.builtInNames());
        if (edit != null) {
            return edit;
        }
        String best = null;
        int bestLength = -1;
        for (final String candidate : XiniType.builtInNames()) {
            final int prefix = asciiPrefix(name, candidate);
            final int shorter = Math.min(name.length(), candidate.length());
            if (shorter >= 3 && prefix == shorter && shorter > bestLength) {
                best = candidate;
                bestLength = shorter;
            }
        }
        return best;
    }

    /**
     * Counts equal leading ASCII units without Unicode case folding.
     *
     * @param first first text
     * @param second second text
     * @return common folded prefix length
     */
    private static int asciiPrefix(@NotNull final String first, @NotNull final String second) {
        final int limit = Math.min(first.length(), second.length());
        int index = 0;
        while (index < limit && foldAscii(first.charAt(index)) == foldAscii(second.charAt(index))) {
            index++;
        }
        return index;
    }

    /**
     * Folds one uppercase ASCII letter.
     *
     * @param value UTF-16 unit
     * @return lower-case ASCII or the unchanged unit
     */
    private static char foldAscii(final char value) {
        return value >= 'A' && value <= 'Z' ? (char) (value + ('a' - 'A')) : value;
    }

    /**
     * Reserves one enabled diagnostic without exceeding the provider's report allowance.
     *
     * @param diagnostics active collector
     * @param code candidate diagnostic code
     * @param span candidate diagnostic span
     * @param reports emitted-report counter
     * @param maximumReports maximum diagnostics this resolution may emit
     * @return whether the caller may emit the diagnostic
     */
    private static boolean reserve(@NotNull final Diagnostics diagnostics, @NotNull final XiniTypeCodes code,
                                   @NotNull final Span span, @NotNull final int[] reports, final int maximumReports) {
        if (reports[0] >= maximumReports || !diagnostics.isEnabled(code, span)) {
            return false;
        }
        reports[0]++;
        return true;
    }

    /**
     * Carries a resolved type and the diagnostics emitted while resolving it.
     *
     * @param type resolved type including optionality, or {@code null} after an error
     * @param quantity declaration of the quantity type the annotation names at any depth, or {@code null} when it
     *         names none or is invalid
     * @param reports number of diagnostics emitted
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Resolution(@Nullable XiniType type, @Nullable QuantityDeclaration quantity, int reports) {
    }

    /**
     * Carries one annotation-reading result.
     *
     * @param typeSpan written annotation reference span
     * @param typeRef usable retained reference
     * @param reported number of diagnostics emitted
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Reading(@Nullable Span typeSpan, @Nullable TypeRef typeRef, int reported) {
    }

    /**
     * Marks a syntax reference before or after its children.
     *
     * @param view reference view
     * @param visited whether children have been visited
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ReadFrame(@NotNull TypeReferenceView view, boolean visited) {
    }

    /**
     * Marks a retained reference before or after its children.
     *
     * @param reference retained reference
     * @param visited whether children have been visited
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ResolveFrame(@NotNull TypeRef reference, boolean visited) {
    }
}
