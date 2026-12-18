final ScriptPolicy policy = ScriptPolicy.allow().allowWritesBelow("pool").build();
final XiniConfig config = Xini.loader().scripts(policy).build().load(XiniSource.text("app.xini",
        "#xini 1\n#scripts allow\n[pool]\nvolatile size: int = 8\nmax: int = 64\n"
                + "mut fn resize(n: int) -> int {\n  let old = self.size;\n  self.size = n;\n  old\n}\n"
                + "check bounds = self.size <= self.max\n"));
final XiniFunction resize = config.function("pool.resize");
final int old = resize.call(Integer.class, 32);
final XiniCallResult tooBig = resize.tryCall(99);
return List.of(old, config.getInt("pool.size"), tooBig.diagnostics().getFirst().code());
