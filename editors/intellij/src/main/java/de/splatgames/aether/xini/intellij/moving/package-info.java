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
 * Selects and moves whole declarations of a XINI file in the editor.
 *
 * <p>All answers come from the tree of the file, so they are there at once, also before the language server has started
 * and in the texts of the XINI library. {@code XiniNodes} walks the tree, {@code XiniComments} says which comments
 * belong together and to which declaration, and {@code XiniSelection} lists the steps of a growing selection.
 * {@link de.splatgames.aether.xini.intellij.moving.XiniSelectionHandler} hands them to the platform.
 *
 * <p>{@code XiniUnit} finds what moves as a whole, {@code XiniContents} says what a part of a file contains, and
 * {@code XiniMove} decides which lines change places. {@link de.splatgames.aether.xini.intellij.moving.XiniMover} hands
 * the lines to the platform.
 */
package de.splatgames.aether.xini.intellij.moving;
