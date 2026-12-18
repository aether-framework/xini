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
