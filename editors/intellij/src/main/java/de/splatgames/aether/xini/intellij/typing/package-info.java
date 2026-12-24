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
 * What the keys do in an editor with XINI: comments, brackets, quotes, Enter and the closing bracket.
 *
 * <p>Every key works at once. It looks at the coloured tokens of the editor, which are up to date after each character,
 * and never at the language server. Only commenting reads the tree of the file.
 */
package de.splatgames.aether.xini.intellij.typing;
