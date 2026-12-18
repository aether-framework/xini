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

package de.splatgames.aether.xini.examples.runtime;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.ActiveLevels;
import de.splatgames.aether.xini.runtime.backend.ScriptEnvironment;
import de.splatgames.aether.xini.runtime.compile.ClosureBackend;
import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.MethodRef;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that the bodies the type checker gives for methods and associated functions compile and run.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CheckedMethodsTest {

    /**
     * Items the bodies use.
     */
    @NotNull
    private static final String ITEMS = """
            struct Point { x: int, y: int }
            impl Point {
                fn make(x: int) -> Point { let y = x + 1; Point { x: x, y: y } }
                fn origin() -> Point { Point::make(0) }
                fn sum(self) -> int { self.x * 10 + self.y }
                fn plus(self, other: Point) -> Point { Point { x: self.x + other.x, y: self.y + other.y } }
                fn countdown(self) -> int {
                    if self.x == 0 { self.y } else { self.plus(Point { x: -1, y: 1 }).countdown() }
                }
            }
            """;

    @ParameterizedTest(name = "{0}")
    @DisplayName("a method and an associated function run as the checker accepted them")
    @CsvSource(delimiter = '~', textBlock = """
            Point::make(1).sum()                                  ~ 12
            Point::origin().sum()                                 ~ 1
            Point { x: 3, y: 4 }.sum()                            ~ 34
            Point::make(1).plus(Point::make(2)).sum()             ~ 35
            Point { x: 5, y: 6 }.plus(Point { x: 1, y: 1 }).y     ~ 7
            Point { x: 40, y: 2 }.countdown()                     ~ 42
            { let make = |x: int| Point::make(x).y; make(7) }     ~ 8
            """)
    void runsCheckedBodies(@NotNull final String body, final int expected) {
        assertEquals(XiniValue.of(expected), run(new CheckedSource(ITEMS + "fn t() -> int { " + body + " }")));
    }

    @Test
    @DisplayName("the receiver of a method is its first parameter, and an associated function has none")
    void givesTheReceiverToMethods() {
        final CheckedSource source = new CheckedSource(ITEMS + "fn t() -> int { 1 }");
        final XiniSymbol.Item point = source.type("Point");

        assertEquals("self", source.method(new MethodRef(point, "sum")).parameters().getFirst().name());
        assertEquals("x", source.method(new MethodRef(point, "make")).parameters().getFirst().name());
        assertTrue(source.method(new MethodRef(point, "origin")).parameters().isEmpty());
    }

    /**
     * Runs the function {@code t} as the body of a computed value.
     *
     * @param source checked script
     * @return its value
     */
    @Nullable
    private static XiniValue run(@NotNull final CheckedSource source) {
        final HirFunction function = source.function("t");
        return ClosureBackend.create(source)
                .compileBody(new CheckedBody((HirExpr.Block) function.body(), function.locals()), "t", false, false)
                .evaluate(ExecutionContext.create(), new NoPaths());
    }

    /**
     * Environment without any readable path.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NoPaths implements ScriptEnvironment {

        /**
         * Rejects the request, because no body reads a path.
         *
         * @param context active execution context
         * @param path requested path
         * @param definingFile file of an {@code m::} read, or {@code null}
         * @return never
         */
        @Nullable
        @Override
        public XiniValue read(@NotNull final ExecutionContext context, @NotNull final XiniPath path,
                              @Nullable final ResourceId definingFile) {
            throw new AssertionError("no path is read");
        }

        /**
         * Returns the counter of active levels, a fresh one for every body because no read evaluates another body.
         *
         * @return a new counter
         */
        @NotNull
        @Override
        public ActiveLevels levels() {
            return new ActiveLevels();
        }

        /**
         * Returns the length limit.
         *
         * @return a limit no body reaches
         */
        @Override
        public int maxLength() {
            return 1_000;
        }
    }
}
