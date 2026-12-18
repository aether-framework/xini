public static final class PricingTask extends XiniWorkerTask {

    public PricingTask() {
        super(ScriptPolicy.allow()
                .function(HostSignature.of("withTax",
                                FunctionResultType.of(XiniType.LONG), XiniType.LONG),
                        call -> HostResult.of(XiniValue.of(call.getLong(0) * 119L / 100L)))
                .build());
    }
}
