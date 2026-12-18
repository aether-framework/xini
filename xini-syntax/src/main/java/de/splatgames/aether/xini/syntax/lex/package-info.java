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
 * Lexes XINI source text and defines the immutable mode frames that carry lexical context.
 *
 * <p>Lexers in the package are pure functions of source text, the selected language level and an explicit mode stack.
 * INI-level lexers additionally use a loader profile. XINI-level mode frames distinguish the leading directive header,
 * directive arguments and ordinary configuration content; script frames delimit computed values, items and
 * string-template interpolations without interpreting their grammar. The document layer is experimental.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
package de.splatgames.aether.xini.syntax.lex;

import org.jetbrains.annotations.ApiStatus;
