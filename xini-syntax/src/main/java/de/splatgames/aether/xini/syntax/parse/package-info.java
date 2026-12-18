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
 * Parses token streams of XINI source files into lossless syntax trees.
 *
 * <p>Public parsing retains embedded script forms as opaque bodies by default. Callers may opt into structured script
 * parsing to build expression, pattern, statement, declaration and type nodes within the boundaries established by the
 * lexer. Parsing only structures inert source text; it never evaluates a script.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
package de.splatgames.aether.xini.syntax.parse;

import org.jetbrains.annotations.ApiStatus;
