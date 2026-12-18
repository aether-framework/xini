public enum Profile {

    PRODUCTION(ScriptMode.DENY),

    STAGING(ScriptMode.TEXT),

    DEVELOPMENT(ScriptMode.ALLOW);

    private final ScriptMode scripts;

    Profile(@NotNull final ScriptMode scripts) {
        this.scripts = scripts;
    }

    @NotNull
    public ScriptMode scripts() {
        return this.scripts;
    }
}

public record Pool(int cpus, int workers) {
}
