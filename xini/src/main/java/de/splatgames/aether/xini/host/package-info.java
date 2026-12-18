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

/**
 * Hands Aether Nodes types to a host: framework resolvers and a cancellation token for the loader, and the framework
 * diagnostics behind facade diagnostics.
 *
 * <p>Every other public package of the facade can be used without knowing that Aether Nodes exists; this is the one
 * that names its types. {@link de.splatgames.aether.xini.host.XiniHostOptions} reaches the loader through
 * {@link de.splatgames.aether.xini.load.XiniLoader.Builder#host(de.splatgames.aether.xini.host.XiniHostOptions)};
 * {@link de.splatgames.aether.xini.host.XiniHost} reads diagnostics of results, exceptions and snapshots.
 *
 * <p>The package is experimental as a whole. Signatures and contracts may change before it becomes stable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
package de.splatgames.aether.xini.host;

import org.jetbrains.annotations.ApiStatus;
