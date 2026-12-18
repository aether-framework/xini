final XiniConfig config = Xini.parse("#xini 1\n[spawn]\nworlds = [\"overworld\", \"nether\"]\n"
        + "weights = {zombie = 10, skeleton = 5}\n");
final List<String> worlds = config.getList("spawn.worlds", String.class);
final Map<String, Integer> weights = config.getMap("spawn.weights", Integer.class);
return List.of(worlds, List.copyOf(weights.keySet()), weights);
