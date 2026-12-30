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
import de.splatgames.aether.xini.call.XiniCallResult;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.call.XiniFunction;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Provides compiled examples of functions in a configuration file that the application calls.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScriptHostExamples {

    /**
     * Prevents construction of the example container.
     *
     * @throws AssertionError always
     */
    private ScriptHostExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Calls a function of the file that uses a function of the application, once with a fitting argument and once
     * with one that does not fit.
     *
     * @return the timeout for 3 retries and the code of the refused call
     */
    @NotNull
    @SuppressWarnings("StringConcatToTextBlock")
    public static List<Object> scriptHostCall() {
        // @formatter:off
        // @start region="scriptHostCall"
        final ScriptPolicy policy = ScriptPolicy.allow()
                .function(HostSignature.of("baseDelay", FunctionResultType.of(XiniType.LONG), XiniType.LONG),
                        call -> HostResult.of(XiniValue.of(
                                100L * ((XiniValue.Int) call.argument(0)).value().longValueExact())))
                .build();
        final XiniConfig config = Xini.loader().scripts(policy).build().load(XiniSource.text("app.xini",
                "#xini 1\n#scripts allow\nscript {\n  extern fn baseDelay(attempt: long) -> long;\n}\n"
                        + "[retry]\nfn timeout(attempt: long) -> long = host::baseDelay(attempt) + 50\n"));
        final XiniFunction timeout = config.function("retry.timeout");
        final long millis = timeout.call(Long.class, 3L);
        final XiniCallResult refused = timeout.tryCall("five");
        return List.of(millis, refused.hasErrors(), refused.diagnostics().getFirst().code());
        // @end
        // @formatter:on
    }

    /**
     * Calls a writing function of the file that the application allowed to write below its section, once within the
     * bound its check declares and once beyond it.
     *
     * @return the size before the call, the size after it, and the code of the call the check refused
     */
    @NotNull
    @SuppressWarnings("StringConcatToTextBlock")
    public static List<Object> scriptHostWrite() {
        // @formatter:off
        // @start region="scriptHostWrite"
        final ScriptPolicy policy = ScriptPolicy.allow().allowWritesBelow("pool").build();
        final XiniConfig config = Xini.loader().scripts(policy).build().load(XiniSource.text("app.xini",
                "#xini 1\n#scripts allow\n[pool]\nvolatile size: int = 8\nmax: int = 64\n"
                        + "mut fn resize(n: int) -> int {\n  let old = self.size;\n  self.size = n;\n  old\n}\n"
                        + "check bounds = self.size <= self.max\n"));
        final XiniFunction resize = config.function("pool.resize");
        final int old = resize.call(Integer.class, 32);
        final XiniCallResult tooBig = resize.tryCall(99);
        return List.of(old, config.getInt("pool.size"), tooBig.diagnostics().getFirst().code());
        // @end
        // @formatter:on
    }

    /**
     * Calls a writing function through the handle of an edit's transaction, so that its write and the edit's own
     * write are checked and published together.
     *
     * @return the size the function replaced and the size after the edit
     * @since 0.2.0
     */
    @NotNull
    @SuppressWarnings("StringConcatToTextBlock")
    public static List<Object> scriptHostEdit() {
        // @formatter:off
        // @start region="scriptHostEdit"
        final ScriptPolicy policy = ScriptPolicy.allow().allowWritesBelow("pool").build();
        final XiniConfig config = Xini.loader().scripts(policy).build().load(XiniSource.text("app.xini",
                "#xini 1\n#scripts allow\n[pool]\nsize: int = 8\nmax: int = 64\n"
                        + "mut fn resize(n: int) -> int {\n  let old = self.size;\n  self.size = n;\n  old\n}\n"
                        + "check bounds = self.size <= self.max\n"));
        final List<Object> seen = new ArrayList<>();
        config.edit(tx -> {
            tx.set("pool.max", 100);
            seen.add(tx.function("pool.resize").call(Integer.class, 90));
        });
        seen.add(config.getInt("pool.size"));
        return seen;
        // @end
        // @formatter:on
    }

    /**
     * Calls a function whose parameters a reload changed, first through the old handle and then through a renewed
     * one.
     *
     * @return the code of the refused call and the result of the call through the renewed handle
     * @since 0.2.0
     */
    @NotNull
    @SuppressWarnings("StringConcatToTextBlock")
    public static List<Object> scriptHostRenew() {
        // @formatter:off
        // @start region="scriptHostRenew"
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini",
                "#xini 1\n#scripts allow\n[retry]\nfn delay(attempt: long) -> long = attempt * 100\n"));
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().build()).build()
                .load(XiniSource.memory(files, "app.xini"));
        final XiniFunction delay = config.function("retry.delay");
        files.put("app.xini", "#xini 1\n#scripts allow\n[retry]\n"
                + "fn delay(attempt: long, base: long) -> long = attempt * base\n");
        config.reload();
        final String refused = delay.tryCall(3L).diagnostics().getFirst().code();
        final XiniFunction current = delay.isCurrent() ? delay : delay.renew();
        return List.of(refused, current.call(Long.class, 3L, 50L));
        // @end
        // @formatter:on
    }

    /**
     * Calls a function of the file from the application, once with a fitting argument and once with one that does
     * not fit its parameter type.
     *
     * @return the delay for 3 attempts and the code of the refused call
     * @since 0.2.0
     */
    @NotNull
    @SuppressWarnings("StringConcatToTextBlock")
    public static List<Object> functionCall() {
        // @formatter:off
        // @start region="functionCall"
        final String text = "#xini 1\n#scripts allow\n[retry]\n"
                + "fn delay(attempt: long) -> long = attempt * 100\n";
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).build()
                .load(XiniSource.text("app.xini", text));
        final XiniFunction delay = config.function("retry.delay");
        final long millis = delay.call(Long.class, 3L);                                 // 300
        final String refused = delay.tryCall("five").diagnostics().getFirst().code();   // XINI5006
        return List.of(millis, refused);
        // @end
        // @formatter:on
    }

    /**
     * Calls a writing function through the handle of an edit's transaction, so that its write and the edit's own
     * write are checked and published together, in lines short enough for a page.
     *
     * @return the size the function replaced and the size after the edit
     * @since 0.2.0
     */
    @NotNull
    @SuppressWarnings("StringConcatToTextBlock")
    public static List<Object> functionInEdit() {
        // @formatter:off
        // @start region="functionInEdit"
        final ScriptPolicy policy = ScriptPolicy.allow().allowWritesBelow("pool").build();
        final XiniConfig config = Xini.loader().scripts(policy).build().load(XiniSource.text("app.xini",
                "#xini 1\n#scripts allow\n[pool]\nsize: int = 8\nmax: int = 64\n"
                        + "mut fn resize(n: int) -> int {\n"
                        + "  let old = self.size;\n  self.size = n;\n  old\n}\n"
                        + "check bounds = self.size <= self.max\n"));
        final List<Object> seen = new ArrayList<>();
        config.edit(tx -> {
            tx.set("pool.max", 100);
            seen.add(tx.function("pool.resize").call(Integer.class, 90));
        });
        seen.add(config.getInt("pool.size"));                               // [8, 90]
        return seen;
        // @end
        // @formatter:on
    }
}
