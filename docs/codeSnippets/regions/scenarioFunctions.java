// The host grants ALLOW and registers jitter_ms exactly as the file declares it.
final ScriptPolicy policy = ScriptPolicy.allow()
        .function(HostSignature.of("jitter_ms", FunctionResultType.of(XiniType.LONG), XiniType.LONG),
                call -> HostResult.of(XiniValue.of(10L * call.getLong(0))))
        .build();
final XiniLimits limits = XiniLimits.defaults()
        .withMaxScriptSteps(100_000)
        .withScriptDeadline(Duration.ofSeconds(1));
final XiniConfig config = Xini.loader().scripts(policy).limits(limits).load(file);

final long wait = config.getLong("server.wait");                 // 1530: a computed key reads like a value

final XiniFunction timeout = config.function("server.timeout");
final long fifth = timeout.call(Long.class, 5L);                 // 2500
final String resultType = timeout.resultType().name();           // "long"

final XiniCallResult refused = timeout.tryCall("five");          // wrong argument type: no exception
return List.of(wait, fifth, resultType,
        refused.hasErrors(),                                     // true
        refused.diagnostics().getFirst().code());                // "XINI5006"
