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
 * Checks script bodies and lowers them to the typed tree.
 *
 * <p>The type checker is bidirectional and local to one body: an expected type flows into an expression, and the
 * types of locals and adaptable literals are solved by unification inside the body. No type is inferred across keys
 * or across functions, because every signature is written. The result is a tree of
 * {@link de.splatgames.aether.xini.script.hir.HirExpr} nodes plus the diagnostics found on the way.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
package de.splatgames.aether.xini.script.check;

import org.jetbrains.annotations.ApiStatus;
