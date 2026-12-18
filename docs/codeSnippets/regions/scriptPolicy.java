final ScriptPolicy policy = ScriptPolicy.allow()
        .clock(Clock.systemUTC())
        .random(42L)
        .environment(Set.of("APP_REGION"))
        .build();
return policy;
