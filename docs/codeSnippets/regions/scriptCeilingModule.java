final ModuleName module = ModuleName.of("app.base");
final ScriptCeiling ceiling = ScriptCeiling.of(ScriptMode.ALLOW)
        .withModule(module, ScriptMode.TEXT);
final ResourceId file = ResourceId.parse("mem:/app.xini");
return ceiling.grantFor(file, module).keyword() + " " + ceiling.grantFor(file).keyword();
