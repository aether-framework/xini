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
 * Describes what the files of one load can do, without running any of it: the immutable report of the query
 * {@code XiniScriptQueries.AUDIT} and its rows.
 *
 * <p>A report lists the files with their script modes and content hashes, the include requests, the script sites, the
 * symbols that the files read, the keys that one file overrides in another and the paths of secret keys. Every row
 * holds names, flags and positions only: no value of a key, no script text, no source line and no byte of a secret.
 * Positions are the UTF-16 offset of the start of a key path, an item or a directive in its file, with the line and
 * the column of that offset counted from one, the column in code points.
 *
 * <p>Every list of a row is an unmodifiable, null-free copy. Rows compare by value, and their hash codes depend on no
 * identity hash, so equal loads give equal reports in every run.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
package de.splatgames.aether.xini.script.audit;

import org.jetbrains.annotations.ApiStatus;
