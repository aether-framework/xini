final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("wave.xini", """
        #xini 1
        unit Ticks: long { t = 1, sec = 20t }
        respawn: Ticks = 3sec
        delay: Ticks = 40t
        """));
final XiniConfig config = Xini.loader()
        .quantity("Ticks", Ticks.class)
        .load(XiniSource.memory(files, "wave.xini"));
config.set("respawn", new Ticks(80));
config.set("delay", config.getQuantity("delay").withCount(50));
config.save();
return String.valueOf(files.text("wave.xini"));
