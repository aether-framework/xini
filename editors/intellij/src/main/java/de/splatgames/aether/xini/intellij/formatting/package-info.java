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
 * Lets the language server lay out XINI files.
 *
 * <p>{@link de.splatgames.aether.xini.intellij.formatting.XiniFormattingService} takes every request of the platform to
 * format a file: Reformat Code, the dialog of Reformat File, saving and committing. Without it the platform would ask a
 * server only that registers formatting for the file while it runs, and report a file as formatted otherwise.
 * {@link de.splatgames.aether.xini.intellij.formatting.XiniAskedFormatting} knows whether the user waits for a message.
 */
package de.splatgames.aether.xini.intellij.formatting;
