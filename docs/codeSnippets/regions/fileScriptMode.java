final XiniLoadOptions options = XiniLoadOptions.of(resources)
        .withScriptCeiling(ScriptCeiling.of(ScriptMode.TEXT));
final QueryEvaluator evaluator = QueryEvaluator.builder()
        .input(XiniModelQueries.LOAD_OPTIONS, key, options)
        .build();
final EffectiveScriptMode scripts = evaluator.get(
        XiniModelQueries.SCRIPT_MODE, new FileKey(key, key.root()));
return scripts.effective().keyword();
