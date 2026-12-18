final XiniLoader loader = Xini.loader()
        .root(pluginDirectory)                    // includes cannot leave the plugin's own directory
        .limits(XiniLimits.strict())              // small files, shallow includes, no symbolic links
        .scripts(ScriptMode.DENY)                 // explicit here, and also the default
        .build();

final XiniLoadResult result = loader.tryLoad(pluginDirectory.resolve("plugin.xini"));
if (result.hasErrors()) {                         // the include of the chat plugin leaves the jail
    return List.copyOf(result.codes());           // codes are API; result.render() is for people
}

final XiniSnapshot snapshot = result.config().snapshot();   // immutable: nobody can change it
final List<String> computed = snapshot.keys().stream().filter(snapshot::isComputed).toList();
try {
    final XiniSection plugin = snapshot.section("plugin");
    final PluginSettings settings = new PluginSettings(     // no reflection on plugin classes
            plugin.getString("name"),
            plugin.isComputed("priority") ? 0 : plugin.getInt("priority", 0),
            plugin.getList("depends", String.class, List.of()));
    return List.of(settings, computed);                     // computed keys are ignored, not run
} catch (final XiniAccessException exception) {
    return List.of(exception.code());                       // a missing key is XINI5000, a wrong type XINI5001
}
