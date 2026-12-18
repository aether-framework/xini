final XiniConfig config = Xini.parse("""
        #xini 1
        [world]
        name = "Avalon"
        [world.spawn]
        x = 120
        z = -40
        """);
final XiniSection world = config.section("world");
final String name = world.getString("name");
final int x = world.getInt("spawn.x");
