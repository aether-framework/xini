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

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies explicit loading of framework diagnostic code enums.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NodesCodesTest {

    /**
     * Class loader that supplies the architecture-test class path.
     */
    @NotNull
    private final ClassLoader loader = NodesCodesTest.class.getClassLoader();

    @Test
    @DisplayName("every core diagnostic enum loads from the architecture-test class path")
    void loadsEveryCoreEnum() {
        final NodesCodes codes = NodesCodes.ofClassPath(this.loader);

        assertThat(codes.absent()).doesNotContainAnyElementsOf(NodesCodes.CORE_ENUMS);
        assertThat(codes.problems()).isEmpty();
        assertThat(codes.declared()).contains("AN0001", "AN0100", "AN0106").doesNotContain("AN9999");
    }

    @Test
    @DisplayName("declared ids are well formed and iterate in ascending order")
    void declaredIdsAreSortedAndWellFormed() {
        final NodesCodes codes = NodesCodes.ofClassPath(this.loader);
        final List<String> ids = new ArrayList<>(codes.declared());

        assertThat(ids).allMatch(id -> id.matches("AN\\d{4}"));
        assertThat(ids).isSorted();
    }

    @Test
    @DisplayName("an absent enum is reported without hiding codes from enums that load")
    void reportsAbsentEnumWithoutThrowing() {
        final String missing = "de.splatgames.aether.nodes.nowhere.MissingCodes";
        final NodesCodes codes = NodesCodes.load(List.of(
                "de.splatgames.aether.nodes.lex.LexCodes", missing), this.loader);

        assertThat(codes.absent()).containsExactly(missing);
        assertThat(codes.declared()).contains("AN0100");
    }

    @Test
    @DisplayName("a class that is not a diagnostic code enum becomes a problem")
    void reportsClassThatIsNoCodeEnum() {
        final NodesCodes codes = NodesCodes.load(List.of("java.lang.String"), this.loader);

        assertThat(codes.problems()).containsExactly("java.lang.String: is not a diagnostic code enum");
        assertThat(codes.declared()).isEmpty();
        assertThat(codes.toString()).isEqualTo("NodesCodes[declared=0, absent=0, problems=1]");
    }

    @Test
    @DisplayName("a linkage failure while loading a named enum becomes a problem")
    void reportsClassThatCannotBeLinked() {
        final String name = "test.MissingDependencyCodes";
        final NodesCodes codes = NodesCodes.load(List.of(name), new LinkageFailureLoader(this.loader, name));

        assertThat(codes.problems()).containsExactly(
                "test.MissingDependencyCodes: cannot be linked (NoClassDefFoundError: missing dependency)");
        assertThat(codes.absent()).isEmpty();
        assertThat(codes.declared()).isEmpty();
    }

    @Test
    @DisplayName("an enum whose initialization fails becomes a problem")
    void reportsEnumThatFailsToInitialize() {
        final NodesCodes codes = NodesCodes.load(List.of(FailingCodes.class.getName()), this.loader);

        assertThat(codes.problems()).containsExactly(
                FailingCodes.class.getName() + ": failed to initialize (IllegalStateException: boom)");
        assertThat(codes.absent()).isEmpty();
        assertThat(codes.declared()).isEmpty();
    }

    @Test
    @DisplayName("malformed ids are reported and excluded from declared codes")
    void reportsMalformedDiagnosticIds() {
        final NodesCodes codes = NodesCodes.load(List.of(MalformedCodes.class.getName()), this.loader);

        assertThat(codes.problems()).containsExactly(
                MalformedCodes.class.getName()
                        + ": declares ZZ0001, which is not of the form AN followed by four digits",
                MalformedCodes.class.getName()
                        + ": declares AN12345, which is not of the form AN followed by four digits");
        assertThat(codes.declared()).isEmpty();
    }

    @Test
    @DisplayName("a malformed diagnostic id is reported once when multiple constants declare it")
    void reportsEachMalformedDiagnosticIdOnce() {
        final NodesCodes codes = NodesCodes.load(List.of(DuplicateMalformedCodes.class.getName()), this.loader);

        assertThat(codes.problems()).containsExactly(
                DuplicateMalformedCodes.class.getName()
                        + ": declares ZZ0001, which is not of the form AN followed by four digits");
        assertThat(codes.declared()).isEmpty();
    }

    @Test
    @DisplayName("a repeated enum name is loaded only once")
    void loadsDuplicateEnumNameOnce() {
        final String name = ValidCodes.class.getName();
        final CountingLoader countingLoader = new CountingLoader(this.loader, name, ValidCodes.class);
        final NodesCodes codes = NodesCodes.load(List.of(name, name), countingLoader);

        assertThat(countingLoader.loads()).isOne();
        assertThat(codes.declared()).containsExactly("AN0001");
        assertThat(codes.problems()).isEmpty();
    }

    @Test
    @DisplayName("the explicit enum inventory contains each framework code enum once")
    void listsEachEnumOnce() {
        assertThat(NodesCodes.ENUMS).hasSize(29)
                .allMatch(name -> name.startsWith("de.splatgames.aether.nodes."))
                .allMatch(name -> name.endsWith("Codes"));
        assertThat(new HashSet<>(NodesCodes.ENUMS)).hasSize(29);
    }

    @Test
    @DisplayName("factories reject null arguments and null enum names")
    void rejectsNull() {
        final List<String> nullName = Arrays.asList((String) null);

        assertThatThrownBy(() -> NodesCodes.ofClassPath(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> NodesCodes.load(null, this.loader)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> NodesCodes.load(List.of(), null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> NodesCodes.load(nullName, this.loader)).isInstanceOf(NullPointerException.class);
    }

    /**
     * Supplies the DiagnosticCode members shared by test enums.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface TestDiagnosticCode extends DiagnosticCode {

        /**
         * Returns the framework code space required by the loader.
         *
         * @return the framework code space
         */
        @Override
        @NotNull
        default CodeSpace space() {
            return CodeSpace.FRAMEWORK;
        }

        /**
         * Returns an error severity for the synthetic code.
         *
         * @return the error severity
         */
        @Override
        @NotNull
        default Severity defaultSeverity() {
            return Severity.ERROR;
        }

        /**
         * Returns the synthetic code summary.
         *
         * @return a non-empty summary
         */
        @Override
        @NotNull
        default String summary() {
            return "synthetic code";
        }
    }

    /**
     * Declares a valid framework-shaped diagnostic code.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum ValidCodes implements TestDiagnosticCode {
        /**
         * A valid synthetic diagnostic code.
         */
        CODE;

        /**
         * Returns the valid code id.
         *
         * @return the valid code id
         */
        @Override
        @NotNull
        public String id() {
            return "AN0001";
        }
    }

    /**
     * Declares code ids that violate the required wire form.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum MalformedCodes implements TestDiagnosticCode {
        /**
         * A code with the wrong prefix.
         */
        WRONG_PREFIX,
        /**
         * A code with too many digits.
         */
        TOO_MANY_DIGITS;

        /**
         * Returns the malformed id selected by the enum constant.
         *
         * @return a malformed code id
         */
        @Override
        @NotNull
        public String id() {
            return switch (this) {
                case WRONG_PREFIX -> "ZZ0001";
                case TOO_MANY_DIGITS -> "AN12345";
            };
        }
    }

    /**
     * Declares one malformed id through multiple constants.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum DuplicateMalformedCodes implements TestDiagnosticCode {
        /**
         * The first declaration of the malformed id.
         */
        FIRST,
        /**
         * The second declaration of the malformed id.
         */
        SECOND;

        /**
         * Returns the shared malformed id.
         *
         * @return the malformed code id declared by both constants
         */
        @Override
        @NotNull
        public String id() {
            return "ZZ0001";
        }
    }

    /**
     * Fails during enum constant initialization.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum FailingCodes implements TestDiagnosticCode {
        /**
         * The constant whose initialization fails.
         */
        CODE;

        static {
            fail();
        }

        /**
         * Throws the failure observed by the code-enum loader.
         *
         * @throws IllegalStateException always
         */
        private static void fail() {
            throw new IllegalStateException("boom");
        }

        /**
         * Returns the valid-shaped id that cannot be loaded.
         *
         * @return a valid-shaped code id
         */
        @Override
        @NotNull
        public String id() {
            return "AN0002";
        }
    }

    /**
     * Throws a linkage error for one selected binary name.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LinkageFailureLoader extends ClassLoader {

        /**
         * Binary name whose loading fails.
         */
        @NotNull
        private final String failingName;

        /**
         * Creates a loader that fails for one name.
         *
         * @param parent parent loader for every other name
         * @param failingName binary name whose loading fails
         */
        private LinkageFailureLoader(@NotNull final ClassLoader parent, @NotNull final String failingName) {
            super(parent);
            this.failingName = failingName;
        }

        /**
         * Loads a class or reports the selected linkage failure.
         *
         * @param name binary class name
         * @param resolve whether to resolve the class
         * @return the loaded class
         * @throws ClassNotFoundException if the parent cannot load the class
         */
        @Override
        @NotNull
        protected Class<?> loadClass(@NotNull final String name, final boolean resolve) throws ClassNotFoundException {
            if (this.failingName.equals(name)) {
                throw new NoClassDefFoundError("missing dependency");
            }
            return super.loadClass(name, resolve);
        }
    }

    /**
     * Counts loader requests for one binary name.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingLoader extends ClassLoader {

        /**
         * Binary name returned by this loader.
         */
        @NotNull
        private final String providedName;

        /**
         * Class returned for the provided binary name.
         */
        @NotNull
        private final Class<?> providedType;

        /**
         * Number of requests for the provided binary name.
         */
        private int count;

        /**
         * Creates a loader that counts requests for one provided type.
         *
         * @param parent parent loader for every other name
         * @param providedName binary name to count
         * @param providedType class to return for the binary name
         */
        private CountingLoader(@NotNull final ClassLoader parent, @NotNull final String providedName,
                               @NotNull final Class<?> providedType) {
            super(parent);
            this.providedName = providedName;
            this.providedType = providedType;
        }

        /**
         * Returns the number of requests for the provided name.
         *
         * @return the number of provided-name requests
         */
        int loads() {
            return this.count;
        }

        /**
         * Loads a class while counting requests for the provided name.
         *
         * @param name binary class name
         * @param resolve whether to resolve the class
         * @return the provided or parent-loaded class
         * @throws ClassNotFoundException if the parent cannot load the class
         */
        @Override
        @NotNull
        protected Class<?> loadClass(@NotNull final String name, final boolean resolve) throws ClassNotFoundException {
            if (this.providedName.equals(name)) {
                this.count++;
                return this.providedType;
            }
            return super.loadClass(name, resolve);
        }
    }
}
