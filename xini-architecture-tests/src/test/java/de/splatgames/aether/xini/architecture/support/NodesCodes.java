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

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Loads diagnostic codes from the known code enums of Aether Nodes.
 *
 * <p>The loader names each enum explicitly and never scans the class path. Missing artifacts and malformed enum classes
 * become immutable findings so callers can distinguish an unknown diagnostic code from an incomplete test class path.
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NodesCodes {

    /**
     * Binary names of all framework code enums in artifact order.
     */
    public static final @Unmodifiable List<String> ENUMS = List.of(
            "de.splatgames.aether.nodes.control.ControlCodes",
            "de.splatgames.aether.nodes.diagnostic.report.ReportingCodes",
            "de.splatgames.aether.nodes.lex.LexCodes",
            "de.splatgames.aether.nodes.parse.ParseCodes",
            "de.splatgames.aether.nodes.pipeline.PipelineCodes",
            "de.splatgames.aether.nodes.source.resource.SourceCodes",
            "de.splatgames.aether.nodes.syntax.SyntaxCodes",
            "de.splatgames.aether.nodes.tree.TreeCodes",
            "de.splatgames.aether.nodes.analysis.AnalysisCodes",
            "de.splatgames.aether.nodes.driver.DriverCodes",
            "de.splatgames.aether.nodes.driver.report.ReportCodes",
            "de.splatgames.aether.nodes.emit.EmitCodes",
            "de.splatgames.aether.nodes.format.FormatCodes",
            "de.splatgames.aether.nodes.ide.IdeCodes",
            "de.splatgames.aether.nodes.ir.IrCodes",
            "de.splatgames.aether.nodes.json.JsonCodes",
            "de.splatgames.aether.nodes.json.rpc.RpcCodes",
            "de.splatgames.aether.nodes.jvm.JvmCodes",
            "de.splatgames.aether.nodes.kit.config.KitConfigCodes",
            "de.splatgames.aether.nodes.kit.jvmsig.KitJvmsigCodes",
            "de.splatgames.aether.nodes.kit.lines.KitLinesCodes",
            "de.splatgames.aether.nodes.lsp.LspCodes",
            "de.splatgames.aether.nodes.lsp.convert.LspDiagnosticCodes",
            "de.splatgames.aether.nodes.preprocess.PreprocessCodes",
            "de.splatgames.aether.nodes.process.exec.ExecCodes",
            "de.splatgames.aether.nodes.process.isolation.IsolationCodes",
            "de.splatgames.aether.nodes.process.toolchain.ToolchainCodes",
            "de.splatgames.aether.nodes.runtime.RuntimeCodes",
            "de.splatgames.aether.nodes.wasm.WasmCodes");

    /**
     * Code enums supplied by the core artifact that is always on the architecture-test class path.
     */
    static final @Unmodifiable List<String> CORE_ENUMS = ENUMS.subList(0, 8);

    /**
     * Required wire form of a framework diagnostic code.
     */
    private static final Pattern CODE_ID = Pattern.compile("AN\\d{4}");

    /**
     * Declared code ids in ascending order.
     */
    private final Set<String> declared;

    /**
     * Enum names absent from the class path in input order.
     */
    private final List<String> absent;

    /**
     * Problems found while loading enum classes in input order.
     */
    private final List<String> problems;

    /**
     * Creates an immutable load result.
     *
     * @param declared sorted declared code ids
     * @param absent missing enum names
     * @param problems malformed enum findings
     */
    private NodesCodes(@NotNull final Set<String> declared, @NotNull final List<String> absent,
                       @NotNull final List<String> problems) {
        this.declared = Collections.unmodifiableSet(new TreeSet<>(declared));
        this.absent = List.copyOf(absent);
        this.problems = List.copyOf(problems);
    }

    /**
     * Loads every known framework code enum from a class loader.
     *
     * @param loader class loader that supplies framework artifacts
     * @return a new immutable load result
     * @throws NullPointerException if {@code loader} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static NodesCodes ofClassPath(@NotNull final ClassLoader loader) {
        return load(ENUMS, loader);
    }

    /**
     * Loads named diagnostic code enums without scanning the class path.
     *
     * <p>Each distinct name is loaded once in first-occurrence order. Missing classes and linkage or initialization
     * failures become findings rather than escaping. Code ids are retained only when they consist of the framework
     * prefix followed by four digits.
     *
     * @param enums binary enum names in inspection order
     * @param loader class loader that supplies the named classes
     * @return a new immutable load result
     * @throws NullPointerException if an argument or enum name is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static NodesCodes load(@NotNull final List<String> enums, @NotNull final ClassLoader loader) {
        Objects.requireNonNull(enums, "enums");
        Objects.requireNonNull(loader, "loader");
        final Set<String> names = new LinkedHashSet<>();
        for (final String name : enums) {
            names.add(Objects.requireNonNull(name, "enum name"));
        }

        final Set<String> declared = new TreeSet<>();
        final Set<String> malformedIds = new LinkedHashSet<>();
        final List<String> absent = new ArrayList<>();
        final List<String> problems = new ArrayList<>();
        for (final String name : names) {
            final Class<?> type;
            try {
                type = Class.forName(name, false, loader);
            } catch (final ClassNotFoundException exception) {
                absent.add(name);
                continue;
            } catch (final LinkageError error) {
                problems.add(name + ": cannot be linked (" + describe(error) + ")");
                continue;
            }
            if (!type.isEnum() || !DiagnosticCode.class.isAssignableFrom(type)) {
                problems.add(name + ": is not a diagnostic code enum");
                continue;
            }

            final Object[] constants;
            try {
                constants = type.getEnumConstants();
            } catch (final LinkageError error) {
                final Throwable cause = error.getCause() == null ? error : error.getCause();
                problems.add(name + ": failed to initialize (" + describe(cause) + ")");
                continue;
            }
            for (final Object constant : Objects.requireNonNull(constants, "enum constants")) {
                final String id = ((DiagnosticCode) constant).id();
                if (CODE_ID.matcher(id).matches()) {
                    declared.add(id);
                } else if (malformedIds.add(id)) {
                    problems.add(name + ": declares " + id
                            + ", which is not of the form AN followed by four digits");
                }
            }
        }
        return new NodesCodes(declared, absent, problems);
    }

    /**
     * Returns declared framework code ids in ascending order.
     *
     * @return immutable sorted code-id set
     */
    @NotNull
    public @Unmodifiable Set<String> declared() {
        return this.declared;
    }

    /**
     * Returns named enum classes that were absent from the class path.
     *
     * @return immutable names in input order
     */
    @NotNull
    public @Unmodifiable List<String> absent() {
        return this.absent;
    }

    /**
     * Returns malformed enum and initialization findings.
     *
     * @return immutable findings in input order
     */
    @NotNull
    public @Unmodifiable List<String> problems() {
        return this.problems;
    }

    /**
     * Returns bounded counts describing the load result.
     *
     * @return result summary without enum names or code ids
     */
    @Override
    @NotNull
    public String toString() {
        return "NodesCodes[declared=" + this.declared.size() + ", absent=" + this.absent.size()
                + ", problems=" + this.problems.size() + "]";
    }

    /**
     * Formats an exception class and message for one finding.
     *
     * @param throwable failure to describe
     * @return simple class name followed by its message
     */
    @NotNull
    private static String describe(@NotNull final Throwable throwable) {
        return throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
    }
}
