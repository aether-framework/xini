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
