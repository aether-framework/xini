public final class IsolatedRetryTask extends XiniWorkerTask {

    public IsolatedRetryTask() {
        // The worker process calls this constructor: the policy is built there, the host only names the class.
        super(ScriptPolicy.allow()
                .function(HostSignature.of("jitter_ms", FunctionResultType.of(XiniType.LONG), XiniType.LONG),
                        call -> HostResult.of(XiniValue.of(10L * call.getLong(0))))
                .build());
    }
}
