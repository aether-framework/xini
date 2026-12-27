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

package de.splatgames.aether.xini.model.library;

import org.jetbrains.annotations.NotNull;

/**
 * Carries library texts of the module {@code checks}. Generated from {@code xini-model/src/main/stdlib}, never edited.
 *
 * <p>Each text is returned by a method and not held in a constant: the compiler would copy a constant
 * into every class that names it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ChecksTexts {

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private ChecksTexts() {
        throw new AssertionError("no instances");
    }

    // @formatter:off

    /**
     * Returns the text of {@code xini:checks/module}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String moduleText() {
        return """
#xini 1.1
#module xini.checks
#scripts allow
#![stable(version = "1.1")]
//! Ready-made conditions for the `check` entries of a file.
//!
//! Begin with `unprivileged` for a port that a service can open without special rights, or with `distinct_ports` for
//! ports that must not collide. `ordered` and `non_empty` cover two other mistakes that a configuration often has.
//!
//! A file uses the module with the line `#include 'xini:checks'` and calls a function with its path, as in
//! `check admin = xini.checks::unprivileged(self.admin_port)`. The module is part of XINI: it is never read from the
//! disk, and a file or a host cannot change it. Its functions are written in XINI on top of the prelude, take plain
//! values and change nothing. A number is an `int`, so a key of another integer type is converted first, as in
//! `self.port.to<int>()`.
//!
//! A check is script code, so it runs only when the file requests `#scripts allow` and the host grants it, both to the
//! file and to this module, whose name is `xini.checks`. A function that answers with a [Result] gives a reason that
//! the error of the check shows.
//!
//! Every function here arrived with language version 1.1.
//!
//! @author Erik Pförtner
""";
    }

    /**
     * Returns the text of {@code xini:checks/rules}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String rulesText() {
        return """
#xini 1.1
#module xini.checks
//! The check functions: ports, order of two bounds and lists without gaps.
//!
//! @author Erik Pförtner

script {
    /// Tells whether a port can be opened without special rights.
    ///
    /// Most systems keep the ports below 1024 for the administrator. A service that runs as an ordinary user needs a
    /// port from 1024 on, and no port is above 65535.
    ///
    /// The parameter is an `int`, the type of a key that states none. A script converts no integer type by itself, so a
    /// key of another type, such as a `u16`, is passed as `self.port.to<int>()`.
    ///
    /// ```
    /// #xini 1.1
    /// #scripts allow
    /// #include 'xini:checks'
    ///
    /// [server]
    /// admin_port = 8081
    /// check admin_unprivileged = xini.checks::unprivileged(self.admin_port)
    /// ```
    ///
    /// @param port the port to test
    /// @return `true` when the port is from 1024 to 65535
    pub fn unprivileged(port: int) -> bool {
        port >= 1024 && port <= 65535
    }

    /// Tells whether every port of a list occurs once.
    ///
    /// Two services of one machine cannot listen on the same port. The reason names the first port, in the order of the
    /// list, that occurs a second time. The function does not test the range of a port.
    ///
    /// ```
    /// #xini 1.1
    /// #scripts allow
    /// #include 'xini:checks'
    ///
    /// [server]
    /// port = 8080
    /// admin_port = 8081
    /// check ports_differ = xini.checks::distinct_ports([self.port, self.admin_port])
    /// ```
    ///
    /// @param ports the ports to compare
    /// @return `Ok(())`, or `Err("port 8080 occurs more than once")` for the first port that occurs again
    pub fn distinct_ports(ports: List<int>) -> Result<(), string> {
        let mut seen: List<int> = [];
        for port in ports {
            if seen.contains(port) {
                return Err("port \\{port} occurs more than once");
            }
            seen.push(port);
        }
        Ok(())
    }

    /// Tells whether a lower bound is not above an upper bound.
    ///
    /// A range such as a pool of connections or a band of ports has two keys, and a swap of the two is easy to miss.
    /// Equal bounds are in order.
    ///
    /// ```
    /// #xini 1.1
    /// #scripts allow
    /// #include 'xini:checks'
    ///
    /// [pool]
    /// min_connections = 4
    /// max_connections = 32
    /// check sized = xini.checks::ordered(self.min_connections, self.max_connections)
    /// ```
    ///
    /// @param low the lower bound
    /// @param high the upper bound
    /// @return `Ok(())`, or `Err("40 is above 32")` when `low` is above `high`
    pub fn ordered(low: int, high: int) -> Result<(), string> {
        if low > high {
            return Err("\\{low} is above \\{high}");
        }
        Ok(())
    }

    /// Tells whether a list has elements and none of them is empty text.
    ///
    /// A list of hosts, names or paths with an empty element usually comes from a stray comma. The reason counts the
    /// elements from 0.
    ///
    /// ```
    /// #xini 1.1
    /// #scripts allow
    /// #include 'xini:checks'
    ///
    /// [cluster]
    /// members: List<string> = ["alpha", "beta"]
    /// check has_members = xini.checks::non_empty(self.members)
    /// ```
    ///
    /// @param values the texts to test
    /// @return `Ok(())`, `Err("the list is empty")`, or `Err("element 1 is empty")` for the first empty element
    pub fn non_empty(values: List<string>) -> Result<(), string> {
        if values.is_empty() {
            return Err("the list is empty");
        }
        for (index, value) in values.enumerate() {
            if value.is_empty() {
                return Err("element \\{index} is empty");
            }
        }
        Ok(())
    }
}
""";
    }

    // @formatter:on
}
