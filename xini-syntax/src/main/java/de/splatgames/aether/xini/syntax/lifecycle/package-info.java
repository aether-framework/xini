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
 * Describes the lifecycle of XINI's language features: the stages, the feature table and the running release line.
 *
 * <p>A file asks for an experimental or preview feature with a {@code #feature} line of its header. The feature table
 * is compiled into this module; no file, resource or public method adds an entry to it. Java API that belongs to an
 * unfinished or deprecated feature carries {@link de.splatgames.aether.xini.syntax.lifecycle.FeatureStage}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
package de.splatgames.aether.xini.syntax.lifecycle;
