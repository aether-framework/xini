public enum Profile {

    PRODUCTION(ScriptPolicy.allow().build()),

    DEVELOPMENT(ScriptPolicy.allow().allowWrites().build());

    private final ScriptPolicy policy;

    Profile(@NotNull final ScriptPolicy policy) {
        this.policy = policy;
    }

    @NotNull
    public ScriptPolicy policy() {
        return this.policy;
    }
}

public record RetryState(long retries, long attempts) {
}
