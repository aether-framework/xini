final HostSignature jitter = HostSignature.of("jitter_ms",
        FunctionResultType.of(XiniType.LONG), XiniType.LONG);
final HostSignature log = HostSignature.of("log_line", FunctionResultType.unit(), XiniType.STRING);
final HostSignatures all = HostSignatures.of(List.of(jitter, log));
return List.of(jitter.toString(), log.toString(), all.find("jitter_ms").name());
