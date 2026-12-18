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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs the {@code limits} group: for every limit of the facade an input exactly at the limit and one just over it.
 *
 * <p>Cases live in {@code limits/<limit>/<case>/}, where {@code <limit>} is the accessor of the limit in kebab case.
 * Every case lowers its limit in the manifest's host {@code limits}, so the inputs stay small; the defaults are pinned
 * as data in {@code limits/defaults.tsv}. A case named {@code at-limit} loads without an error, a case named
 * {@code over} shows the code of its limit. Syntax, load and report limits run through the facade load of
 * {@link DiagnosticCaseSubject} (kinds {@code rendered} and {@code facade}), script limits through the script execution
 * of {@link ScriptCaseSubject} (kinds {@code results}, {@code counts} and {@code memo}).
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LimitsConformanceTest {

    /**
     * Root of the limits group.
     */
    @NotNull
    private static final Path LIMITS = ConformanceLayout.resolved().resolve("limits");

    /**
     * Longest run of one dynamic test.
     */
    @NotNull
    private static final Duration LIMIT = Duration.ofSeconds(30);

    /**
     * Name of the case that sits exactly at its limit.
     */
    @NotNull
    private static final String AT_LIMIT = "at-limit";

    /**
     * Name of the case that is one over its limit.
     */
    @NotNull
    private static final String OVER = "over";

    /**
     * Limits that no input reaches, with the reason: their {@code over} case runs a noisy input at the smallest
     * accepted value and pins that the limit's code stays absent; the {@code at-limit} case runs the same input one
     * above that value.
     */
    @NotNull
    @Unmodifiable
    static final Map<String, String> UNREACHED = Map.of(
            "max-parser-fuel", "a guard against a parser that stops making progress; the XINI parser always does",
            "max-repeated-errors", "a guard against a parser that reports at one position again and again");

    /**
     * Limits whose input has errors by nature, so that their {@code at-limit} case is not clean.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> ERRORS_BY_NATURE = Set.of("max-errors", "max-parser-fuel", "max-repeated-errors");

    /**
     * Limits whose {@code over} case is followed by errors that only repeat the refusal; the snapshots of their
     * {@code over} case hold the first diagnostic alone, which is the limit's.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> CASCADES = Set.of("max-mode-depth");

    /**
     * Further cases, each with the code it must show and the code it must not show. An empty code to show means that
     * the case loads clean.
     */
    @NotNull
    @Unmodifiable
    static final Map<String, List<String>> FURTHER = Map.ofEntries(
            Map.entry("deadline/block", List.of("XINI3023", "XINI3011")),
            Map.entry("deadline/memo", List.of("XINI3015", "XINI3011")),
            Map.entry("max-allocation-units/memo", List.of("XINI3013", "XINI3011")),
            Map.entry("max-files/diamond", List.of("", "XINI1408")),
            Map.entry("max-include-depth/cycle", List.of("XINI1406", "XINI1407")),
            Map.entry("max-include-depth/self-include", List.of("XINI1406", "XINI1407")),
            Map.entry("max-include-depth/cycle-below-depth", List.of("XINI1407", "XINI1406")),
            Map.entry("max-nesting/script-expression", List.of("XINI2118", "XINI0040")),
            Map.entry("max-nesting/script-expression-at-limit", List.of("", "XINI2118")),
            Map.entry("max-nesting/script-expression-default-at-limit", List.of("", "XINI2118")),
            Map.entry("max-nesting/script-expression-default-over", List.of("XINI2118", "XINI0040")),
            Map.entry("max-nesting/script-expression-strict-at-limit", List.of("", "XINI2118")),
            Map.entry("max-nesting/script-expression-strict-over", List.of("XINI2118", "XINI0040")),
            Map.entry("max-steps/memo", List.of("XINI3011", "XINI3015")));

    /**
     * Accessors of {@link XiniLimits} that mirror an accessor of another limit type under another name.
     */
    @NotNull
    @Unmodifiable
    private static final Map<String, String> MIRRORS = Map.of(
            "maxScriptSteps", "maxSteps",
            "maxScriptCallDepth", "maxCallDepth",
            "maxScriptAllocation", "maxAllocationUnits",
            "scriptDeadline", "deadline");

    /**
     * Code that the {@code over} case of each limit directory shows.
     */
    @NotNull
    @Unmodifiable
    static final Map<String, String> OVER_CODES = Map.ofEntries(
            Map.entry("deadline", "XINI3015"),
            Map.entry("max-allocation-units", "XINI3013"),
            Map.entry("max-call-depth", "XINI3012"),
            Map.entry("max-condition-nesting", "XINI1725"),
            Map.entry("max-conditional-nesting", "XINI1713"),
            Map.entry("max-errors", "XINI5010"),
            Map.entry("max-file-bytes", "XINI1409"),
            Map.entry("max-files", "XINI1408"),
            Map.entry("max-header-symbols", "XINI0040"),
            Map.entry("max-include-depth", "XINI1407"),
            Map.entry("max-include-requests", "XINI1416"),
            Map.entry("max-keys", "XINI0040"),
            Map.entry("max-length", "XINI3013"),
            Map.entry("max-load-steps", "XINI0040"),
            Map.entry("max-mode-depth", "XINI0040"),
            Map.entry("max-nesting", "XINI0040"),
            Map.entry("max-parser-fuel", "XINI0040"),
            Map.entry("max-path-depth", "XINI0040"),
            Map.entry("max-repeated-errors", "XINI0040"),
            Map.entry("max-steps", "XINI3011"),
            Map.entry("max-tokens", "XINI0040"),
            Map.entry("max-total-bytes", "XINI1412"));

    /**
     * Snapshot kinds that run through the script execution.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> SCRIPT_KINDS = Set.of(
            ExecutionSnapshots.RESULTS, ExecutionSnapshots.COUNTS, ExecutionSnapshots.MEMO);

    @TestFactory
    @Timeout(value = 300, unit = TimeUnit.SECONDS)
    @DisplayName("every limit case loads clean at its limit and shows the limit's code one over it")
    @NotNull
    Stream<DynamicNode> cases() {
        return BoundedNodes.bound(AetherDynamicTests.toDynamicNodes(CaseDirectories.of(LIMITS, new LimitSubject())),
                LIMIT);
    }

    @Test
    @DisplayName("every limit accessor has an at-limit and an over case, and every limit directory names an accessor")
    void everyAccessorHasADirectory() throws IOException {
        final Set<String> directories = accessors().keySet();
        assertThat(directories).hasSize(22).containsAll(OVER_CODES.keySet());
        assertThat(OVER_CODES.keySet()).containsAll(directories);
        final List<String> missing = new ArrayList<>();
        for (final String directory : directories) {
            for (final String required : List.of(AT_LIMIT, OVER)) {
                if (!Files.isRegularFile(LIMITS.resolve(directory).resolve(required)
                        .resolve(ConformanceLayout.MANIFEST))) {
                    missing.add(directory + '/' + required);
                }
            }
        }
        assertThat(missing).isEmpty();
        try (Stream<Path> children = Files.list(LIMITS)) {
            assertThat(children.filter(Files::isDirectory).map(path -> path.getFileName().toString()).toList())
                    .allMatch(directories::contains);
        }
    }

    @Test
    @DisplayName("limits/defaults.tsv pins every default of the facade limits")
    void defaultsArePinned() throws IOException {
        final StringBuilder expected = new StringBuilder();
        for (final Map.Entry<String, Object> entry : accessors().entrySet()) {
            expected.append(entry.getKey()).append('\t').append(entry.getValue()).append('\n');
        }
        assertThat(Files.readString(LIMITS.resolve("defaults.tsv"), StandardCharsets.UTF_8))
                .isEqualTo(expected.toString());
    }

    @Test
    @DisplayName("the accessor names map to kebab-case directories, and a mirror of another value is refused")
    void accessorNames() {
        assertThat(kebab("maxKeys")).isEqualTo("max-keys");
        assertThat(kebab("deadline")).isEqualTo("deadline");
        assertThat(kebab("maxAllocationUnits")).isEqualTo("max-allocation-units");
        final Map<String, Object> values = new TreeMap<>();
        put(values, "maxKeys", 3);
        put(values, "maxKeys", 3);
        assertThatThrownBy(() -> put(values, "maxKeys", 4))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("max-keys");
    }

    /**
     * Reads every public limit accessor of the four limit types at their facade defaults, by directory name.
     *
     * @return default value of every limit, keyed by its kebab-case directory name in name order
     * @throws AssertionError if a mirrored accessor disagrees with the accessor it mirrors
     */
    @NotNull
    private static Map<String, Object> accessors() {
        final XiniLimits defaults = XiniLimits.defaults();
        final Map<String, Object> values = new TreeMap<>();
        final List<Map.Entry<Class<?>, Object>> owners = List.of(
                Map.entry(XiniLimits.class, defaults), Map.entry(SyntaxLimits.class, defaults.syntax()),
                Map.entry(LoadLimits.class, defaults.load()), Map.entry(ScriptLimits.class, defaults.script()));
        for (final Map.Entry<Class<?>, Object> owner : owners) {
            final List<Method> methods = new ArrayList<>(List.of(owner.getKey().getMethods()));
            methods.sort(Comparator.comparing(Method::getName));
            for (final Method method : methods) {
                final Class<?> type = method.getReturnType();
                if (Modifier.isStatic(method.getModifiers()) || method.getParameterCount() != 0
                        || method.getDeclaringClass() != owner.getKey() || method.getName().equals("hashCode")
                        || (type != int.class && type != long.class && type != Duration.class)) {
                    continue;
                }
                final String name = MIRRORS.getOrDefault(method.getName(), method.getName());
                put(values, name, invoke(method, owner.getValue()));
            }
        }
        return values;
    }

    /**
     * Records the value of one accessor, refusing a mirror that disagrees.
     *
     * @param values values by directory name
     * @param accessor accessor name on its own limit type
     * @param value default value
     * @throws AssertionError if the directory already holds another value
     */
    private static void put(@NotNull final Map<String, Object> values,
                            @NotNull final String accessor,
                            @NotNull final Object value) {
        final String directory = kebab(accessor);
        final Object previous = values.putIfAbsent(directory, value);
        if (previous != null && !previous.equals(value)) {
            throw new AssertionError(directory + " has the defaults " + previous + " and " + value);
        }
    }

    /**
     * Calls one accessor.
     *
     * @param method accessor without parameters
     * @param target limit object
     * @return the returned value
     * @throws AssertionError if the accessor cannot be called
     */
    @NotNull
    private static Object invoke(@NotNull final Method method, @NotNull final Object target) {
        try {
            return Objects.requireNonNull(method.invoke(target), method.getName());
        } catch (final IllegalAccessException | InvocationTargetException exception) {
            throw new AssertionError("cannot read " + method.getName(), exception);
        }
    }

    /**
     * Writes a camel-case accessor name in kebab case.
     *
     * @param name accessor name
     * @return lower-case name with a hyphen before each former upper-case letter
     */
    @NotNull
    static String kebab(@NotNull final String name) {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < name.length(); index++) {
            final char letter = name.charAt(index);
            if (Character.isUpperCase(letter)) {
                text.append('-').append(Character.toLowerCase(letter));
            } else {
                text.append(letter);
            }
        }
        return text.toString().toLowerCase(Locale.ROOT);
    }

    /**
     * Routes a limit case to the facade load or to the script execution and checks its limit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LimitSubject implements CaseSubject {

        /**
         * Facade load with the case's host and limits.
         */
        @NotNull
        private final DiagnosticCaseSubject facade = DiagnosticCaseSubject.create(Map.of(), Set.of());

        /**
         * Script execution with the case's host and limits.
         */
        @NotNull
        private final ScriptCaseSubject script = new ScriptCaseSubject();

        /**
         * Creates the router.
         */
        LimitSubject() {
        }

        /**
         * Reports that limit cases carry host settings.
         *
         * @return always {@code true}
         */
        @Override
        public boolean acceptsHost() {
            return true;
        }

        /**
         * Produces one snapshot from the subject that owns the case.
         *
         * @param subject case and parsed manifest
         * @param kind requested snapshot kind
         * @return deterministic snapshot text
         */
        @NotNull
        @Override
        public String snapshot(@NotNull final ConformanceCase subject, @NotNull final String kind) {
            if (scripted(subject)) {
                return this.script.snapshot(subject, kind);
            }
            final String text = this.facade.snapshot(subject, kind);
            return cascades(subject) ? firstDiagnostic(text, kind) : text;
        }

        /**
         * Reports whether the case is the {@code over} case of a limit whose refusal is followed by a cascade.
         *
         * @param subject case and parsed manifest
         * @return whether only the first diagnostic of the case is pinned
         */
        private static boolean cascades(@NotNull final ConformanceCase subject) {
            final String name = subject.name();
            return name.endsWith('/' + OVER) && CASCADES.contains(name.substring(0, name.indexOf('/')));
        }

        /**
         * Cuts a facade or rendered listing after its first diagnostic.
         *
         * @param text complete listing
         * @param kind {@code facade} or {@code rendered}
         * @return the lines of the first diagnostic
         */
        @NotNull
        private static String firstDiagnostic(@NotNull final String text, @NotNull final String kind) {
            final String[] lines = text.split("\n", -1);
            final StringBuilder first = new StringBuilder();
            for (int index = 0; index < lines.length && !lines[index].isEmpty(); index++) {
                if (index > 0 && kind.equals("facade") && !lines[index].startsWith("  ")) {
                    break;
                }
                first.append(lines[index]).append('\n');
            }
            return first.toString();
        }

        /**
         * Reports whether the owning subject sees an error.
         *
         * @param subject case and parsed manifest
         * @return whether the load has an error
         */
        @Override
        public boolean hasErrors(@NotNull final ConformanceCase subject) {
            return scripted(subject) ? this.script.hasErrors(subject) : this.facade.hasErrors(subject);
        }

        /**
         * Checks that an {@code at-limit} case shows no error and an {@code over} case the code of its limit.
         *
         * @param subject case and parsed manifest
         * @throws AssertionError if the case breaks the rule of its name
         */
        @Override
        public void check(@NotNull final ConformanceCase subject) {
            final String name = subject.name();
            final String limit = name.substring(0, name.indexOf('/'));
            final String role = name.substring(name.lastIndexOf('/') + 1);
            final String output;
            final boolean failed;
            if (scripted(subject)) {
                this.script.check(subject);
                output = ExecutionSnapshots.ofCase(subject, ExecutionSnapshots.RESULTS);
                failed = output.contains(" ! ");
            } else {
                output = snapshot(subject, "facade");
                failed = output.startsWith("error ") || output.contains("\nerror ");
            }
            final String code = Objects.requireNonNull(OVER_CODES.get(limit), limit);
            switch (role) {
                case AT_LIMIT -> {
                    if (output.contains(code) || (failed && !ERRORS_BY_NATURE.contains(limit))) {
                        throw new AssertionError(name + ": a case at its limit loads clean, got:\n" + output);
                    }
                }
                case OVER -> {
                    if (output.contains(code) == UNREACHED.containsKey(limit)) {
                        throw new AssertionError(name + (UNREACHED.containsKey(limit)
                                ? ": no input reaches the limit, yet the case shows " : ": the case does not show ")
                                + code + ", got:\n" + output);
                    }
                }
                default -> {
                    final List<String> codes = FURTHER.get(name);
                    if (codes == null) {
                        throw new AssertionError(name + ": a further limit case names its codes in FURTHER");
                    }
                    if (!output.contains(codes.get(0)) || output.contains(codes.get(1))) {
                        throw new AssertionError(name + ": the case shows " + codes.get(0) + " and not "
                                + codes.get(1) + ", got:\n" + output);
                    }
                }
            }
        }

        /**
         * Reports whether a case runs through the script execution.
         *
         * @param subject case and parsed manifest
         * @return whether a snapshot kind of the case belongs to the script execution
         */
        private static boolean scripted(@NotNull final ConformanceCase subject) {
            for (final String kind : subject.manifest().snapshots()) {
                if (SCRIPT_KINDS.contains(kind)) {
                    return true;
                }
            }
            return false;
        }
    }
}
