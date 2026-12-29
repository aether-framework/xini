final XiniConfig config = Xini.parse("""
        #xini 1
        unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
        respawn: Ticks = 1minute30sec
        """);
final XiniQuantity.Amount respawn = config.getQuantity("respawn").amount();
return List.of(respawn.value().toPlainString(), respawn.unit());
