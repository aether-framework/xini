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
 * Provides the configuration scenarios: complete, compiled programs that each read their own sample files.
 *
 * <p>Every scenario is one class with one method whose body is a compiled region, and its sample files lie in the
 * resource package of the same name. A scenario returns what it found instead of printing it, so its test checks the
 * output with literal values. No scenario shows a secret or a path of the machine it runs on.
 * <ul>
 * <li>{@link de.splatgames.aether.xini.examples.scenario.HelloScenario}: a plain INI file loads as a XINI file.</li>
 * <li>{@link de.splatgames.aether.xini.examples.scenario.TypedAccessScenario}: typed getters with fallbacks.</li>
 * <li>{@link de.splatgames.aether.xini.examples.scenario.SectionsScenario}: section views and their keys.</li>
 * <li>{@link de.splatgames.aether.xini.examples.scenario.BindingScenario}: record binding and a mapper.</li>
 * <li>{@link de.splatgames.aether.xini.examples.scenario.SchemaScenario}: a schema reports all errors at start-up.</li>
 * <li>{@link de.splatgames.aether.xini.examples.scenario.MutationScenario}: live changes, a read-only and a volatile
 * key, and a save.</li>
 * <li>{@link de.splatgames.aether.xini.examples.scenario.SymbolsScenario}: preprocessor symbols from the host.</li>
 * <li>{@link de.splatgames.aether.xini.examples.scenario.IncludesScenario}: includes inside a root jail and a save
 * into the included file.</li>
 * <li>{@link de.splatgames.aether.xini.examples.scenario.GameplayScenario}: a quantity type with units of its own,
 * a registered record and a save.</li>
 * <li>{@link de.splatgames.aether.xini.examples.scenario.ModesScenario}: a computed value under the three script modes
 * a host can grant.</li>
 * <li>{@link de.splatgames.aether.xini.examples.scenario.FunctionsScenario}: a host function registered for a file,
 * and a function of the file called by the host.</li>
 * <li>{@link de.splatgames.aether.xini.examples.scenario.WritesScenario}: a function of the file that writes a key,
 * with and without the write grant, guarded by a check.</li>
 * <li>{@link de.splatgames.aether.xini.examples.scenario.PluginScenario}: untrusted plugin configuration in a root
 * jail, with strict limits and without scripts.</li>
 * <li>{@link de.splatgames.aether.xini.examples.scenario.IsolationScenario}: the scripts of the server's files run
 * in a worker process, with the host function its
 * {@linkplain de.splatgames.aether.xini.examples.scenario.IsolatedRetryTask task} registers.</li>
 * <li>{@link de.splatgames.aether.xini.examples.scenario.app.Server}: application code whose unit test reads
 * in-memory configuration.</li>
 * </ul>
 */
package de.splatgames.aether.xini.examples.scenario;
