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

package de.splatgames.aether.xini.examples.scenario;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * Loads generated files at and one beyond every nesting limit, through the facade, and reads a value from each.
 *
 * <p>The class runs in the default test execution and, with {@code -Daether.deepNesting.skip=false}, again with the
 * interpreter only and 1 MiB stacks. A file at a limit loads and yields its value; a file one beyond yields the code
 * of that limit. Neither ends in a {@link StackOverflowError}. The script checker accepts 256 levels whatever the
 * syntax limits say, and a script nested to the ceiling is parsed on a 16 MiB thread, the stack the syntax module
 * sizes its ceiling for.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("deep-nesting")
class DeepNestingScenarioTest {

    /**
     * The syntax limits with every nesting limit at its published ceiling.
     */
    private static final SyntaxLimits CEILINGS = SyntaxLimits.defaults()
            .withMaxPathDepth(SyntaxLimits.MAX_PATH_DEPTH_CEILING)
            .withMaxNesting(SyntaxLimits.MAX_NESTING_CEILING)
            .withMaxConditionalNesting(SyntaxLimits.MAX_NESTING_CEILING)
            .withMaxConditionNesting(SyntaxLimits.MAX_NESTING_CEILING);

    /**
     * The thread stack, 16 MiB, on which a script nested to the ceiling is parsed.
     */
    private static final long CEILING_STACK_BYTES = 16L * 1_024L * 1_024L;

    /**
     * The bound on one load on the ceiling stack.
     */
    private static final long JOIN_MILLIS = 60_000L;

    @Test
    @DisplayName("a section path of the default depth loads and its key reads")
    void sectionPathAtDefault() {
        assertEquals(32, SyntaxLimits.defaults().maxPathDepth());
        assertSectionPath(SyntaxLimits.defaults(), 32);
    }

    @Test
    @DisplayName("a section path of the ceiling depth loads and its key reads")
    void sectionPathAtCeiling() {
        assertEquals(1_024, SyntaxLimits.MAX_PATH_DEPTH_CEILING);
        assertSectionPath(CEILINGS, 1_024);
    }

    @Test
    @DisplayName("a section path one beyond the default depth is refused")
    void sectionPathBeyondDefault() {
        assertCodes(List.of("XINI0040"), load(SyntaxLimits.defaults(), sectionPath(32)));
    }

    @Test
    @DisplayName("a section path one beyond the ceiling depth is refused")
    void sectionPathBeyondCeiling() {
        assertCodes(List.of("XINI0040"), load(CEILINGS, sectionPath(1_024)));
    }

    @Test
    @DisplayName("a list nested to the default limit loads")
    void listAtDefault() {
        assertEquals(128, SyntaxLimits.defaults().maxNesting());
        final XiniLoadResult result = load(SyntaxLimits.defaults(), nestedList(128));
        assertCodes(List.of(), result);
        assertEquals(7, result.config().getInt("inventory.page_size"));
        assertNestedBins(result, 128);
    }

    @Test
    @DisplayName("a list nested to the ceiling loads")
    void listAtCeiling() {
        assertEquals(512, SyntaxLimits.MAX_NESTING_CEILING);
        final XiniLoadResult result = load(CEILINGS, nestedList(512));
        assertCodes(List.of(), result);
        assertEquals(7, result.config().getInt("inventory.page_size"));
        assertNestedBins(result, 512);
    }

    @Test
    @DisplayName("a list nested one beyond the default limit or the ceiling is refused")
    void listBeyondLimits() {
        assertCodes(List.of("XINI0040"), load(SyntaxLimits.defaults(), nestedList(129)));
        assertCodes(List.of("XINI0040"), load(CEILINGS, nestedList(513)));
    }

    @Test
    @DisplayName("conditional groups nested to the default limit and to the ceiling load")
    void conditionalGroupsAtLimits() {
        assertEquals(64, SyntaxLimits.defaults().maxConditionalNesting());
        final XiniLoadResult atDefault = load(SyntaxLimits.defaults(), nestedGroups(64));
        assertCodes(List.of(), atDefault);
        assertEquals(7, atDefault.config().getInt("deep"));
        final XiniLoadResult atCeiling = load(CEILINGS, nestedGroups(512));
        assertCodes(List.of(), atCeiling);
        assertEquals(7, atCeiling.config().getInt("deep"));
    }

    @Test
    @DisplayName("conditional groups nested one beyond the default limit or the ceiling are refused")
    void conditionalGroupsBeyondLimits() {
        assertCodes(List.of("XINI1713"), load(SyntaxLimits.defaults(), nestedGroups(65)));
        assertCodes(List.of("XINI1713"), load(CEILINGS, nestedGroups(513)));
    }

    @Test
    @DisplayName("a condition in parentheses to the default limit loads")
    void conditionAtDefault() {
        assertEquals(64, SyntaxLimits.defaults().maxConditionNesting());
        final XiniLoadResult atDefault = load(SyntaxLimits.defaults(), nestedCondition(64));
        assertCodes(List.of(), atDefault);
        assertEquals(7, atDefault.config().getInt("deep"));
    }

    @Test
    @DisplayName("a condition at the ceiling is clamped to one less than the list nesting limit")
    void conditionAtCeiling() {
        // The parser accepts at most min(maxConditionNesting, maxNesting - 1) parentheses: a condition is parsed as an
        // expression inside one level of the general nesting bound. With both limits at 512 that is 511, not 512.
        final int clamp = Math.min(CEILINGS.maxConditionNesting(), CEILINGS.maxNesting() - 1);
        assertEquals(511, clamp);
        final XiniLoadResult atClamp = load(CEILINGS, nestedCondition(clamp));
        assertCodes(List.of(), atClamp);
        assertEquals(7, atClamp.config().getInt("deep"));
        assertCodes(List.of("XINI1725"), load(CEILINGS, nestedCondition(clamp + 1)));
    }

    @Test
    @DisplayName("a condition in parentheses one beyond the default limit is refused")
    void conditionBeyondDefault() {
        assertCodes(List.of("XINI1725"), load(SyntaxLimits.defaults(), nestedCondition(65)));
    }

    @Test
    @DisplayName("a script nested to the default limit is evaluated")
    void scriptAtDefault() {
        final XiniLoadResult result = load(SyntaxLimits.defaults(), nestedScript(127));
        assertCodes(List.of(), result);
        assertEquals(1, result.config().getInt("pool.workers"));
    }

    @Test
    @DisplayName("under the ceilings a script is evaluated up to the depth the checker accepts")
    void scriptAtCheckerBound() {
        final XiniLoadResult result = load(CEILINGS, nestedScript(254));
        assertCodes(List.of(), result);
        assertEquals(1, result.config().getInt("pool.workers"));
        assertCodes(List.of("XINI2118"), load(CEILINGS, nestedScript(255)));
    }

    @Test
    @DisplayName("a script nested to the ceiling is refused by the checker, on a stack sized for the ceiling")
    void scriptAtCeiling() throws InterruptedException {
        assertEquals(List.of("XINI2118"), onCeilingStack(() -> load(CEILINGS, nestedScript(511)).codes()));
    }

    @Test
    @DisplayName("a script nested one beyond the default limit or the ceiling is refused")
    void scriptBeyondLimits() throws InterruptedException {
        assertCodes(List.of("XINI2118"), load(SyntaxLimits.defaults(), nestedScript(128)));
        assertEquals(List.of("XINI2118", "XINI2118"),
                onCeilingStack(() -> load(CEILINGS, nestedScript(512)).codes()));
    }

    /**
     * Runs a load on a platform thread with the stack the syntax module measures for its ceilings.
     *
     * <p>The script parser descends recursively; a file nested to {@link SyntaxLimits#MAX_NESTING_CEILING} needs
     * more than the default thread stack.
     *
     * @param load the load, returning its codes
     * @return the codes of the load
     * @throws InterruptedException if the bounded join is interrupted
     */
    @NotNull
    private static List<String> onCeilingStack(@NotNull final Supplier<List<String>> load)
            throws InterruptedException {
        final AtomicReference<Object> outcome = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                outcome.set(load.get());
            } catch (final RuntimeException | Error failure) {
                outcome.set(failure);
            }
        }, "deep-nesting-ceiling", CEILING_STACK_BYTES);
        thread.setDaemon(true);
        thread.start();
        thread.join(JOIN_MILLIS);
        assertFalse(thread.isAlive(), "the load finished within " + JOIN_MILLIS + " ms");
        final Object result = outcome.get();
        if (result instanceof final Throwable failure) {
            throw new AssertionError("the load threw", failure);
        }
        @SuppressWarnings("unchecked")
        final List<String> codes = (List<String>) result;
        return codes;
    }

    /**
     * Reads the deeply nested list {@code inventory.bins} back level by level.
     *
     * <p>Every level holds exactly one list, and the innermost one holds the number 1.
     *
     * @param result the load result of {@link #nestedList(int)}
     * @param depth the number of nested lists the file declares
     */
    private static void assertNestedBins(@NotNull final XiniLoadResult result, final int depth) {
        XiniValue value = result.config().getValue("inventory.bins");
        for (int level = 0; level < depth; level++) {
            final List<XiniValue> elements = assertInstanceOf(XiniValue.ListValue.class, value).elements();
            assertEquals(1, elements.size());
            value = elements.getFirst();
        }
        assertEquals(BigInteger.ONE, assertInstanceOf(XiniValue.Int.class, value).value());
    }

    /**
     * Loads a generated file with the given syntax limits, the symbol {@code ON} and scripts granted.
     *
     * @param limits the syntax limits of the load
     * @param text the generated file
     * @return the load result
     */
    @NotNull
    private static XiniLoadResult load(@NotNull final SyntaxLimits limits, @NotNull final String text) {
        return Xini.loader()
                .limits(XiniLimits.defaults().withSyntax(limits))
                .scripts(ScriptMode.ALLOW)
                .define("ON", true)
                .tryLoad(XiniSource.text("deep.xini", text));
    }

    /**
     * Asserts the codes of a load result.
     *
     * @param expected the codes in report order
     * @param result the load result
     */
    private static void assertCodes(@NotNull final List<String> expected, @NotNull final XiniLoadResult result) {
        assertEquals(expected, result.codes(), result::render);
    }

    /**
     * Loads a section path of a depth and reads the key below it.
     *
     * @param limits the syntax limits of the load
     * @param depth the number of segments of the key path, section and key together
     */
    private static void assertSectionPath(@NotNull final SyntaxLimits limits, final int depth) {
        final XiniLoadResult result = load(limits, sectionPath(depth - 1));
        assertCodes(List.of(), result);
        final String section = String.join(".", Collections.nCopies(depth - 1, "a"));
        assertEquals(7, result.config().getInt(section + ".k"));
        assertFalse(result.config().section(section).isComputed("k"));
    }

    /**
     * Generates a file with one section header of a depth and one key.
     *
     * @param depth the number of segments of the section header
     * @return the file
     */
    @NotNull
    private static String sectionPath(final int depth) {
        return "#xini 1\n[" + String.join(".", Collections.nCopies(depth, "a")) + "]\nk = 7\n";
    }

    /**
     * Generates a file with a list nested to a depth and a key after it.
     *
     * @param depth the number of nested lists
     * @return the file
     */
    @NotNull
    private static String nestedList(final int depth) {
        return "#xini 1\n[inventory]\nbins = " + "[".repeat(depth) + "1" + "]".repeat(depth) + "\npage_size = 7\n";
    }

    /**
     * Generates a file with conditional groups nested to a depth around one key.
     *
     * @param depth the number of nested groups
     * @return the file
     */
    @NotNull
    private static String nestedGroups(final int depth) {
        return "#xini 1\n" + "#if ON\n".repeat(depth) + "deep = 7\n" + "#endif\n".repeat(depth);
    }

    /**
     * Generates a file with one condition in nested parentheses around one key.
     *
     * @param depth the number of parentheses
     * @return the file
     */
    @NotNull
    private static String nestedCondition(final int depth) {
        return "#xini 1\n#if " + "(".repeat(depth) + "ON" + ")".repeat(depth) + "\ndeep = 7\n#endif\n";
    }

    /**
     * Generates a file with a computed key whose expression is nested in parentheses.
     *
     * @param depth the number of parentheses
     * @return the file
     */
    @NotNull
    private static String nestedScript(final int depth) {
        return "#xini 1\n#scripts allow\n\n[pool]\nworkers: int = ${ " + "(".repeat(depth) + "1" + ")".repeat(depth)
                + " }\n";
    }
}
