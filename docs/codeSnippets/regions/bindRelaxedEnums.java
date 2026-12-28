final XiniConfig config = Xini.parse("#xini 1\n[game]\nmode = very-fast\n");
final Game game = config.section("game")
        .bind(Game.class, BindOptions.defaults().relaxedEnums());
return game.mode();
