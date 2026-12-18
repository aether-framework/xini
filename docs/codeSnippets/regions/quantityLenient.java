final XiniConfig config = Xini.parse("""
        #xini 1
        unit Ticks: long { t = 1, sec = 20t }
        delay = 40T
        """);
final XiniType ticks = config.snapshot().findQuantityType("Ticks");
return config.lenient().getQuantity("delay", ticks).count();
