return switch (outcome) {
    case ScriptOutcome.Value value -> value.value().kind().name();
    case ScriptOutcome.Nothing ignored -> "NOTHING";
    case ScriptOutcome.ReturnedError ignored -> "ERROR";
    case ScriptOutcome.Trapped trapped -> trapped.failure().code().id();
};
