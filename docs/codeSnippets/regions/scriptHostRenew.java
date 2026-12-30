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
