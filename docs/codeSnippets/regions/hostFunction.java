final HostSignature signature = HostSignature.of(
        "scale", FunctionResultType.of(XiniType.LONG), XiniType.LONG);
final HostFunction scale = call -> HostResult.of(XiniValue.of(call.getLong(0) * 1_000L));
return ScriptPolicy.allow()
        .function(signature, scale)
        .build();
