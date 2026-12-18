final XiniConfig config = Xini.loader()
        .quantity("Ticks", Ticks.class)
        .load(XiniSource.text("wave.xini", """
                #xini 1
                unit Ticks: long { t = 1, sec = 20t }
                respawn: Ticks = 3sec
                delays: List<Ticks> = [1sec, 40t]
                """));
final Ticks respawn = config.get("respawn", Ticks.class);
final List<Ticks> delays = config.getList("delays", Ticks.class);
return List.of(respawn.count(), delays.get(0).count(), delays.get(1).count());
