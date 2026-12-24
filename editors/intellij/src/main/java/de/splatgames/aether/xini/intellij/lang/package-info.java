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
 * Gives XINI files a language and a tree in the IntelliJ Platform, both made with XINI's own parser.
 *
 * <p>{@code XiniTreeSource} chooses the language level of a text as the language server does and parses it. The tree is
 * the only source of the tokens the platform sees, because the parser renames and joins tokens of the lexer:
 * {@code XiniTreeTokens} lists them, {@code XiniTreeLexer} hands them to the platform, and {@code XiniTreeReplay} plays
 * the nodes. {@code XiniElementTypes} names each XINI kind for the platform.
 *
 * <p>{@link de.splatgames.aether.xini.intellij.lang.XiniParserDefinition} registers the language. The platform asks
 * {@code XiniFileElementType} for the content of a file, and {@code XiniPsiTree} builds it.
 * {@link de.splatgames.aether.xini.intellij.lang.XiniPsiFile} is the file; the elements below it have no names and no
 * references, because the language server resolves names.
 *
 * <p>The editor asks for tokens from the middle of a text after each key press.
 * {@link de.splatgames.aether.xini.intellij.lang.XiniEditorLexer} answers from XINI's token stream, which can start
 * there.
 */
package de.splatgames.aether.xini.intellij.lang;
