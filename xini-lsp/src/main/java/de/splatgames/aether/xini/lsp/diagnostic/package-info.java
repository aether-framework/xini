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
 * Declares the XINI diagnostic codes raised by the language server itself.
 *
 * <p>The identifiers are stable like every XINI code: a client sees them in the diagnostics the server publishes. The
 * Java type that declares them is internal to the server like every other type of the module.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
@ApiStatus.Internal
package de.splatgames.aether.xini.lsp.diagnostic;

import org.jetbrains.annotations.ApiStatus;
