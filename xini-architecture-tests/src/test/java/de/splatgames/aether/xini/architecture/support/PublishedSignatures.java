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

package de.splatgames.aether.xini.architecture.support;

import com.sun.source.tree.AnnotatedTypeTree;
import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeParameterTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.TreeScanner;
import de.splatgames.aether.xini.architecture.support.References.Origin;
import de.splatgames.aether.xini.architecture.support.References.Reference;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Extracts named types from public and protected source signatures without attribution.
 *
 * <p>Annotations and permits clauses are not part of the extracted signature. Unresolved names retain their written
 * spelling so a caller can apply package-specific resolution. The stateless utility is thread-safe and runs in time
 * linear in the compilation unit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PublishedSignatures {

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private PublishedSignatures() {
        throw new AssertionError("no instances");
    }

    /**
     * Extracts published declarations in source pre-order.
     *
     * @param source parsed source to inspect
     * @return fresh immutable signature list
     * @throws NullPointerException if {@code source} is {@code null}
     */
    @NotNull
    public static @Unmodifiable List<Signature> of(@NotNull final ParsedSource source) {
        Objects.requireNonNull(source, "source");
        final Map<String, String> imports = imports(source);
        final List<Signature> result = new ArrayList<>();
        new TreePathScanner<Void, Void>() {
            /*
             * Extracts inheritance and bounds of a published type.
             *
             * @param node type declaration
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitClass(@NotNull final ClassTree node, @Nullable final Void unused) {
                final TreePath path = this.getCurrentPath();
                if (Declarations.isMemberOrTopLevel(path) && Declarations.isPublished(path)) {
                    final List<Tree> trees = new ArrayList<>();
                    if (node.getExtendsClause() != null) {
                        trees.add(node.getExtendsClause());
                    }
                    trees.addAll(node.getImplementsClause());
                    addBounds(node.getTypeParameters(), trees);
                    result.add(signature(node, node, path, trees, imports));
                }
                return super.visitClass(node, null);
            }

            /*
             * Extracts return, parameter, bound and throws types of a published callable.
             *
             * @param node method or constructor declaration
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitMethod(@NotNull final MethodTree node, @Nullable final Void unused) {
                final TreePath path = this.getCurrentPath();
                final TreePath parent = path.getParentPath();
                if (parent != null && parent.getLeaf() instanceof final ClassTree enclosing
                        && Declarations.isPublished(path)) {
                    final List<Tree> trees = new ArrayList<>();
                    if (node.getReturnType() != null) {
                        trees.add(node.getReturnType());
                    }
                    for (final VariableTree parameter : node.getParameters()) {
                        trees.add(parameter.getType());
                    }
                    addBounds(node.getTypeParameters(), trees);
                    trees.addAll(node.getThrows());
                    result.add(signature(node, enclosing, path, trees, imports));
                }
                return super.visitMethod(node, null);
            }

            /*
             * Extracts the type of a published field, enum constant or record component.
             *
             * @param node variable declaration
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitVariable(@NotNull final VariableTree node, @Nullable final Void unused) {
                final TreePath path = this.getCurrentPath();
                final TreePath parent = path.getParentPath();
                if (parent != null && parent.getLeaf() instanceof final ClassTree enclosing
                        && Declarations.isPublished(path)) {
                    result.add(signature(node, enclosing, path, List.of(node.getType()), imports));
                }
                return super.visitVariable(node, null);
            }
        }.scan(source.unit(), null);
        return List.copyOf(result);
    }

    /**
     * Builds the simple-name import map used by parse-only resolution.
     *
     * @param source parsed source
     * @return insertion-ordered import map
     */
    @NotNull
    private static Map<String, String> imports(@NotNull final ParsedSource source) {
        final Map<String, String> result = new LinkedHashMap<>();
        for (final Reference reference : References.collect(source)) {
            if ((reference.origin() == Origin.IMPORT || reference.origin() == Origin.STATIC_IMPORT)
                    && !reference.qualifiedName().endsWith(".*")) {
                result.put(JavaNames.simpleName(reference.qualifiedName()), reference.qualifiedName());
            }
        }
        return result;
    }

    /**
     * Appends type-parameter bounds to a declaration's signature trees.
     *
     * @param parameters declaration type parameters
     * @param trees destination signature trees
     */
    private static void addBounds(@NotNull final List<? extends TypeParameterTree> parameters,
                                  @NotNull final List<Tree> trees) {
        for (final TypeParameterTree parameter : parameters) {
            trees.addAll(parameter.getBounds());
        }
    }

    /**
     * Creates one signature and extracts distinct names from its selected trees.
     *
     * @param declaration published declaration
     * @param enclosing enclosing type
     * @param path declaration path
     * @param trees selected signature subtrees
     * @param imports simple-name import map
     * @return immutable signature description
     */
    @NotNull
    private static Signature signature(@NotNull final Tree declaration, @NotNull final ClassTree enclosing,
                                       @NotNull final TreePath path, @NotNull final List<Tree> trees,
                                       @NotNull final Map<String, String> imports) {
        final Map<String, TypeName> names = new LinkedHashMap<>();
        final TreeScanner<Void, Void> scanner = new TreeScanner<>() {
            /*
             * Records a simple type spelling.
             *
             * @param node identifier tree
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitIdentifier(@NotNull final IdentifierTree node, @Nullable final Void unused) {
                final String written = node.getName().toString();
                names.putIfAbsent(written, new TypeName(written, imports.get(written)));
                return super.visitIdentifier(node, null);
            }

            /*
             * Omits annotations attached to signature types.
             *
             * @param node annotation tree
             * @param unused scanner context
             * @return always {@code null}
             */
            @Override
            @Nullable
            public Void visitAnnotation(@NotNull final AnnotationTree node, @Nullable final Void unused) {
                return null;
            }

            /*
             * Resolves pure qualified chains as one type spelling.
             *
             * @param node member-select tree
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitMemberSelect(@NotNull final MemberSelectTree node, @Nullable final Void unused) {
                final String written = selectName(node);
                if (written == null) {
                    return super.visitMemberSelect(node, null);
                }
                final String packageName = JavaNames.packageOf(written);
                String qualified = null;
                if (!packageName.isEmpty()) {
                    qualified = written;
                } else {
                    final int separator = written.indexOf('.');
                    final String first = separator < 0 ? written : written.substring(0, separator);
                    final String imported = imports.get(first);
                    if (imported != null) {
                        qualified = separator < 0 ? imported : imported + written.substring(separator);
                    }
                }
                names.putIfAbsent(written, new TypeName(written, qualified));
                scanTypeArguments(node.getExpression());
                return null;
            }

            /*
             * Scans generic arguments while the selected outer type remains one name.
             *
             * @param tree selected outer type
             */
            private void scanTypeArguments(@NotNull final Tree tree) {
                final Tree unannotated = tree instanceof final AnnotatedTypeTree annotated
                        ? annotated.getUnderlyingType() : tree;
                if (unannotated instanceof final ParameterizedTypeTree parameterized) {
                    for (final Tree argument : parameterized.getTypeArguments()) {
                        this.scan(argument, null);
                    }
                    scanTypeArguments(parameterized.getType());
                } else if (unannotated instanceof final MemberSelectTree select) {
                    scanTypeArguments(select.getExpression());
                }
            }
        };
        for (final Tree tree : trees) {
            scanner.scan(tree, null);
        }
        return new Signature(declaration, enclosing, path, List.copyOf(names.values()));
    }

    /**
     * Returns the name of a select whose outer type may carry type arguments or annotations.
     *
     * @param select selected type tree
     * @return dotted source spelling, or {@code null} when the outer expression is not a type name
     */
    @Nullable
    private static String selectName(@NotNull final MemberSelectTree select) {
        final String direct = JavaNames.qualifiedName(select);
        if (direct != null) {
            return direct;
        }
        Tree outer = select.getExpression();
        while (outer instanceof final AnnotatedTypeTree annotated) {
            outer = annotated.getUnderlyingType();
        }
        if (outer instanceof final ParameterizedTypeTree parameterized) {
            outer = parameterized.getType();
        }
        final String outerName = JavaNames.qualifiedName(outer);
        return outerName == null ? null : outerName + "." + select.getIdentifier();
    }

    /**
     * Describes a published declaration and the names in its signature.
     *
     * @param declaration source declaration
     * @param enclosing enclosing type, or the declaration itself for a type
     * @param path declaration path
     * @param types distinct names in first-occurrence order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Signature(@NotNull Tree declaration, @NotNull ClassTree enclosing, @NotNull TreePath path,
                            @NotNull @Unmodifiable List<TypeName> types) {

        /**
         * Defensively copies and validates the signature components.
         *
         * @param declaration source declaration
         * @param enclosing enclosing type
         * @param path declaration path
         * @param types extracted names
         * @throws NullPointerException if any component or type is {@code null}
         */
        public Signature {
            Objects.requireNonNull(declaration, "declaration");
            Objects.requireNonNull(enclosing, "enclosing");
            Objects.requireNonNull(path, "path");
            types = List.copyOf(types);
        }

        /**
         * Returns the stable declaration kind and source name.
         *
         * @return human-readable declaration description
         */
        @NotNull
        public String description() {
            return Declarations.describe(this.declaration, this.enclosing);
        }
    }

    /**
     * Couples a source spelling with its parse-only qualified resolution.
     *
     * @param written exact dotted or simple spelling
     * @param qualified resolved name, or {@code null} when attribution is needed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record TypeName(@NotNull String written, @Nullable String qualified) {

        /**
         * Rejects a null source spelling.
         *
         * @param written exact source spelling
         * @param qualified resolved name or {@code null}
         * @throws NullPointerException if {@code written} is {@code null}
         */
        public TypeName {
            Objects.requireNonNull(written, "written");
        }
    }
}
