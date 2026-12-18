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

package de.splatgames.aether.xini.examples.isolation;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.isolation.IsolationSettings;
import de.splatgames.aether.xini.isolation.XiniIsolation;
import de.splatgames.aether.xini.isolation.XiniWorkerTask;
import de.splatgames.aether.xini.isolation.wire.QuantityCatalog;
import de.splatgames.aether.xini.isolation.wire.WireValue;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.List;

/**
 * Contains compiled examples for the XINI isolation API.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class IsolationExamples {

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private IsolationExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Creates finite worker settings.
     *
     * @return the configured worker count and wall time
     */
    @NotNull
    public static String isolationSettings() {
        // @formatter:off
        // @start region="isolationSettings"
        final IsolationSettings settings = IsolationSettings.defaults()
                .withWorkers(2)
                .withHeapBytes(512L * 1024 * 1024)
                .withWallTime(Duration.ofSeconds(30));
        final long seconds = settings.wallTime().toSeconds();
        return settings.workers() + " workers, " + seconds + " s";   // 2 workers, 30 s
        // @end
        // @formatter:on
    }

    /**
     * Loads a file whose computed key is evaluated in a worker process.
     *
     * @return the computed value
     */
    public static int xiniIsolation() {
        // @formatter:off
        // @start region="xiniIsolation"
        try (XiniIsolation isolation = XiniIsolation.builder()
                .settings(IsolationSettings.defaults().withWorkers(1))
                .build()) {
            final XiniConfig config = Xini.loader()
                    .executor(isolation)
                    .build()
                    .load(XiniSource.text("app.xini", "#xini 1\n#scripts allow\nport: int = 8080\n"
                            + "next: int = ${ self.port + 1 }\n"));
            return config.getInt("next");   // 8081, computed in a worker process
        }
        // @end
        // @formatter:on
    }

    /**
     * Loads a file whose script calls a host function that the worker task grants.
     *
     * @return the computed value
     */
    public static long isolationTask() {
        // @formatter:off
        // @start region="isolationTask"
        try (XiniIsolation isolation = XiniIsolation.builder()
                .task(PricingTask.class)
                .build()) {
            final XiniConfig config = Xini.loader()
                    .executor(isolation)
                    .load(XiniSource.text("shop.xini", """
                            #xini 1
                            #scripts allow
                            script {
                              extern fn withTax(cents: long) -> long;
                            }
                            price: long = ${ host::withTax(1000) }
                            """));
            return config.getLong("price");   // 1190, computed in a worker process
        }
        // @end
        // @formatter:on
    }

    /**
     * Reads a computed key whose script never ends, under a short wall time of the worker.
     *
     * @return the code of the failed read
     */
    @NotNull
    public static String isolationWallTime() {
        // @formatter:off
        // @start region="isolationWallTime"
        final IsolationSettings settings = IsolationSettings.defaults()
                .withWallTime(Duration.ofSeconds(2));
        try (XiniIsolation isolation = XiniIsolation.builder().settings(settings).build()) {
            final XiniConfig config = Xini.loader()
                    .limits(XiniLimits.defaults().withMaxScriptSteps(Long.MAX_VALUE))
                    .executor(isolation)
                    .load(XiniSource.text("app.xini", "#xini 1\n#scripts allow\n"
                            + "spin: int = ${ loop { } }\n"));
            config.getInt("spin");
            return "computed";
        } catch (final XiniScriptFailedException exception) {
            return exception.code();   // XINI6005
        }
        // @end
        // @formatter:on
    }

    /**
     * Round-trips one model value through the flat wire carrier.
     *
     * @return whether the resolved value equals the original
     */
    public static boolean wireValue() {
        // @formatter:off
        // @start region="wireValue"
        final XiniValue value = XiniValue.of(List.of(XiniValue.of(1), XiniValue.of(2)));
        final WireValue wire = WireValue.encode(value, QuantityCatalog.empty());
        return wire.resolve(QuantityCatalog.empty()).equals(value);   // true
        // @end
        // @formatter:on
    }
    // @formatter:off
    // @start region="isolationPricingTask"
    /**
     * Runs the scripts of a shop configuration in a worker, with one host function that adds the sales tax.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class PricingTask extends XiniWorkerTask {

        /**
         * Grants the host function {@code withTax} to the scripts the worker runs.
         */
        public PricingTask() {
            super(ScriptPolicy.allow()
                    .function(HostSignature.of("withTax",
                                    FunctionResultType.of(XiniType.LONG), XiniType.LONG),
                            call -> HostResult.of(XiniValue.of(call.getLong(0) * 119L / 100L)))
                    .build());
        }
    }
    // @end
    // @formatter:on
}
