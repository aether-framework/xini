final XiniMemoryFiles files = XiniMemoryFiles.create()
        .put("server.xini", "#xini 1\n#include 'world.xini'\n[server]\nport = 25565\n")
        .put("world.xini", "#xini 1\n[world]\nseed = 42\n");
final XiniConfig config = Xini.load(XiniSource.memory(files, "server.xini"));
return List.of(config.getString("server.port"), config.getString("world.seed"));
