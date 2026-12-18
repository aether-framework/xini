final XiniConfig config = Xini.parse("""
        #xini 1
        [world]
        name = "Avalon"
        [world.spawn]
        x = 120
        """);
final XiniSection world = config.section("world");
return List.of(world.ownKeys(), world.keys(), world.toMap());
