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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Discovers directly declared XINI diagnostic-code enums from compiled class files.
 *
 * <p>A matching class carries {@code ACC_ENUM}, directly extends {@code java/lang/Enum} and directly names either
 * {@value #CODE_DECLARATION} or {@value #DIAGNOSTIC_CODE} in its interface table. A code-shaped enum omitted by those
 * rules becomes a finding rather than silently escaping registry checks. The stateless utility is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassFile
 */
public final class CodeEnums {

    /**
     * Internal name of the general diagnostic-code interface recorded in class files.
     */
    public static final String DIAGNOSTIC_CODE =
            "de/splatgames/aether/nodes/diagnostic/code/DiagnosticCode";

    /**
     * Internal name of the framework interface every XINI code enum implements.
     */
    public static final String CODE_DECLARATION =
            "de/splatgames/aether/nodes/diagnostic/code/CodeDeclaration";

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private CodeEnums() {
        throw new AssertionError("no instances");
    }

    /**
     * Parses class files and retains direct diagnostic-code enum declarations in input order.
     *
     * <p>Malformed class files, declared-name/path mismatches and code-shaped indirect implementations become findings.
     * File read failures are operational errors and therefore throw rather than becoming architecture findings.
     *
     * @param classes compiled classes to inspect in deterministic order
     * @param findings destination for malformed-file, name-mismatch and look-alike findings
     * @return fresh unmodifiable list retaining matching input order
     * @throws NullPointerException if an argument or class entry is {@code null}
     * @throws UncheckedIOException if a class file cannot be read
     */
    @NotNull
    public static @Unmodifiable List<CompiledClass> discover(@NotNull final List<CompiledClass> classes,
                                                              @NotNull final Findings findings) {
        final List<CompiledClass> copiedClasses = List.copyOf(Objects.requireNonNull(classes, "classes"));
        Objects.requireNonNull(findings, "findings");
        final List<CompiledClass> result = new ArrayList<>();
        for (final CompiledClass compiled : copiedClasses) {
            final byte[] bytes;
            try {
                bytes = Files.readAllBytes(compiled.path());
            } catch (final IOException exception) {
                throw new UncheckedIOException("cannot read " + compiled.relativePath(), exception);
            }
            try {
                final ClassModel model = ClassFile.of().parse(bytes);
                final boolean enumDeclaration = isEnumDeclaration(model);
                final boolean diagnosticCode = enumDeclaration && implementsDiagnosticCode(model);
                final String declared = model.thisClass().asInternalName().replace('/', '.');
                if (diagnosticCode) {
                    if (!declared.equals(compiled.binaryName())) {
                        findings.add(compiled.relativePath(), 0,
                                "declares " + declared + " but its path names " + compiled.binaryName());
                    } else {
                        result.add(compiled);
                    }
                } else if (enumDeclaration && looksLikeCodeEnum(declared)) {
                    findings.add(compiled.relativePath(), 0,
                            declared + " is named like a code enum but does not implement CodeDeclaration directly");
                }
            } catch (final IllegalArgumentException exception) {
                findings.add(compiled.relativePath(), 0,
                        "cannot be parsed as a class file: " + exception.getMessage());
            }
        }
        return List.copyOf(result);
    }

    /**
     * Tests the class-file flags and direct superclass of an enum declaration.
     *
     * @param model lazily parsed class model
     * @return {@code true} for an enum declaration rather than an enum-constant body
     */
    private static boolean isEnumDeclaration(@NotNull final ClassModel model) {
        if ((model.flags().flagsMask() & ClassFile.ACC_ENUM) == 0) {
            return false;
        }
        return model.superclass()
                .map(entry -> "java/lang/Enum".equals(entry.asInternalName()))
                .orElse(false);
    }

    /**
     * Tests whether the direct interface table names a supported diagnostic-code interface.
     *
     * @param model enum class model
     * @return {@code true} when a supported interface is named directly
     */
    private static boolean implementsDiagnosticCode(@NotNull final ClassModel model) {
        return model.interfaces().stream().anyMatch(entry -> {
            final String name = entry.asInternalName();
            return CODE_DECLARATION.equals(name) || DIAGNOSTIC_CODE.equals(name);
        });
    }

    /**
     * Recognizes names that would otherwise appear to be registered code enums.
     *
     * @param binaryName declared binary name
     * @return {@code true} for a {@code Codes} enum directly inside a diagnostic package
     */
    private static boolean looksLikeCodeEnum(@NotNull final String binaryName) {
        final int separator = binaryName.lastIndexOf('.');
        final String packageName = separator < 0 ? "" : binaryName.substring(0, separator);
        final String simpleName = binaryName.substring(separator + 1);
        return packageName.endsWith(".diagnostic") && simpleName.endsWith("Codes");
    }
}
