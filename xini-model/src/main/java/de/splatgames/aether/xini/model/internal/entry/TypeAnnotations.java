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
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.diagnostic.XiniTypeCodes;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.ModuleTable;
import de.splatgames.aether.xini.model.internal.quantity.NameableQuantities;
import de.splatgames.aether.xini.model.type.AnnotationNames;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.type.TypeRef;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniTypeSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.entry.TypeAnnotationView;
import de.splatgames.aether.xini.syntax.view.entry.TypeReferenceView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiPredicate;
import java.util.function.Supplier;
import java.util.stream.Stream;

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
     * First minor version of the language in which the types of a file come before {@code List} and {@code Map}.
     *
     * @since 0.2.0
     */
    public static final int RANKED_SINCE = 1;

    /**
     * Types of the library that only scripts can name.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final Set<String> SCRIPT_TYPES = Set.of("never", "Result", "Section", "Value");

    /**
     * Types of the library that a key can have.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final List<String> LIBRARY_TYPES =
            Stream.concat(XiniType.builtInNames().stream(), Stream.of("List", "Map")).distinct().toList();

    /**
     * Longest type that a help writes out.
     *
     * @since 0.2.0
     */
    private static final int MAX_HELP_TYPE = 60;

    /**
     * Prevents construction of the stateless translator.
     */
    private TypeAnnotations() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads one optional annotation and performs generic-arity validation.
     *
     * <p>From minor version {@value #RANKED_SINCE} on, a type that the file declares or imports comes before
     * {@code List} and {@code Map}, and {@code xini.prelude::} names the built-in types. The retained reference says
     * what was meant and not how it was written: an import is retained as the qualified name of its target.
     *
     * @param entry parsed entry
     * @param minor minor version of the language that the file uses
     * @param names names of the file, asked only from minor version {@value #RANKED_SINCE} on or for a name with type
     *         arguments, and only for a name that is no primitive type
     * @param exported tells for a module and a normalized name whether a file that this one sees exports the type;
     *         asked only for a path with type arguments
     * @param diagnostics active collector
     * @param sourceName display name of the document containing the annotation
     * @return span, usable reference and report count
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Reading read(@NotNull final EntryView entry, final int minor,
                        @NotNull final Supplier<AnnotationNames> names,
                        @NotNull final BiPredicate<String, String> exported, @NotNull final Diagnostics diagnostics,
                        @NotNull final String sourceName) {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(names, "names");
        Objects.requireNonNull(exported, "exported");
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
        stack.addLast(new ReadFrame(root, null));
        while (!stack.isEmpty()) {
            final ReadFrame frame = stack.removeLast();
            final TypeReferenceView view = frame.view();
            if (frame.meaning() == null) {
                final AnnotationNames.Meaning meaning = meaning(view, minor, names);
                if (AnnotationNames.PRELUDE.equals(meaning.module()) && minor < RANKED_SINCE
                        && !view.qualifier().isEmpty()) {
                    reportVersion(view, meaning, minor, diagnostics);
                    return new Reading(typeSpan, null, 1);
                }
                if (isUnknownWithArguments(view, meaning, names)) {
                    reportUnknown(view, minor, names, diagnostics);
                    return new Reading(typeSpan, null, 1);
                }
                // resolving the path says what is wrong with it, and its arguments do not matter then
                final String expected = isUnknownPathWithArguments(view, meaning, exported) ? null
                        : arityExpectation(view, meaning);
                if (expected != null) {
                    reportArity(root, view, meaning, expected, minor, names, diagnostics);
                    return new Reading(typeSpan, null, 1);
                }
                stack.addLast(new ReadFrame(view, meaning));
                if (constructor(meaning) != 0) {
                    final List<TypeReferenceView> arguments = view.arguments();
                    for (int index = arguments.size() - 1; index >= 0; index--) {
                        stack.addLast(new ReadFrame(arguments.get(index), null));
                    }
                }
                continue;
            }
            try {
                final TypeRef reference = build(view, frame.meaning(), built);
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
     * <p>A bare name is looked up among the built-in types, then among the quantity types of the annotating file and of
     * the other files of its module, then through the resolver. A qualified name {@code module::Name} is looked up
     * among the {@code pub} quantity types of the files of that module in the annotating file's visible set, and then
     * through the lookup of script types.
     *
     * @param reference retained annotation
     * @param quantities quantity types the annotating file can name
     * @param modules module table of the load, used to explain an ambiguous module name
     * @param types resolver for names declared by scripts
     * @param exported lookup of the types that the scripts of other files export
     * @param typeSpan complete annotation span used for semantic labels
     * @param text text of the annotating file; only a report looks for the wrong name in it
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
                              @NotNull final ExportedTypes exported, @NotNull final Span typeSpan,
                              @NotNull final String text,
                              @NotNull final Diagnostics diagnostics, final int maximumReports) {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(quantities, "quantities");
        Objects.requireNonNull(modules, "modules");
        Objects.requireNonNull(types, "types");
        Objects.requireNonNull(exported, "exported");
        Objects.requireNonNull(typeSpan, "typeSpan");
        Objects.requireNonNull(text, "text");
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
                case NAME -> resolveName(current, current == reference && current.optionalMarks() == 0, quantities,
                        modules, types, exported, typeSpan, text, diagnostics,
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
     * Finds what one written name means in its file.
     *
     * @param view syntactic reference
     * @param minor minor version of the language that the file uses
     * @param names names of the file
     * @return the meaning; a type without a module is looked up as written
     * @since 0.2.0
     */
    @NotNull
    private static AnnotationNames.Meaning meaning(@NotNull final TypeReferenceView view, final int minor,
                                                   @NotNull final Supplier<AnnotationNames> names) {
        final String name = Objects.requireNonNull(view.name(), "name");
        if (!view.qualifier().isEmpty()) {
            final StringBuilder module = new StringBuilder();
            for (final SyntaxToken part : view.qualifier()) {
                if (!module.isEmpty()) {
                    module.append('.');
                }
                module.append(part.text());
            }
            return new AnnotationNames.Meaning(module.toString(), name);
        }
        return unqualified(name, minor, names);
    }

    /**
     * Finds what a name without a module means in a file.
     *
     * @param name the written name
     * @param minor minor version of the language that the file uses
     * @param names names of the file
     * @return the meaning; a type without a module is looked up as written
     * @since 0.2.0
     */
    @NotNull
    private static AnnotationNames.Meaning unqualified(@NotNull final String name, final int minor,
                                                       @NotNull final Supplier<AnnotationNames> names) {
        if (XiniType.builtIn(name) != null) {
            return new AnnotationNames.Meaning(null, name);
        }
        final AnnotationNames.Meaning own = minor < RANKED_SINCE ? null
                : names.get().find(Normalizer.normalize(name, Normalizer.Form.NFC));
        if (own != null) {
            return own.module() == null ? new AnnotationNames.Meaning(null, name) : own;
        }
        return new AnnotationNames.Meaning("List".equals(name) || "Map".equals(name)
                ? AnnotationNames.PRELUDE : null, name);
    }

    /**
     * Returns the number of type arguments that a built-in type constructor takes.
     *
     * @param meaning meaning of the name
     * @return one for {@code List}, two for {@code Map}, zero for any other type
     * @since 0.2.0
     */
    private static int constructor(@NotNull final AnnotationNames.Meaning meaning) {
        if (!AnnotationNames.PRELUDE.equals(meaning.module())) {
            return 0;
        }
        return "List".equals(meaning.name()) ? 1 : "Map".equals(meaning.name()) ? 2 : 0;
    }

    /**
     * Returns a fixed arity expectation when a syntactic reference cannot become a {@link TypeRef}.
     *
     * @param view syntactic reference
     * @param meaning meaning of its name
     * @return what the type takes, to follow its name in the message, or {@code null}
     */
    @Nullable
    private static String arityExpectation(@NotNull final TypeReferenceView view,
                                           @NotNull final AnnotationNames.Meaning meaning) {
        final int size = view.arguments().size();
        return switch (constructor(meaning)) {
            case 1 -> view.hasArguments() && size == 1 ? null : "takes one type, such as `List<int>`";
            case 2 -> view.hasArguments() && size == 2 ? null : "takes two types, such as `Map<string, int>`";
            // a name that the library does not have is reported as unknown, whatever arguments it has
            default -> view.hasArguments() && (!AnnotationNames.PRELUDE.equals(meaning.module())
                    || XiniType.builtIn(meaning.name()) != null) ? "takes no types in `<` `>`" : null;
        };
    }

    /**
     * Tells whether a name with type arguments names no type at all.
     *
     * <p>Another spelling of a list or a map counts as known, because its own report writes out the type.
     *
     * @param view syntactic reference
     * @param meaning meaning of its name
     * @param names names of the file
     * @return whether neither the language nor the file has a type of this name
     * @since 0.2.0
     */
    private static boolean isUnknownWithArguments(@NotNull final TypeReferenceView view,
                                                  @NotNull final AnnotationNames.Meaning meaning,
                                                  @NotNull final Supplier<AnnotationNames> names) {
        return view.hasArguments() && meaning.module() == null && XiniType.builtIn(meaning.name()) == null
                && collectionName(meaning.name()) == null
                && names.get().find(Normalizer.normalize(meaning.name(), Normalizer.Form.NFC)) == null;
    }

    /**
     * Tells whether a written path with type arguments leads to no type.
     *
     * @param view syntactic reference
     * @param meaning meaning of its name
     * @param exported tells for a module and a normalized name whether a file that this one sees exports the type
     * @return whether the file sees no module of this name, or the module has no public type of the name
     * @since 0.2.0
     */
    private static boolean isUnknownPathWithArguments(@NotNull final TypeReferenceView view,
                                                      @NotNull final AnnotationNames.Meaning meaning,
                                                      @NotNull final BiPredicate<String, String> exported) {
        final String module = meaning.module();
        return view.hasArguments() && !view.qualifier().isEmpty() && module != null
                && !AnnotationNames.PRELUDE.equals(module)
                && !exported.test(module, Normalizer.normalize(meaning.name(), Normalizer.Form.NFC));
    }

    /**
     * Reports an unknown name with type arguments, and offers the type with arguments that is spelled much like it.
     *
     * @param view syntactic reference
     * @param minor minor version of the language that the file uses
     * @param names names of the file
     * @param diagnostics active collector
     * @since 0.2.0
     */
    @SuppressWarnings("CheckReturnValue")
    private static void reportUnknown(@NotNull final TypeReferenceView view, final int minor,
                                      @NotNull final Supplier<AnnotationNames> names,
                                      @NotNull final Diagnostics diagnostics) {
        final SyntaxToken token = Objects.requireNonNull(view.nameToken(), "nameToken");
        final Diagnostic.Builder builder = Diagnostic.builder(XiniTypeCodes.UNKNOWN_TYPE,
                XiniTypeCodes.UNKNOWN_TYPE.message(Arg.type("name", ModelReports.bounded(token.text()))))
                .primary(token.span(), null);
        final List<String> near = TextFixes.nearest(token.text(), List.of("List", "Map"));
        if (!near.isEmpty() && view.arguments().size() == ("List".equals(near.getFirst()) ? 1 : 2)
                && AnnotationNames.PRELUDE.equals(unqualified(near.getFirst(), minor, names).module())) {
            builder.help("did you mean `" + near.getFirst() + "`?")
                    .suggest(TextFixes.likely("Change to `" + near.getFirst() + "`",
                            TextEdit.replace(token.span(), near.getFirst())));
        }
        diagnostics.emit(builder.build());
    }

    /**
     * Reports wrong type arguments, and says how to reach the built-in type that a type of the file hides.
     *
     * @param root whole type of the annotation
     * @param view syntactic reference in it with the wrong arguments
     * @param meaning meaning of its name
     * @param expected what the type takes, to follow its name in the message
     * @param minor minor version of the language that the file uses
     * @param names names of the file
     * @param diagnostics active collector
     * @since 0.2.0
     */
    @SuppressWarnings("CheckReturnValue")
    private static void reportArity(@NotNull final TypeReferenceView root, @NotNull final TypeReferenceView view,
                                    @NotNull final AnnotationNames.Meaning meaning, @NotNull final String expected,
                                    final int minor, @NotNull final Supplier<AnnotationNames> names,
                                    @NotNull final Diagnostics diagnostics) {
        final SyntaxToken token = Objects.requireNonNull(view.nameToken(), "nameToken");
        final String name = token.text();
        final Diagnostic.Builder builder = Diagnostic.builder(XiniTypeSyntaxCodes.MALFORMED_TYPE,
                XiniTypeSyntaxCodes.MALFORMED_TYPE.message(Arg.text("problem",
                        "`" + ModelReports.bounded(name) + "` " + expected))).primary(token.span(), null);
        if (view.qualifier().isEmpty() && !AnnotationNames.PRELUDE.equals(meaning.module())
                && ("List".equals(name) || "Map".equals(name))) {
            builder.note("`" + name + "` is a type that this file declares or imports")
                    .help("write `" + AnnotationNames.PRELUDE + "::" + name + "` for the built-in type")
                    .suggest(TextFixes.likely("Change to `" + AnnotationNames.PRELUDE + "::" + name + "`",
                            TextEdit.replace(token.span(), AnnotationNames.PRELUDE + "::" + name)));
        } else {
            final String type = collectionType(view);
            if (type != null && resolves(root, minor < RANKED_SINCE ? AnnotationNames.NONE : names.get())) {
                builder.help("a " + (type.startsWith("List") ? "list" : "map") + " type is written `" + type + "`")
                        .suggest(spelling(view, type));
                diagnostics.emit(builder.build());
                return;
            }
            final String meant = view.qualifier().isEmpty() ? collectionName(name) : null;
            if (meant != null && !meant.equals(name) && view.arguments().size() == ("List".equals(meant) ? 1 : 2)
                    && AnnotationNames.PRELUDE.equals(unqualified(meant, minor, names).module())) {
                final TextEdit edit = TextEdit.replace(token.span(), meant);
                final String title = "Change to `" + meant + "`";
                builder.suggest(meant.equalsIgnoreCase(name) ? TextFixes.certain(title, edit)
                        : TextFixes.likely(title, edit));
            }
        }
        diagnostics.emit(builder.build());
    }

    /**
     * Writes a list or map type as the language spells it.
     *
     * <p>Only a name that means a list or a map in another spelling counts, and only with the number of type arguments
     * that the type takes. The same names inside the arguments are written right as well.
     *
     * @param view reference with type arguments
     * @return the type without a trailing question mark, or {@code null} when the name means something else or the text
     *         is too long for a help
     * @since 0.2.0
     */
    @Nullable
    private static String collectionType(@NotNull final TypeReferenceView view) {
        final String constructor = collectionName(Objects.requireNonNull(view.nameToken(), "nameToken").text());
        if (constructor == null || !view.qualifier().isEmpty()
                || view.arguments().size() != ("List".equals(constructor) ? 1 : 2)) {
            return null;
        }
        final StringBuilder text = new StringBuilder();
        String name = null;
        int depth = 0;
        for (final SyntaxToken token : view.syntax().descendantTokens()) {
            if (token.kind().isTrivia()) {
                continue;
            }
            if (name != null) {
                final String spelled = token.kind() == XiniKind.LT.kind() ? collectionName(name) : null;
                text.append(spelled == null ? name : spelled);
                name = null;
            }
            if (token.kind() == XiniKind.IDENT.kind()) {
                name = token.text();
            } else {
                text.append(token.text()).append(token.kind() == XiniKind.COMMA.kind() ? " " : "");
            }
            if (token.kind() == XiniKind.LT.kind()) {
                depth++;
            } else if (token.kind() == XiniKind.GT.kind() && --depth == 0) {
                break;
            }
            if (text.length() > MAX_HELP_TYPE) {
                return null;
            }
        }
        return text.length() > MAX_HELP_TYPE ? null : text.toString();
    }

    /**
     * Builds the change that spells each list and map in a type as the language does.
     *
     * @param view type whose own name is spelled wrong
     * @param type the type as the change leaves it
     * @return the change, which is certain when only the case of the letters is wrong
     * @since 0.2.0
     */
    @NotNull
    private static Suggestion spelling(@NotNull final TypeReferenceView view, @NotNull final String type) {
        final List<TextEdit> edits = new ArrayList<>();
        final ArrayDeque<TypeReferenceView> open = new ArrayDeque<>();
        open.add(view);
        boolean certain = true;
        String only = type;
        while (!open.isEmpty()) {
            final TypeReferenceView current = open.removeFirst();
            final SyntaxToken token = Objects.requireNonNull(current.nameToken(), "nameToken");
            final String meant = current.hasArguments() ? collectionName(token.text()) : null;
            if (meant != null && !meant.equals(token.text())) {
                edits.add(TextEdit.replace(token.span(), meant));
                certain &= meant.equalsIgnoreCase(token.text());
                only = edits.size() == 1 ? meant : type;
            }
            open.addAll(current.arguments());
        }
        final String title = "Change to `" + only + "`";
        return certain ? TextFixes.certain(title, edits.toArray(TextEdit[]::new))
                : TextFixes.likely(title, edits.toArray(TextEdit[]::new));
    }

    /**
     * Returns whether a type is accepted once its lists and maps are spelled as the language does.
     *
     * <p>Only the built-in types count as known. Whether a type of the file is accepted depends on more than its name,
     * such as whether the scripts of the file run.
     *
     * @param root whole type of an annotation
     * @param names names that the file declares or imports
     * @return whether each name is a built-in type, each list and map has its arguments, each key of a map is a string,
     *         and nothing is optional twice
     * @since 0.2.0
     */
    private static boolean resolves(@NotNull final TypeReferenceView root, @NotNull final AnnotationNames names) {
        final ArrayDeque<TypeReferenceView> open = new ArrayDeque<>();
        open.add(root);
        while (!open.isEmpty()) {
            final TypeReferenceView current = open.removeLast();
            final String name = current.name();
            if (name == null || !current.qualifier().isEmpty() || current.optionalMarks() > 1) {
                return false;
            }
            if (!current.hasArguments()) {
                if (XiniType.builtIn(name) == null) {
                    return false;
                }
                continue;
            }
            final String constructor = collectionName(name);
            final List<TypeReferenceView> arguments = current.arguments();
            if (constructor == null || names.find(constructor) != null
                    || arguments.size() != ("List".equals(constructor) ? 1 : 2)) {
                return false;
            }
            if (arguments.size() == 2) {
                final TypeReferenceView key = arguments.getFirst();
                if (!"string".equals(key.name()) || key.optionalMarks() > 0) {
                    return false;
                }
            }
            open.addAll(arguments);
        }
        return true;
    }

    /**
     * Returns the built-in type constructor that a name of other languages means.
     *
     * @param name name as written
     * @return {@code List} or {@code Map}, or {@code null} when the name means neither
     * @since 0.2.0
     */
    @Nullable
    private static String collectionName(@NotNull final String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "list", "array" -> "List";
            case "map" -> "Map";
            default -> null;
        };
    }

    /**
     * Reports a path of the library in a file of a version that does not have it.
     *
     * @param view syntactic reference
     * @param meaning meaning of its name
     * @param minor minor version of the language that the file uses
     * @param diagnostics active collector
     * @since 0.2.0
     */
    private static void reportVersion(@NotNull final TypeReferenceView view,
                                      @NotNull final AnnotationNames.Meaning meaning, final int minor,
                                      @NotNull final Diagnostics diagnostics) {
        final Span name = Objects.requireNonNull(view.nameToken(), "nameToken").span();
        diagnostics.emit(Diagnostic.builder(XiniSyntaxCodes.NEEDS_VERSION, XiniSyntaxCodes.NEEDS_VERSION.message(
                        Arg.code("member", AnnotationNames.PRELUDE + "::" + ModelReports.bounded(meaning.name())),
                        Arg.text("n", "1." + RANKED_SINCE), Arg.text("m", "1." + minor)))
                .primary(view.qualifier().getFirst().span().cover(name), null)
                .help("raise the header to `#xini 1." + RANKED_SINCE + "`")
                .build());
    }

    /**
     * Builds one reference whose children have already been built.
     *
     * @param view syntactic reference
     * @param meaning meaning of its name
     * @param built child-reference table
     * @return retained reference
     */
    @NotNull
    private static TypeRef build(@NotNull final TypeReferenceView view,
                                 @NotNull final AnnotationNames.Meaning meaning,
                                 @NotNull final Map<Object, TypeRef> built) {
        final String module = meaning.module();
        TypeRef result = switch (constructor(meaning)) {
            case 1 -> TypeRef.listOf(Objects.requireNonNull(
                    built.get(view.arguments().getFirst().syntax()), "element"));
            case 2 -> TypeRef.mapOf(Objects.requireNonNull(built.get(view.arguments().get(0).syntax()), "key"),
                    Objects.requireNonNull(built.get(view.arguments().get(1).syntax()), "value"));
            default -> module == null
                    || AnnotationNames.PRELUDE.equals(module) && XiniType.builtIn(meaning.name()) != null
                    ? TypeRef.named(meaning.name()) : TypeRef.qualified(module, meaning.name());
        };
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
     * @param whole whether the annotation is this name and nothing else
     * @param quantities quantity types the annotating file can name
     * @param modules module table of the load
     * @param types named-type resolver
     * @param exported lookup of the types that the scripts of other files export
     * @param typeSpan annotation span
     * @param text text of the annotating file
     * @param diagnostics active collector
     * @param unknown names already reported
     * @param reports emitted-report counter
     * @param maximumReports maximum diagnostics this resolution may emit
     * @param named receives the declaration of a quantity type that the name resolves to
     * @return resolved valid named or built-in type, or {@code null}
     */
    @Nullable
    @SuppressWarnings("CheckReturnValue")
    private static XiniType resolveName(@NotNull final TypeRef reference, final boolean whole,
                                        @NotNull final NameableQuantities quantities,
                                        @NotNull final ModuleTable modules,
                                        @NotNull final TypeResolver types,
                                        @NotNull final ExportedTypes exported, @NotNull final Span typeSpan,
                                        @NotNull final String text,
                                        @NotNull final Diagnostics diagnostics, @NotNull final Set<String> unknown,
                                        @NotNull final int[] reports, final int maximumReports,
                                        @NotNull final QuantityDeclaration[] named) {
        if (reference.module() != null) {
            return resolveQualified(reference, quantities, modules, exported, typeSpan, text, diagnostics, unknown,
                    reports, maximumReports, named);
        }
        XiniType result = XiniType.builtIn(reference.name());
        if (result == null) {
            final QuantityDeclaration quantity = quantities.local(reference.name());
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
            if (isKeyType(displayed)) {
                final String path = AnnotationNames.PRELUDE + "::" + displayed;
                builder.help("write `" + path + "` for the built-in type");
                change(builder, displayed, List.of(path), true, typeSpan, text);
            } else {
                final List<String> elsewhere = pathsOf(displayed, quantities, exported);
                if (elsewhere.isEmpty()) {
                    final List<String> near = suggestions(displayed);
                    if (!near.isEmpty()) {
                        builder.help("did you mean `" + near.getFirst() + "`?");
                        change(builder, displayed, near, false, typeSpan, text);
                    }
                } else {
                    withPaths(builder, elsewhere, whole ? null : displayed);
                    change(builder, displayed, elsewhere, elsewhere.size() == 1
                            && !hasSimilar(displayed, quantities.own()), typeSpan, text);
                }
            }
            diagnostics.emit(builder.build());
        }
        return null;
    }

    /**
     * Finds a quantity type that a script of any file of a module exports under a name.
     *
     * <p>Every file of a module exports its own items, so the files are asked in the order of the module, the
     * standing file first. Only a required typed type counts; the walk is bounded by the files of the module.
     *
     * @param module module whose files are asked
     * @param name normalized type name
     * @param exported lookup of the types that the scripts of other files export
     * @return the exported quantity type, or {@code null} when no file of the module exports one
     * @since 0.2.0
     */
    @Nullable
    private static XiniType exportedBy(@NotNull final NameableQuantities.Module module, @NotNull final String name,
                                       @NotNull final ExportedTypes exported) {
        for (final QuantityTypes file : module.files()) {
            final XiniType type = exported.find(file.resource(), name);
            if (type != null && type.kind() == XiniValueKind.TYPED && !type.isOptional()) {
                return type;
            }
        }
        return null;
    }

    /**
     * Resolves {@code module::Name} against the public quantity types and script types of the named file.
     *
     * <p>An unknown module, an unknown name and a declaration without {@code pub} are three different reports; a
     * poisoned public declaration resolves to nothing without a second report, as its own diagnostics already say
     * what is wrong.
     *
     * @param reference written qualified name
     * @param quantities quantity types the annotating file can name
     * @param modules module table of the load
     * @param exported lookup of the types that the scripts of other files export
     * @param typeSpan annotation span
     * @param text text of the annotating file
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
                                             @NotNull final ModuleTable modules,
                                             @NotNull final ExportedTypes exported, @NotNull final Span typeSpan,
                                             @NotNull final String text,
                                             @NotNull final Diagnostics diagnostics,
                                             @NotNull final Set<String> unknown, @NotNull final int[] reports,
                                             final int maximumReports,
                                             @NotNull final QuantityDeclaration[] named) {
        final String moduleText = Objects.requireNonNull(reference.module(), "module");
        final String displayed = moduleText + "::" + reference.name();
        final String name = Normalizer.normalize(reference.name(), Normalizer.Form.NFC);
        final ModuleName moduleName = ModuleName.lookup(moduleText);
        final NameableQuantities.Lookup lookup = moduleName == null ? NameableQuantities.Lookup.NoModule.INSTANCE
                : quantities.qualified(moduleName, name);
        if (lookup instanceof final NameableQuantities.Lookup.Found found) {
            named[0] = found.declaration();
            return found.declaration().type();
        }
        if (lookup instanceof final NameableQuantities.Lookup.NoType other) {
            final XiniType type = exportedBy(other.module(), name, exported);
            if (type != null) {
                return type;
            }
        }
        if (unknown.size() >= MAX_UNKNOWN_NAMES || !unknown.add(displayed)) {
            return null;
        }
        if (lookup instanceof final NameableQuantities.Lookup.Private hidden) {
            if (reserve(diagnostics, XiniTypeCodes.QUANTITY_NOT_PUBLIC, typeSpan, reports, maximumReports)) {
                final String file = ModelReports.displayName(hidden.declaration().resource());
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
            if (AnnotationNames.PRELUDE.equals(moduleText)) {
                libraryNotes(builder, name, typeSpan, text);
            } else if (lookup instanceof final NameableQuantities.Lookup.NoType missing) {
                final List<String> near = TextFixes.nearest(name, missing.module().publicNames());
                if (!near.isEmpty()) {
                    builder.help("did you mean `" + ModelReports.bounded(moduleText) + "::"
                            + ModelReports.bounded(near.getFirst()) + "`?");
                    change(builder, displayed, near.stream().map(found -> moduleText + "::" + found).toList(),
                            false, typeSpan, text);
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
     * Offers names in place of a wrong one, wherever the annotation writes it.
     *
     * @param builder open report
     * @param written the wrong name, with its module if the annotation writes one
     * @param names names to offer, equally likely
     * @param certain whether nothing else can have been meant than the one name to offer
     * @param typeSpan annotation span
     * @param text text of the annotating file
     * @since 0.2.0
     */
    @SuppressWarnings("CheckReturnValue")
    private static void change(@NotNull final Diagnostic.Builder builder, @NotNull final String written,
                               @NotNull final List<String> names, final boolean certain,
                               @NotNull final Span typeSpan, @NotNull final String text) {
        if (names.size() > TextFixes.MAX_CHANGES) {
            return;
        }
        final List<Span> places = places(written, typeSpan, text);
        if (places.isEmpty()) {
            return;
        }
        for (final String name : names) {
            final TextEdit[] edits = places.stream().map(place -> TextEdit.replace(place, name))
                    .toArray(TextEdit[]::new);
            final String title = "Change to `" + name + "`";
            builder.suggest(certain ? TextFixes.certain(title, edits) : TextFixes.likely(title, edits));
        }
    }

    /**
     * Reports whether the name of another file's type can be a typing mistake for a type that this file has already.
     *
     * @param name the written name
     * @param own quantity types of this file
     * @return {@code true} if a built-in type or a quantity type of the file is spelled much like it
     * @since 0.2.0
     */
    private static boolean hasSimilar(@NotNull final String name, @NotNull final QuantityTypes own) {
        return !suggestions(name).isEmpty() || !TextFixes.nearest(name, own.declarations().stream()
                .map(QuantityDeclaration::name).toList()).isEmpty();
    }

    /**
     * Finds a name in an annotation.
     *
     * @param written the name, with its module if the annotation writes one
     * @param typeSpan annotation span
     * @param text text of the annotating file
     * @return the spans; empty if the annotation spells the name in another way, as an imported name can be
     * @since 0.2.0
     */
    @NotNull
    private static List<Span> places(@NotNull final String written, @NotNull final Span typeSpan,
                                     @NotNull final String text) {
        final List<Span> places = new ArrayList<>();
        final int end = Math.min(typeSpan.end(), text.length());
        for (int start = text.indexOf(written, typeSpan.start()); start >= 0 && start + written.length() <= end;
             start = text.indexOf(written, start + written.length())) {
            final int behind = start + written.length();
            if ((start == typeSpan.start() || !continuesPath(text.charAt(start - 1)))
                    && (behind == end || !continuesPath(text.charAt(behind)))) {
                places.add(Span.of(typeSpan.unit(), start, behind));
            }
        }
        return places;
    }

    /**
     * Tells whether a character beside a name belongs to the same path.
     *
     * @param character the character
     * @return {@code true} for a part of a name and for the separators of a path
     * @since 0.2.0
     */
    private static boolean continuesPath(final char character) {
        return character == ':' || character == '.' || character == '-' || Character.isUnicodeIdentifierPart(character)
                || Character.isSurrogate(character);
    }

    /**
     * Finds the types of included files that have a plain name.
     *
     * @param written the name as written
     * @param quantities quantity types the annotating file can name
     * @param exported lookup of the types that the scripts of other files export
     * @return {@code module::Name} for every file that has the type, sorted
     * @since 0.2.0
     */
    @NotNull
    private static List<String> pathsOf(@NotNull final String written, @NotNull final NameableQuantities quantities,
                                        @NotNull final ExportedTypes exported) {
        final String name = Normalizer.normalize(written, Normalizer.Form.NFC);
        final Set<String> paths = new TreeSet<>();
        for (final NameableQuantities.Module module : quantities.modules()) {
            if (module.contains(quantities.own().resource())) {
                continue;
            }
            if (module.publicNames().contains(name) || exportedBy(module, name, exported) != null) {
                paths.add(module.name().text() + "::" + name);
            }
        }
        return List.copyOf(paths);
    }

    /**
     * Offers the paths of a type, unless there are so many that none is more likely than the others.
     *
     * @param builder open report
     * @param paths one or more paths of the type
     * @param part the written name when it is only a part of the underlined annotation, else {@code null}
     * @return the report, with a help for one or two paths
     * @since 0.2.0
     */
    @NotNull
    private static Diagnostic.Builder withPaths(@NotNull final Diagnostic.Builder builder,
                                                @NotNull final List<String> paths, @Nullable final String part) {
        if (paths.size() > TextFixes.MAX_CHANGES) {
            return builder;
        }
        final String second = paths.size() > 1 ? " or `" + ModelReports.bounded(paths.getLast()) + "`" : "";
        return builder.help("write `" + ModelReports.bounded(paths.getFirst()) + "`" + second
                + (part == null ? "" : " for `" + ModelReports.bounded(part) + "`"));
    }

    /**
     * Tells whether a plain name is one of the two built-in types that a key can have and that a type of the file may
     * hide: such a name reaches the report of an unknown type only when the file has a type of its own with it.
     *
     * @param name written name
     * @return {@code true} for {@code List} and {@code Map}
     * @since 0.2.0
     */
    private static boolean isKeyType(@NotNull final String name) {
        return "List".equals(name) || "Map".equals(name);
    }

    /**
     * Explains why a member of the library names no type of a key.
     *
     * @param builder open report
     * @param name normalized name of the member
     * @param typeSpan annotation span
     * @param text text of the annotating file
     * @since 0.2.0
     */
    @SuppressWarnings("CheckReturnValue")
    private static void libraryNotes(@NotNull final Diagnostic.Builder builder, @NotNull final String name,
                                     @NotNull final Span typeSpan, @NotNull final String text) {
        if ("Option".equals(name)) {
            builder.help("write `T?` for an optional type");
            return;
        }
        if (SCRIPT_TYPES.contains(name)) {
            builder.note("`" + name + "` is a type of scripts; the value of a key cannot have it");
            return;
        }
        final List<String> near = TextFixes.nearest(name, LIBRARY_TYPES);
        if (!near.isEmpty()) {
            builder.help("did you mean `" + AnnotationNames.PRELUDE + "::" + near.getFirst() + "`?");
            change(builder, AnnotationNames.PRELUDE + "::" + name,
                    near.stream().map(found -> AnnotationNames.PRELUDE + "::" + found).toList(), false, typeSpan,
                    text);
        }
    }

    /**
     * Finds the closest built-in types, by edit distance or else by the longest prefix.
     *
     * @param name unknown unqualified name
     * @return names that are equally close; empty when none is close
     * @since 0.2.0
     */
    @NotNull
    private static List<String> suggestions(@NotNull final String name) {
        final List<String> near = TextFixes.nearest(name, XiniType.builtInNames());
        if (!near.isEmpty()) {
            return near;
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
        return best == null ? List.of() : List.of(best);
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
     * Finds the types that the scripts of other files export.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @FunctionalInterface
    public interface ExportedTypes {

        /**
         * Finds one type by the file that declares it.
         *
         * @param file file that declares the type
         * @param name normalized name
         * @return the type, or {@code null} when the file exports none of that name or its scripts do not run
         */
        @Nullable
        XiniType find(@NotNull final ResourceId file, @NotNull final String name);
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
     * @param meaning meaning of the name once the children have been scheduled, or {@code null} before
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ReadFrame(@NotNull TypeReferenceView view, @Nullable AnnotationNames.Meaning meaning) {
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
