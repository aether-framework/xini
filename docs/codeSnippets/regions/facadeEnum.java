final XiniConfig config = Xini.parse("#xini 1\nexact = FAST\nmode = read-only\n");
return List.of(config.getEnum("exact", Mode.class).name(),
        config.lenient().getEnum("mode", Mode.class).name());
