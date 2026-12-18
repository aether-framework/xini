final XiniConfig config = Xini.loader()
        .root(root)                                     // includes may not leave this directory
        .resources(IncludesScenario.class)              // 'defaults.xini' is found next to this class
        .limits(XiniLimits.defaults().withMaxIncludeDepth(4))
        .load(root.resolve("app.xini"));
final List<Object> output = new ArrayList<>();

output.add(config.getInt("server.port"));               // 9000: the includer overrides the include
output.add(config.getString("server.host"));            // 0.0.0.0, from the class path
final List<String> modules = config.snapshot().files().stream().map(XiniFile::module).toList();
output.add(modules);                                    // [app.main, app.database, app.defaults]
output.add(config.writability("server.host"));          // SOURCE_IS_RESOURCE

config.set("database.pool", 16);                        // defined in conf.d/database.xini
final XiniSaveResult saved = config.trySave();          // writes conf.d/database.xini, nothing else
output.add(saved.writtenFiles().stream().map(root::relativize).toList());    // [conf.d/database.xini]

try {
    config.set("server.host", "127.0.0.1");
} catch (final XiniWriteException exception) {
    output.add(exception.code());                       // XINI4003: a resource is never written
}
return output;
