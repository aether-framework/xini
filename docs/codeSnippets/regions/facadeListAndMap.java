final XiniConfig config = Xini.parse("#xini 1\nhosts = [\"a\", \"b\"]\nweights = {a = 1, b = 2}\n");
return List.of(config.getList("hosts", String.class), config.getMap("weights", Integer.class));
