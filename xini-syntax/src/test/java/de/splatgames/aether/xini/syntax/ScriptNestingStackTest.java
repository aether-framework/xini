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

package de.splatgames.aether.xini.syntax;

import de.splatgames.aether.xini.syntax.parse.ScriptParseSupport;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that no nesting form of a script or condition exhausts the stack of a parsing thread, at the ceiling of
 * the nesting limit and far beyond it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptNestingStackTest {

    /**
     * Runs one parse on a thread with the given stack and returns what it produced or what escaped it.
     *
     * @param source document text
     * @param limit nesting limit of the parser
     * @param stackBytes stack size of the parsing thread
     * @return the structured parse, or the throwable that escaped
     * @throws InterruptedException when the wait is interrupted
     */
    @NotNull
    static Object parseOnThread(@NotNull final String source, final int limit, final long stackBytes)
            throws InterruptedException {
        final AtomicReference<Object> outcome = new AtomicReference<>("not finished");
        final SyntaxLimits limits = SyntaxLimits.defaults().withMaxNesting(limit).withMaxConditionNesting(limit)
                .withMaxConditionalNesting(limit).withMaxModeDepth(2_048);
        final Thread thread = new Thread(null, () -> {
            try {
                outcome.set(ScriptParseSupport.parse(source, limits));
            } catch (final Throwable failure) {
                outcome.set(failure);
            }
        }, "deep-parse", stackBytes);
        thread.setDaemon(true);
        thread.start();
        thread.join(60_000L);
        return outcome.get();
    }

    /**
     * Builds a document with one script or condition nested to the given depth.
     *
     * @param form nesting form
     * @param depth nesting depth
     * @return document text
     */
    @NotNull
    static String document(@NotNull final String form, final int depth) {
        final String head = "#xini 1\n#scripts allow\n[s]\n";
        final String fn = head + "fn f() -> int = ";
        return switch (form) {
            case "paren" -> fn + "(".repeat(depth) + "1" + ")".repeat(depth) + "\n";
            case "op" -> fn + "(1 + ".repeat(depth) + "1" + ")".repeat(depth) + "\n";
            case "tuple" -> fn + "(1, ".repeat(depth) + "1" + ")".repeat(depth) + "\n";
            case "call" -> fn + "f(".repeat(depth) + "1" + ")".repeat(depth) + "\n";
            case "list" -> fn + "[".repeat(depth) + "1" + "]".repeat(depth) + "\n";
            case "map" -> fn + "[1: ".repeat(depth) + "1" + "]".repeat(depth) + "\n";
            case "block" -> fn + "{".repeat(depth) + "1" + "}".repeat(depth) + "\n";
            case "stmt" -> head + "fn f() -> int {\n let x = " + "(".repeat(depth) + "1" + ")".repeat(depth)
                    + ";\n x\n}\n";
            case "unary" -> fn + "- ".repeat(depth) + "1\n";
            case "not" -> fn + "!".repeat(depth) + "true\n";
            case "check" -> head + "check c = " + "(".repeat(depth) + "true" + ")".repeat(depth) + "\n";
            case "closure" -> fn + "|x| ".repeat(depth) + "1\n";
            case "if" -> fn + "if true { ".repeat(depth) + "1" + " } else { 2 }".repeat(depth) + "\n";
            case "condition" -> "#xini 1\n#if " + "(".repeat(depth) + "true" + ")".repeat(depth) + "\nk = v\n#endif\n";
            case "conditionNot" -> "#xini 1\n#if " + "!".repeat(depth) + "true\nk = v\n#endif\n";
            case "conditional" -> "#xini 1\n" + "#if true\n".repeat(depth) + "k = v\n" + "#endif\n".repeat(depth);
            case "unclosed" -> fn + "(".repeat(depth) + "\n";
            case "unclosedList" -> fn + "[".repeat(depth) + "\n";
            case "unclosedBlock" -> fn + "{".repeat(depth) + "\n";
            default -> throw new IllegalArgumentException(form);
        };
    }

    /**
     * Every nesting form the parser recurses through.
     */
    private static final String ALL = "paren,op,tuple,call,list,map,block,stmt,unary,not,check,closure,if,condition,"
            + "conditionNot,conditional,unclosed,unclosedList,unclosedBlock";

    /**
     * Forms whose frames are small enough for the full ceiling on a one-megabyte stack, with room to spare.
     *
     * <p>The other forms need about a megabyte or more when their code was compiled quickly, whose frames are larger
     * than interpreted ones, so whether they fit would depend on the timing of the compiler.
     */
    private static final String LIGHT = "unary,not,closure,condition,conditionNot,conditional";

    /**
     * Parses every depth around the limit and far past it and requires a parse, never an error.
     *
     * @param forms comma-separated forms
     * @param limit nesting limit
     * @param stack stack size of the parsing thread
     * @throws InterruptedException when the wait is interrupted
     */
    private static void requireParses(@NotNull final String forms, final int limit, final long stack)
            throws InterruptedException {
        for (final String form : forms.split(",", -1)) {
            for (final int depth : new int[] {limit - 1, limit, limit + 1, 10_000}) {
                final Object outcome = parseOnThread(document(form, depth), limit, stack);
                assertThat(outcome).as(form + " at depth " + depth + " with limit " + limit + " on " + stack)
                        .isInstanceOf(ScriptParseSupport.Parsed.class);
            }
        }
    }

    @ParameterizedTest(name = "limit {0}")
    @DisplayName("a limit of 256 holds on a one-megabyte stack for every form")
    @ValueSource(ints = {256, 255})
    void aLimitOf256HoldsOnOneMegabyte(final int limit) throws InterruptedException {
        requireParses(ALL, limit, 1_048_576L);
    }

    @ParameterizedTest(name = "limit {0}")
    @DisplayName("the default limit of 128 holds on a half-megabyte stack for every form")
    @ValueSource(ints = {128})
    void theDefaultLimitHoldsOnHalfAMegabyte(final int limit) throws InterruptedException {
        requireParses(ALL, limit, 524_288L);
    }

    @ParameterizedTest(name = "limit {0}")
    @DisplayName("the ceiling holds on a one-megabyte stack for the light forms")
    @ValueSource(ints = {512})
    void theCeilingHoldsOnOneMegabyteForLightForms(final int limit) throws InterruptedException {
        requireParses(LIGHT, limit, 1_048_576L);
    }

    @ParameterizedTest(name = "limit {0}")
    @DisplayName("the ceiling holds on a sixteen-megabyte stack for every form")
    @ValueSource(ints = {512})
    void theCeilingHoldsOnSixteenMegabytes(final int limit) throws InterruptedException {
        requireParses(ALL, limit, 16_777_216L);
    }

    @ParameterizedTest(name = "{0} past the limit reports nesting")
    @DisplayName("past the limit the nesting diagnostic is reported")
    @CsvSource({"paren", "list", "map", "block", "condition", "conditional"})
    void pastTheLimitTheNestingDiagnosticIsReported(@NotNull final String form) throws InterruptedException {
        final Object outcome = parseOnThread(document(form, 10_000), 128, 1_048_576L);
        assertThat(outcome).isInstanceOf(ScriptParseSupport.Parsed.class);
        assertThat(((ScriptParseSupport.Parsed) outcome).diagnostics()).as(form).isNotEmpty();
    }
}
