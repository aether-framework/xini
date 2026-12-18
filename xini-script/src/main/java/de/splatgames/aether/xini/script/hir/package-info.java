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
 * Defines the typed tree a script body is lowered to.
 *
 * <p>The tree holds resolved symbols, checker types, local identities and source spans, and nothing that depends on
 * how a body is run: no frame slot and no run-time value type. Every node is an immutable record, so a
 * back end, a printer and a query cache can share and compare trees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
package de.splatgames.aether.xini.script.hir;

import org.jetbrains.annotations.ApiStatus;
