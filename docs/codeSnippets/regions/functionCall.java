final String text = "#xini 1\n#scripts allow\n[retry]\n"
        + "fn delay(attempt: long) -> long = attempt * 100\n";
final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).build()
        .load(XiniSource.text("app.xini", text));
final XiniFunction delay = config.function("retry.delay");
final long millis = delay.call(Long.class, 3L);                                 // 300
final String refused = delay.tryCall("five").diagnostics().getFirst().code();   // XINI5006
return List.of(millis, refused);
