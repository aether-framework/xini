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
 * Leads from the declaration of a name to its uses.
 *
 * <p>{@link de.splatgames.aether.xini.intellij.usages.XiniDeclarations} tells the platform which names in a file are
 * declared there, so Go to Declaration on such a name shows its uses. The language server finds them:
 * {@link de.splatgames.aether.xini.intellij.usages.XiniUsageSearcher} asks it the way Find Usages does.
 * Right after a file is opened the server may still start; the search then waits, and
 * {@link de.splatgames.aether.xini.intellij.usages.XiniStartingNavigation} repeats the way from a use to its
 * declaration.
 */
package de.splatgames.aether.xini.intellij.usages;
