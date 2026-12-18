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

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.xini.isolation.XiniWorkerTask;
import org.jetbrains.annotations.NotNull;

/**
 * Worker task of the isolated execution tier: runs the scripts of a case with the grants of its host.
 *
 * <p>A policy holds host-function bodies and does not travel, so every case host gets its own isolation, and the task
 * rebuilds the policy from the canonical key of the host. In the test process the key is bound to {@link #HOST} while
 * the isolation is built; in the worker process it is the value of the environment variable {@link #HOST_VARIABLE},
 * which the isolation passes to every worker it starts.
 *
 * <p>The worker pool also constructs the task in the test process on every submission, only to reach its codecs, and
 * neither the binding nor the variable is present there. That instance gets the key {@link #CODECS_ONLY}, which
 * grants nothing; it never runs a script.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CaseWorkerTask extends XiniWorkerTask {

    /**
     * Name of the environment variable that carries the host key into a worker process.
     */
    static final String HOST_VARIABLE = "XINI_CASE_HOST";

    /**
     * Key of a task constructed only for its codecs, in the test process outside the build of an isolation.
     */
    static final String CODECS_ONLY = "{\"ceiling\":\"deny\"}";

    /**
     * Host key bound in the test process while an isolation instantiates its task.
     */
    static final ScopedValue<String> HOST = ScopedValue.newInstance();

    /**
     * Creates the task of the host whose key is bound or passed through the environment.
     */
    public CaseWorkerTask() {
        super(IsolatedTiers.policy(CaseHost.parse(Json.parse(currentKey()), "isolated tier")));
    }

    /**
     * Returns the key of the host this task serves.
     *
     * @return the bound key, the one of the environment, or {@link #CODECS_ONLY} if neither is present
     */
    @NotNull
    private static String currentKey() {
        if (HOST.isBound()) {
            return HOST.get();
        }
        final String key = System.getenv(HOST_VARIABLE);
        return key == null ? CODECS_ONLY : key;
    }
}
