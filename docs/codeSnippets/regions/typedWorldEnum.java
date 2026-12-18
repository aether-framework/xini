final XiniConfig config = Xini.parse("#xini 1\n[world]\ndifficulty = HARD\n"
        + "[arena]\ndifficulty = \"easy\"\n");
final Difficulty world = config.getEnum("world.difficulty", Difficulty.class);
final Difficulty arena = config.lenient().getEnum("arena.difficulty", Difficulty.class);
final Difficulty lobby = config.getEnum("lobby.difficulty", Difficulty.class, Difficulty.PEACEFUL);
return List.of(world, arena, lobby);
