final XiniConfig config = Xini.loader()
        .quantity("Ticks", Ticks.class)
        .load(file);

final XiniQuantity respawn = config.getQuantity("gameplay.respawn");
final XiniQuantity grace = config.getQuantity("gameplay.grace");
final Ticks payday = config.get("gameplay.payday", Ticks.class);
final Rules rules = config.bind("gameplay", Rules.class,
        BindOptions.defaults().ignoreUnknownKeys());            // delay is read below
final XiniQuantity delay = config.lenient().getQuantity("gameplay.delay", respawn.type()); // untyped text
final List<Object> read = List.of(
        respawn.count(),                                // 60, in base units
        respawn.toUnit("sec"),                          // 3
        respawn.text(),                                 // 60t, as written
        config.getString("gameplay.grace"),             // 1minute30sec, as written
        grace.text(),                                   // 1minute30sec
        payday.count(),                                 // 12000
        rules.grace().count(),                          // 1800
        config.lenient().getLong("gameplay.respawn"),   // 60
        delay.count());                                 // 40

config.set("gameplay.respawn", respawn.withCount(80));  // saved as: respawn: Ticks = 80t
config.set("gameplay.payday", new Ticks(1_210));         // saved as: payday:  Ticks = 1210t
config.save();
return read;
