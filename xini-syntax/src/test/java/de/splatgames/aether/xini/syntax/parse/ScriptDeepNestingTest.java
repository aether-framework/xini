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

package de.splatgames.aether.xini.syntax.parse;

import de.splatgames.aether.xini.syntax.SyntaxLimits;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Measures stack safety at both the default and published script-nesting ceilings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("deep-nesting")
final class ScriptDeepNestingTest {

    /**
     * Maximum bounded wait for one parser worker.
     */
    private static final long JOIN_MILLIS = 60_000L;

    /**
     * Verifies every recursive script family at the default nesting bound on a small stack.
     *
     * @throws InterruptedException if the test runner interrupts the bounded join
     */
    @Test
    @DisplayName("default-depth script forms finish on a 512 KiB stack")
    void defaultDepthFitsSmallStack() throws InterruptedException {
        assertParsesOnStack(128, 512L * 1_024L);
    }

    /**
     * Verifies every recursive script family at the published nesting ceiling.
     *
     * @throws InterruptedException if the test runner interrupts the bounded join
     */
    @Test
    @DisplayName("ceiling-depth script forms finish on a 16 MiB stack")
    void ceilingDepthFitsMeasuredStack() throws InterruptedException {
        assertParsesOnStack(512, 16L * 1_024L * 1_024L);
    }

    /**
     * Parses each recursive grammar shape on a worker with an explicit stack reservation.
     *
     * @param maxNesting configured syntax nesting bound
     * @param stackBytes requested worker stack size
     * @throws InterruptedException if the test runner interrupts the bounded join
     */
    private static void assertParsesOnStack(final int maxNesting, final long stackBytes)
            throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                final SyntaxLimits limits = SyntaxLimits.defaults().withMaxNesting(maxNesting)
                        .withMaxModeDepth(2_048);
                for (final BodyCase bodyCase : bodies(maxNesting - 1)) {
                    try {
                        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(
                                "x = ${ " + bodyCase.body() + " }\n", limits);
                        requireCleanShape(parsed, bodyCase.name(), bodyCase.expectedKind());
                    } catch (final Throwable throwable) {
                        throw new AssertionError("failed to parse " + bodyCase.name(), throwable);
                    }
                }
                final int methodDepth = Math.max(1, maxNesting - 2);
                final String completeMethod = "script { impl X { fn f(self) { " + "{ ".repeat(methodDepth) + "x"
                        + " }".repeat(methodDepth) + " } } }\nk = 1\n";
                requireCleanShape(ScriptParseSupport.parse(completeMethod, limits), "implementation method", "FN_DECL");
                final String method = "script { impl X { fn f(self) { " + "{ ".repeat(maxNesting) + "x"
                        + " }".repeat(maxNesting) + " } } }\nk = 1\n";
                requireBoundedMethod(ScriptParseSupport.parse(method, limits), maxNesting);
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "xini-script-depth-" + maxNesting, stackBytes);
        thread.setDaemon(true);
        thread.start();
        thread.join(JOIN_MILLIS);
        final boolean alive = thread.isAlive();
        if (alive) {
            thread.interrupt();
        }

        assertThat(alive).as("script parser worker completed within %s ms", JOIN_MILLIS).isFalse();
        assertThat(failure.get()).as("script parser worker failure at nesting %s", maxNesting).isNull();
    }

    /**
     * Requires one deep parse to finish without diagnostics and contain its proving node kind.
     *
     * @param parsed completed parse
     * @param name grammar-family description
     * @param expectedKind node kind proving that the form was structured
     */
    private static void requireCleanShape(@NotNull final ScriptParseSupport.Parsed parsed,
                                          @NotNull final String name,
                                          @NotNull final String expectedKind) {
        if (!parsed.diagnostics().isEmpty()) {
            throw new AssertionError("diagnostics while parsing " + name + ": " + parsed.diagnostics());
        }
        if (!parsed.dump().contains(expectedKind)) {
            throw new AssertionError("missing " + expectedKind + " while parsing " + name);
        }
    }

    /**
     * Requires an over-limit implementation method to recover once and preserve the following entry.
     *
     * @param parsed completed parse
     * @param maxNesting configured nesting bound
     */
    private static void requireBoundedMethod(@NotNull final ScriptParseSupport.Parsed parsed, final int maxNesting) {
        if (parsed.diagnostics().size() != 1 || !parsed.diagnostics().getFirst().startsWith("XINI2118@")) {
            throw new AssertionError("unexpected implementation-method diagnostics at nesting " + maxNesting
                    + ": " + parsed.diagnostics());
        }
        if (!parsed.dump().contains("FN_DECL") || !parsed.dump().contains("ENTRY")) {
            throw new AssertionError("implementation-method recovery lost its declaration or following entry");
        }
    }

    /**
     * Constructs the deepest representative of every directly recursive script rule.
     *
     * @param depth recursive layer count
     * @return named deterministic bodies
     */
    @NotNull
    private static List<BodyCase> bodies(final int depth) {
        final int blockStatementDepth = Math.max(1, depth - 2);
        final int patternDepth = Math.max(1, depth - 1);
        final int typeDepth = Math.max(1, depth - 2);
        return List.of(
                new BodyCase("parentheses", "(".repeat(depth) + "x" + ")".repeat(depth), "PAREN_EXPR"),
                new BodyCase("blocks", "{ ".repeat(depth) + "x" + " }".repeat(depth), "BLOCK_EXPR"),
                new BodyCase("lists", "[".repeat(depth) + "x" + "]".repeat(depth), "LIST_EXPR"),
                new BodyCase("calls", "f(".repeat(depth) + "x" + ")".repeat(depth), "CALL_EXPR"),
                new BodyCase("interpolations", "\"\\{".repeat(depth) + "x" + "}\"".repeat(depth), "TEMPLATE_EXPR"),
                new BodyCase("assignment blocks", "a = { ".repeat(blockStatementDepth) + "1"
                        + "; a }".repeat(blockStatementDepth) + "; a", "ASSIGN_STMT"),
                new BodyCase("let blocks", "let a = { ".repeat(blockStatementDepth) + "1"
                        + "; a }".repeat(blockStatementDepth) + "; a", "LET_STMT"),
                new BodyCase("patterns", "|" + "(".repeat(patternDepth) + "a"
                        + ",)".repeat(patternDepth) + "| x", "TUPLE_PATTERN"),
                new BodyCase("type arguments", "|x: " + "T<".repeat(typeDepth) + "U"
                        + ">".repeat(typeDepth) + "| x", "TYPE_ARGUMENTS"));
    }

    /**
     * Names one generated body so a future failure identifies its grammar family.
     *
     * @param name grammar family
     * @param body body source
     * @param expectedKind node kind that proves the recursive form was parsed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record BodyCase(@NotNull String name, @NotNull String body, @NotNull String expectedKind) {
    }
}
