final XiniConfig config = Xini.parse("#xini 1\n[server]\nhost = localhost\nport = 8080\n"
        + "[log]\nlevel = info\n");
final List<String> seen = new ArrayList<>();
final XiniSubscription subscription = config.onChange("server", change -> seen.add(
        change.cause() + " " + change.changedPaths() + " "
                + change.previous().getInt("server.port") + " -> " + change.current().getInt("server.port")));
config.set("server.port", 9090);
config.edit(tx -> tx.set("log.level", "debug"));
subscription.close();
config.set("server.port", 9091);
return List.copyOf(seen);
