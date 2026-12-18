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
 * Loads XINI and INI sources and provides thread-safe configuration reads.
 *
 * <p>{@link de.splatgames.aether.xini.Xini} is the first-step facade. A loaded
 * {@link de.splatgames.aether.xini.XiniConfig} exposes the fixed required, fallback and nullable getter triad, while a
 * {@link de.splatgames.aether.xini.live.XiniSnapshot} retains one immutable revision. Throwing operations report the
 * stable code and bounded rendering through {@link de.splatgames.aether.xini.exception.XiniException} subclasses.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeLoadFile :
 * final XiniConfig config = Xini.load(file);
 * return config.getString("general.name");
 * }
 * <!-- @formatter:on -->
 */
package de.splatgames.aether.xini;
