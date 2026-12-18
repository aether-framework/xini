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
 * Declares change notifications of a live configuration.
 *
 * <p>A {@link de.splatgames.aether.xini.event.XiniChangeListener} is registered with
 * {@link de.splatgames.aether.xini.XiniConfig#onChange(de.splatgames.aether.xini.event.XiniChangeListener)} and
 * receives one {@link de.splatgames.aether.xini.event.XiniChange} for every published state in which at least one key
 * differs from the state before it. The returned {@link de.splatgames.aether.xini.event.XiniSubscription} ends the
 * registration.
 *
 * @since 0.1.0
 */
package de.splatgames.aether.xini.event;
