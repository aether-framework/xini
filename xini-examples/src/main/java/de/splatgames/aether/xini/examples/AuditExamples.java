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

package de.splatgames.aether.xini.examples;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.audit.XiniAudit;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Provides compiled examples for the audit of a configuration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AuditExamples {

    /**
     * Prevents construction of the example container.
     *
     * @throws AssertionError always
     */
    private AuditExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Audits a file before anybody grants it scripts, and lists what it would ask of the host.
     *
     * @param source the untrusted configuration
     * @return one finding per host function, per script site and per secret key, and one if the audit is incomplete
     * @throws NullPointerException if {@code source} is {@code null}
     * @throws IllegalArgumentException if another implementation supplied the source
     */
    @NotNull
    public static List<String> auditUntrustedFile(@NotNull final XiniSource source) {
        // @formatter:off
        // @start region="auditUntrustedFile"
        final XiniAudit audit = Xini.audit(source);
        final List<String> findings = new ArrayList<>();
        for (final XiniAudit.ExternDeclaration function : audit.hostFunctions()) {
            findings.add("host function " + function.name() + " at line " + function.line());
        }
        for (final XiniAudit.ScriptItem script : audit.scripts()) {
            findings.add(script.kind() + " at line " + script.line() + ", analysed " + script.analysed());
        }
        for (final XiniPath secret : audit.secrets()) {
            findings.add("secret " + secret);
        }
        if (!audit.isComplete()) {
            findings.add("incomplete");
        }
        return findings;
        // @end
        // @formatter:on
    }
}
