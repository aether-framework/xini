final XiniConfig config = Xini.parse("level = 1\n");
final XiniSnapshot snapshot = config.snapshot();
config.set("level", 2);
return List.of(snapshot.getInt("level"), config.getInt("level"));
