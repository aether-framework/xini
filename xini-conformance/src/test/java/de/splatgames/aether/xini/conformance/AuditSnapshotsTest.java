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
package de.splatgames.aether.xini.conformance;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the {@code audit} snapshot kind on small literal inputs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AuditSnapshotsTest {

    @Test
    @DisplayName("a file without scripts has one file row and no site")
    void plainFile() {
        assertThat(AuditSnapshots.audit(ScriptLoad.single("#xini 1\nk = 1\n"))).isEqualTo("""
                audit complete=true contains-scripts=false
                file mem:/input.xini rank=0 level=xini module=- requested=deny written=false grant=allow \
                effective=deny truncated=false
                """);
    }

    @Test
    @DisplayName("a symbol that a secret key references is masked, one a public key references is not")
    void secretReferenceMasksTheSymbol() {
        final String snapshot = AuditSnapshots.audit(ScriptLoad.single("""
                #xini 1
                #define REGION "HUSH-eu"
                #define OPEN "open"
                secret pw = ${REGION}
                k = ${OPEN}
                """));

        assertThat(snapshot).isEqualTo("""
                audit complete=true contains-scripts=false
                file mem:/input.xini rank=0 level=xini module=- requested=deny written=false grant=allow \
                effective=deny truncated=false
                  symbol "OPEN" origin=file defined=true masked=false condition=false reference=true script=false
                  symbol "REGION" origin=file defined=true masked=true condition=false reference=true script=false
                  symbol-reference "pw" symbol="REGION" 4:8
                  symbol-reference "k" symbol="OPEN" 5:1
                  secret "pw"
                secret "pw"
                """).doesNotContain("HUSH").doesNotContain("open\"\n");
    }

    @Test
    @DisplayName("a secret script masks the symbols of the functions it reaches, at any depth")
    void secretScriptMasksThroughCalls() {
        final String snapshot = AuditSnapshots.audit(ScriptLoad.single("""
                #xini 1
                #scripts allow
                #define DEEP "HUSH-d"
                #define PUB "p"
                script {
                  fn leaf() -> string = DEEP;
                  fn mid() -> string = leaf();
                }
                secret a = ${ mid() }
                pub = ${ PUB + "" }
                """));

        assertThat(snapshot).isEqualTo("""
                audit complete=true contains-scripts=true
                file mem:/input.xini rank=0 level=xini module=- requested=allow written=true grant=allow \
                effective=allow truncated=false
                  symbol "DEEP" origin=file defined=true masked=true condition=false reference=false script=true
                  symbol "PUB" origin=file defined=true masked=false condition=false reference=false script=true
                  secret "a"
                  script item-function 6:3 path=- owner=- name="leaf" mode=allow analysed=true secret=false \
                host-functions=[] capabilities=[] writes=[] symbols=["DEEP"] effects=[]
                  script item-function 7:3 path=- owner=- name="mid" mode=allow analysed=true secret=false \
                host-functions=[] capabilities=[] writes=[] symbols=[] effects=[]
                  script computed 9:8 path="a" owner=- name=- mode=allow analysed=true secret=true \
                host-functions=[] capabilities=[] writes=[] symbols=[] effects=[]
                  script computed 10:1 path="pub" owner=- name=- mode=allow analysed=true secret=false \
                host-functions=[] capabilities=[] writes=[] symbols=["PUB"] effects=[]
                secret "a"
                """).doesNotContain("HUSH");
    }

    @Test
    @DisplayName("of two definitions of one path only the one that counts lists what its body uses")
    void shadowedDefinitionListsNothing() {
        final String snapshot = AuditSnapshots.audit(ScriptLoad.single("""
                #xini 1
                #scripts allow
                #define S "s"
                #define T "t"
                k = ${ S + "" }
                k = ${ T + "" }
                """));

        final List<String> rows = snapshot.lines().filter(line -> line.startsWith("  script ")).toList();

        assertThat(rows).hasSize(2);
        assertThat(rows.getFirst()).isEqualTo("  script computed 5:1 path=\"k\" owner=- name=- mode=allow "
                + "analysed=false secret=false host-functions=[] capabilities=[] writes=[] symbols=[] effects=[]");
        assertThat(rows.get(1)).isEqualTo("  script computed 6:1 path=\"k\" owner=- name=- mode=allow analysed=true "
                + "secret=false host-functions=[] capabilities=[] writes=[] symbols=[\"T\"] effects=[]");
    }

    @Test
    @DisplayName("names are shown, so the marker in a name reaches the snapshot")
    void namesAreShown() {
        assertThat(AuditSnapshots.audit(ScriptLoad.single("#xini 1\n#define HUSH_NAME 1\nk = ${HUSH_NAME}\n")))
                .contains("symbol \"HUSH_NAME\"");
    }
}
