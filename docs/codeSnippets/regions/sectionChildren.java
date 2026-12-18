final XiniConfig config = Xini.parse("""
        #xini 1
        [world.overworld]
        border = 6000
        [world.nether]
        border = 750
        [world.lobby]
        """);
final Map<String, Integer> borders = new LinkedHashMap<>();
for (final XiniSection dimension : config.section("world").sections()) {
    borders.put(dimension.name(), dimension.isEmpty() ? null : dimension.getInt("border"));
}
return borders;
