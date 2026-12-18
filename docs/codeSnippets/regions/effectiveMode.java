final EffectiveScriptMode scripts = EffectiveScriptMode.of(
        ScriptMode.ALLOW, true, ScriptMode.TEXT);
return scripts.effective().keyword() + " " + scripts.reason();
