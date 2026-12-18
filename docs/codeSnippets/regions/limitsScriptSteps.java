final XiniConfig config = Xini.loader()
        .scripts(ScriptMode.ALLOW)
        .limits(XiniLimits.defaults().withMaxScriptSteps(10_000))
        .load(XiniSource.text("#xini 1\n#scripts allow\nspin: int = ${ loop { } }\n"));
try {
    return List.of(String.valueOf(config.getInt("spin")));
} catch (final XiniScriptFailedException exception) {
    return List.of(exception.code(), exception.path().toString());
}
