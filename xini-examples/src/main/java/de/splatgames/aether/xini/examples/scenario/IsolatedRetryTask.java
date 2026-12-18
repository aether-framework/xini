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

import de.splatgames.aether.xini.isolation.XiniWorkerTask;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;

/**
 * The worker task of the server: runs the scripts of its configuration with the host function {@code jitter_ms}.
 *
 * <p>A policy holds Java objects and does not travel to a worker process, so the task owns it. The worker creates
 * the task through its public no-argument constructor, which registers {@code jitter_ms} with the signature the file
 * {@code config/retry.xini} declares; the host names the task class to its isolation and adopts the same policy for its
 * own type check of the load.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
// @formatter:off
// @start region="scenarioIsolationTask"
public final class IsolatedRetryTask extends XiniWorkerTask {

    /**
     * Creates the task with scripts granted and {@code jitter_ms} registered.
     *
     * <p>The host function is the one {@link FunctionsScenario} registers; the tests pin both to the same wait.
     */
    public IsolatedRetryTask() {
        // The worker process calls this constructor: the policy is built there, the host only names the class.
        super(ScriptPolicy.allow()
                .function(HostSignature.of("jitter_ms", FunctionResultType.of(XiniType.LONG), XiniType.LONG),
                        call -> HostResult.of(XiniValue.of(10L * call.getLong(0))))
                .build());
    }
}
// @end
// @formatter:on
