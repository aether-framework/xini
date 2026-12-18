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
 * Compiles checked XINI script bodies to a tree of Java closures that runs on the Aether Nodes execution context.
 *
 * <p>{@link de.splatgames.aether.xini.runtime.compile.ClosureBackend} is the entry point. Compiled code charges steps,
 * call levels and allocation units as the language defines them and reports a trap at the operation that failed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
package de.splatgames.aether.xini.runtime.compile;

import org.jetbrains.annotations.ApiStatus;
