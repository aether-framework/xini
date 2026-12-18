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
 * Provides the tutorial: the configuration of the game server {@code harbor}, grown in seven parts.
 *
 * <p>{@link de.splatgames.aether.xini.examples.tutorial.HarborTutorial} has one method per part. Each part reads the
 * complete {@code config/} directory of that part from the resource package of the same name, so that a reader can
 * copy it at any step. Part 1 reads a plain INI file; part 2 makes it typed XINI; part 3 adds sub-sections; part 4 a
 * unit of the game's own; part 5 splits the file; part 6 binds it to records; part 7 changes a value and saves it.
 */
package de.splatgames.aether.xini.examples.tutorial;
