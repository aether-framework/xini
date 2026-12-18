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
package de.splatgames.aether.xini;

import de.splatgames.aether.xini.call.XiniCallResult;
import de.splatgames.aether.xini.call.XiniFunction;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Tests that a {@code secret} function shows its value only through {@link XiniFunction#call(Class, Object...)}.
 *
 * <p>Each case runs with two different secrets, and the typed call is the positive control: it must return the real
 * value, so a mask that only appears because the value never arrived cannot pass.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FunctionSecretTest {

    /**
     * Loads a file whose secret functions return or fail with the given secret.
     *
     * @param secret the secret text
     * @return the configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final String secret) {
        return Xini.loader().scripts(ScriptMode.ALLOW).build().load(XiniSource.text("app.xini",
                "#xini 1\n#scripts allow\n[k]\nsecret pass: string = \"" + secret + "\"\n"
                        + "secret fn reveal(x: long) -> string = self.pass\n"
                        + "secret fn guard(x: long) -> Result<long, string> = "
                        + "if x < 0 { Err(self.pass) } else { Ok(x) }\n"));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("call(Class) gives the real value; call() and tryCall give a secret whose text is masked")
    @ValueSource(strings = {"hunter-one", "swordfish-two"})
    void valueIsMasked(@NotNull final String secret) {
        final XiniFunction reveal = load(secret).function("k.reveal");

        assertThat(reveal.call(String.class, 1L)).isEqualTo(secret);
        final XiniValue shown = reveal.call(1L);
        assertThat(shown).isInstanceOf(XiniValue.Secret.class);
        assertThat(SecretPayloads.reveal((XiniValue.Secret) shown)).isEqualTo(XiniValue.of(secret));
        assertThat(String.valueOf(shown)).doesNotContain(secret);
        final XiniCallResult result = reveal.tryCall(1L);
        assertThat(result.valueOrThrow()).isInstanceOf(XiniValue.Secret.class);
        assertThat(result.toString()).doesNotContain(secret);
        assertThat(result.render()).doesNotContain(secret);
        assertThat(reveal.toString()).doesNotContain(secret);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("Ok of a secret function is masked too; Err is masked in every form")
    @ValueSource(strings = {"hunter-one", "swordfish-two"})
    void errorIsMasked(@NotNull final String secret) {
        final XiniFunction guard = load(secret).function("k.guard");

        assertThat(guard.call(Long.class, 2L)).isEqualTo(2L);
        assertThat(guard.call(2L)).isInstanceOf(XiniValue.Secret.class);
        final XiniScriptFailedException thrown = assertThatExceptionOfType(XiniScriptFailedException.class)
                .isThrownBy(() -> guard.call(-1L)).actual();
        assertThat(thrown.code()).isEqualTo("XINI3025");
        assertThat(thrown.failure().kind()).isEqualTo(ScriptFailure.Kind.RETURNED_ERROR);
        assertThat(thrown.failure().errorValue()).isInstanceOf(XiniValue.Secret.class);
        assertThat(SecretPayloads.unmask(thrown.failure().errorValue())).isEqualTo(XiniValue.of(secret));
        final XiniScriptFailedException typed = assertThatExceptionOfType(XiniScriptFailedException.class)
                .isThrownBy(() -> guard.call(Long.class, -1L)).actual();
        final XiniCallResult result = guard.tryCall(-1L);
        assertThat(result.errorOrNull()).isInstanceOf(XiniValue.Secret.class);
        for (final String shown : new String[] {thrown.getMessage(), thrown.toString(), typed.getMessage(),
                String.valueOf(thrown.failure()), result.toString(), result.render(),
                String.valueOf(result.errorOrNull()), String.valueOf(result.diagnostics())}) {
            assertThat(shown).doesNotContain(secret);
        }
    }
}
