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
 * Answers completion requests on a XINI document.
 *
 * <p>{@code CaretContext} says what may stand at the caret, and one source per
 * kind of item answers it. Types are public only so the neighboring registration package can compose them. They are
 * implementation details of the experimental language-server API.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
@ApiStatus.Internal
package de.splatgames.aether.xini.lsp.completion;

import org.jetbrains.annotations.ApiStatus;
