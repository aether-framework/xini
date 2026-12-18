final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
        List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
final HostSignature signature = HostSignature.of(
        "twice", FunctionResultType.of(ticks), ticks);
final HostFunction twice = call -> {
    final XiniQuantity wait = call.getQuantity(0);
    return HostResult.of(XiniValue.of(wait.withCount(Math.multiplyExact(wait.count(), 2L))));
};
return ScriptPolicy.allow()
        .function(signature, twice)
        .build();
