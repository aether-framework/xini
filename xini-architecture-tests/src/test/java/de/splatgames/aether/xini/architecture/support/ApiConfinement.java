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

import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import de.splatgames.aether.xini.architecture.support.References.Origin;
import de.splatgames.aether.xini.architecture.support.References.Reference;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.Set;

/**
 * Checks source references against package and simple-name confinement rules.
 *
 * <p>The check is parse-only and deliberately recognizes names without compiler attribution. The stateless utility is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ApiConfinement {

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private ApiConfinement() {
        throw new AssertionError("no instances");
    }

    /**
     * Adds one finding per forbidden reference or simple platform type name. {@code java.io.Serial} is an annotation
     * that reaches no file, so it is never a forbidden reference.
     *
     * @param source parsed source to inspect
     * @param packages forbidden package prefixes
     * @param names forbidden simple names from {@code java.lang}
     * @param subject text placed before each rule message
     * @param findings destination accumulator
     * @throws NullPointerException if any parameter is {@code null}
     */
    public static void check(@NotNull final ParsedSource source, @NotNull final Set<String> packages,
                             @NotNull final Set<String> names, @NotNull final String subject,
                             @NotNull final Findings findings) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(packages, "packages");
        Objects.requireNonNull(names, "names");
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(findings, "findings");
        for (final Reference reference : References.collect(source)) {
            if (reference.qualifiedName().equals("java.io.Serial")) {
                continue;
            }
            for (final String forbidden : packages) {
                if (JavaNames.isWithin(reference.packageName(), forbidden)) {
                    findings.add(source, reference.tree(), subject + " may not reference " + reference.packageName());
                }
            }
            if (reference.origin() != Origin.QUALIFIED_NAME) {
                for (final String name : names) {
                    if (JavaNames.isWithin(reference.qualifiedName(), "java.lang." + name)) {
                        findings.add(source, reference.tree(), subject + " may not name " + name);
                    }
                }
            }
        }
        new TreePathScanner<Void, Void>() {
            /*
             * Checks a simple code name outside import declarations.
             *
             * @param node identifier tree
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitIdentifier(@NotNull final IdentifierTree node, @Nullable final Void unused) {
                addName(node.getName().toString(), node);
                return super.visitIdentifier(node, null);
            }

            /*
             * Checks the selected name of a qualified expression outside imports.
             *
             * @param node member-select tree
             * @param unused scanner context
             * @return scan continuation result
             */
            @Override
            @Nullable
            public Void visitMemberSelect(@NotNull final MemberSelectTree node, @Nullable final Void unused) {
                addName(node.getIdentifier().toString(), node);
                return super.visitMemberSelect(node, null);
            }

            /*
             * Adds a name finding unless an import owns the current tree.
             *
             * @param name simple name
             * @param tree source tree carrying the name
             */
            private void addName(@NotNull final String name, @NotNull final com.sun.source.tree.Tree tree) {
                if (names.contains(name) && !this.insideImport()) {
                    findings.add(source, tree, subject + " may not name " + name);
                }
            }

            /*
             * Reports whether the current path has an import ancestor.
             *
             * @return {@code true} inside an import declaration
             */
            private boolean insideImport() {
                TreePath current = this.getCurrentPath();
                while (current != null) {
                    if (current.getLeaf() instanceof ImportTree) {
                        return true;
                    }
                    current = current.getParentPath();
                }
                return false;
            }
        }.scan(source.unit(), null);
    }
}
