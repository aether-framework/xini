final IsolationSettings settings = IsolationSettings.defaults()
        .withWallTime(Duration.ofSeconds(2));
try (XiniIsolation isolation = XiniIsolation.builder().settings(settings).build()) {
    final XiniConfig config = Xini.loader()
            .limits(XiniLimits.defaults().withMaxScriptSteps(Long.MAX_VALUE))
            .executor(isolation)
            .load(XiniSource.text("app.xini", "#xini 1\n#scripts allow\n"
                    + "spin: int = ${ loop { } }\n"));
    config.getInt("spin");
    return "computed";
} catch (final XiniScriptFailedException exception) {
    return exception.code();   // XINI6005
}
