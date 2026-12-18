final XiniConfig config = Xini.parse("""
        #xini 1
        unit Ticks: long { t = 1, sec = 20t }
        respawn: Ticks = 3sec
        """);
final Ticks direct = config.get("respawn", XiniCodecs.quantityOf("Ticks", Ticks.class));
final Wave wave = config.bind(Wave.class, BindOptions.defaults().withQuantity("Ticks", Ticks.class));
return List.of(direct.count(), wave.respawn().count());
