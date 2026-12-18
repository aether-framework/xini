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

package de.splatgames.aether.xini.store;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes bounded file context, paths, values, and operation selection through the planner.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EditPlannerFuzzTest {

    /**
     * Maximum value text retained from one fuzz input.
     */
    private static final int MAX_VALUE_LENGTH = 512;
    /**
     * Maximum contextual file text retained from one fuzz input.
     */
    private static final int MAX_CONTEXT_LENGTH = 2_048;
    /**
     * Marker proving that pre-existing secret source text is not exposed.
     */
    private static final String OLD_SECRET = "stored-fuzz-secret-a73c";
    /**
     * Prefix that makes an arbitrary caller secret distinguishable from structural result text.
     */
    private static final String NEW_SECRET_PREFIX = "caller-fuzz-secret-b91e-";

    /**
     * Plans arbitrary bounded changes and checks result and secret diagnostic invariants.
     *
     * @param data fuzzed flags, path discriminator, value text, and file context
     */
    @FuzzTest(maxDuration = "30s")
    void planArbitraryChanges(@NotNull final FuzzedDataProvider data) {
        final boolean secret = data.consumeBoolean();
        final boolean remove = data.consumeBoolean();
        final boolean existing = data.consumeBoolean();
        final int discriminator = data.consumeInt();
        final String valueText = data.consumeString(MAX_VALUE_LENGTH);
        final String newSecret = NEW_SECRET_PREFIX + valueText;
        final String context = data.consumeRemainingAsString();
        final String keyName = "fuzz" + Integer.toUnsignedString(discriminator, 16);
        final XiniPath path = XiniPath.of(keyName);
        final String text = source(valueText.startsWith("#xini") ? valueText : context, keyName, secret, existing);
        final EditPlanner planner;
        try {
            planner = planner(text);
        } catch (final IllegalStateException failure) {
            assertThat(failure).hasMessage("a failed load has no editable source state");
            return;
        }
        final PlanResult result = remove
                ? planner.planRemove(path, commentPolicy(discriminator), ChangeLog.empty())
                : planner.planSet(path, secret ? XiniValue.secret(XiniValue.of(newSecret))
                        : XiniValue.of(valueText), ChangeLog.empty());
        final ChangeLog log = result.applyTo(ChangeLog.empty());

        assertThat(log.size()).isLessThanOrEqualTo(1);
        if (result.outcome() == PlanResult.Outcome.REFUSED) {
            assertThat(result.diagnostics()).filteredOn(diagnostic -> diagnostic.severity() == Severity.ERROR)
                    .hasSize(1);
        }
        if (secret) {
            final String observable = result + " " + result.diagnostics() + " " + log;
            assertThat(observable).doesNotContain(OLD_SECRET, newSecret);
        }
    }

    @Test
    @DisplayName("version-marked corpus payloads exercise modifiers and class-path includes")
    void reachesStructuralCorpusShapes() {
        final String volatileSource = source("#xini 1\nvolatile key = 1\n", "generated", false, false);
        final PlanResult volatileResult = planner(volatileSource).planSet(XiniPath.of("key"), XiniValue.of(2),
                ChangeLog.empty());
        final PlanResult includedResult = planner("#xini 1\n#include 'basic'\n").planSet(XiniPath.of("key"),
                XiniValue.of(2), ChangeLog.empty());

        assertThat(volatileResult.outcome()).isEqualTo(PlanResult.Outcome.VOLATILE);
        assertThat(includedResult.outcome()).isEqualTo(PlanResult.Outcome.VOLATILE);
    }

    /**
     * Selects a comment policy without coupling the input format to enum declaration order.
     *
     * @param discriminator arbitrary input discriminator
     * @return one comment policy
     */
    @NotNull
    private static CommentPolicy commentPolicy(final int discriminator) {
        return switch (Math.floorMod(discriminator, 3)) {
            case 0 -> CommentPolicy.ATTACHED;
            case 1 -> CommentPolicy.SAME_LINE;
            default -> CommentPolicy.NONE;
        };
    }

    /**
     * Builds one bounded source whose arbitrary context reaches the XINI parser as structure.
     *
     * <p>The generated key is optional so the same fuzz input family exercises both updates and insertion placement.
     * A complete version-marked payload remains the complete file so corpus inputs can reach modifiers and includes;
     * other context retains CR and CRLF spellings, sections, and conditional directives instead of becoming comments.
     *
     * @param context arbitrary file text
     * @param keyName generated normalized key
     * @param secret whether the generated key is secret
     * @param existing whether the generated key is appended as an existing entry
     * @return complete source text
     */
    @NotNull
    private static String source(@NotNull final String context, @NotNull final String keyName,
                                 final boolean secret, final boolean existing) {
        final int proposedEnd = Math.min(context.length(), MAX_CONTEXT_LENGTH);
        final int cutoff = (proposedEnd > 0 && proposedEnd < context.length()
                && Character.isHighSurrogate(context.charAt(proposedEnd - 1))) ? proposedEnd - 1 : proposedEnd;
        final String bounded = context.substring(0, cutoff);
        final StringBuilder result = new StringBuilder(bounded.length() + keyName.length() + 64);
        if (bounded.startsWith("#xini")) {
            result.append(bounded);
        } else {
            result.append("#xini 1\n").append(bounded);
        }
        if (!bounded.isEmpty() && !bounded.endsWith("\n") && !bounded.endsWith("\r")) {
            result.append('\n');
        }
        if (!existing) {
            return result.toString();
        }
        if (secret) {
            result.append("secret ");
        }
        return result.append(keyName).append(" = \"").append(OLD_SECRET).append("\"\n").toString();
    }

    /**
     * Loads one fuzz document and builds its planner.
     *
     * @param text complete valid source
     * @return configured planner
     */
    @NotNull
    private static EditPlanner planner(@NotNull final String text) {
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8,
                LoadLimits.defaults().maxFileBytes());
        final ResourceResolver memory = XiniResolvers.memory(
                Map.of("fuzz.xini", text.getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceResolver classpath = XiniResolvers.classpath(EditPlannerFuzzTest.class, decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(XiniResolvers.chain(List.of(memory, classpath)));
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("fuzz.xini", null);
        final LoadKey key = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
                .build();
        return EditPlanner.builder(evaluator, key).build();
    }
}
