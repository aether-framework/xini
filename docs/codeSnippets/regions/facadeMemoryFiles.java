final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", "name = demo\n"));
return Xini.load(XiniSource.memory(files, "app.xini")).getString("name");
