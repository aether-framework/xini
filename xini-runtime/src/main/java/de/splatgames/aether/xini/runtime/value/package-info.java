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
 * Defines experimental runtime carriers and deterministic scalar operations used inside script evaluation.
 *
 * <p>{@link de.splatgames.aether.xini.runtime.value.Integers},
 * {@link de.splatgames.aether.xini.runtime.value.Floats} and
 * {@link de.splatgames.aether.xini.runtime.value.Conversions} implement the numeric operation families.
 * {@link de.splatgames.aether.xini.runtime.value.XiniList},
 * {@link de.splatgames.aether.xini.runtime.value.XiniMap} and
 * {@link de.splatgames.aether.xini.runtime.value.XiniVariant} are immutable composite carriers whose structural
 * metadata is cached at construction; a changed copy shares its unchanged parts with the original.
 * {@link de.splatgames.aether.xini.runtime.value.Values} performs the iterative boundary conversion to and from
 * model values and defines charged script equality.
 *
 * <p>Factories that construct guest-controlled results use
 * {@link de.splatgames.aether.xini.runtime.value.Charges} before allocating the result. Runtime carriers expose only
 * payload-free summaries; model secrets and unevaluated source do not cross the value boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
package de.splatgames.aether.xini.runtime.value;

import org.jetbrains.annotations.ApiStatus;
