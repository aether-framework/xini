final XiniKey<XiniQuantity> respawn = XiniKey.ofQuantity("respawn", "Ticks");
final XiniConfig config = Xini.loader()
        .schema(XiniSchema.of(respawn))
        .load(XiniSource.text("wave.xini", """
                #xini 1
                unit Ticks: long { t = 1, sec = 20t }
                respawn: Ticks = 3sec
                """));
config.set(respawn, config.get(respawn).withCount(100));
return List.of(config.get(respawn).count(), config.get(respawn).toString());
