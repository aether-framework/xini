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
 * Defines what a host grants to scripts: its functions, its clock, its random numbers and its environment.
 *
 * <p>{@link de.splatgames.aether.xini.runtime.host.ScriptPolicy} collects the ceiling and the grants of one loader.
 * {@link de.splatgames.aether.xini.runtime.host.HostFunction} is the code a script reaches as {@code host::name(..)};
 * it reads its arguments from a {@link de.splatgames.aether.xini.runtime.host.HostCall} and answers with a
 * {@link de.splatgames.aether.xini.runtime.host.HostResult}.
 * {@link de.splatgames.aether.xini.runtime.host.XiniCapabilities} turns a policy into the static grants a load
 * checks declarations against and into the capability set a run holds.
 *
 * <p>Nothing a host hands in leaves through these types again: no {@code toString} shows a function argument, a
 * returned value, an error value or the value of an environment variable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
package de.splatgames.aether.xini.runtime.host;

import org.jetbrains.annotations.ApiStatus;
