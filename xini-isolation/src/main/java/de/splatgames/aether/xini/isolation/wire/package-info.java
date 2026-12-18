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
 * Defines bounded JSON payloads exchanged with a XINI isolation worker.
 *
 * <p>Values use a flat post-order node table so legal XINI nesting remains below transport JSON-depth limits. Decode
 * failures contain only fixed reason text and structural pointers; value payloads are never copied into an error view.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
package de.splatgames.aether.xini.isolation.wire;

import org.jetbrains.annotations.ApiStatus;
