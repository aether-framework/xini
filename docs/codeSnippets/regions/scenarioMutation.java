final XiniConfig config = Xini.load(file);
final List<Object> output = new ArrayList<>();

config.set("server.port", 9090);                        // checked against the declared type int
config.set("server.motd", "Maintenance at 22:00");      // volatile: visible now, never saved
try {
    config.set("server.max_players", 500);
} catch (final XiniReadOnlyException exception) {
    output.add(exception.code());                       // XINI4000: the key is read-only
}

output.add(config.getString("server.motd"));            // Maintenance at 22:00
output.add(config.isModified("server.motd"));           // true
output.add(config.hasUnsavedChanges());                 // true: the port; the motd does not count

final XiniSaveResult saved = config.trySave();
output.add(saved.writtenFiles().stream().map(Path::getFileName).toList());   // [server.xini]

config.reload();
output.add(config.getString("server.motd"));            // Welcome
output.add(config.getInt("server.port"));               // 9090
return output;
