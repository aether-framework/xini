final XiniConfig config = Xini.parse("""
        #xini 1
        unit Ticks: long { t = 1, sec = 20t }
        unit Health: int { hp = 1, heart = 2hp }
        """);
final List<String> names = new ArrayList<>();
for (final XiniType type : config.snapshot().quantityTypes()) {
    names.add(type.name() + " over " + type.baseType().name());
}
return names;
