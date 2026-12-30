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
 * The structure of a XINI file in the IDE: the structure view, the breadcrumbs with the lines that stick to the top,
 * and the parts that fold.
 *
 * <p>Everything here is read from the platform's tree of the file, so it is there as soon as a file opens and covers
 * scripts and library texts. The language server offers an outline and folds of its own to other editors; the plugin
 * turns those off, so nothing appears twice.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
package de.splatgames.aether.xini.intellij.structure;
