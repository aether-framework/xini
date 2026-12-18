final SourceUnit unit = SourceUnit.standalone(SourceText.of("app.xini", "app.base"));
final ModuleName name = ModuleName.of("app.base");
final ModuleTable table = ModuleTable.of(List.of(
        new ModuleTable.Entry(ResourceId.parse("mem:/app.xini"), name, Span.of(unit.id(), 0, 8)),
        new ModuleTable.Entry(ResourceId.parse("mem:/legacy.ini"), null, null)));
return table.find(name) + " " + table.unnamed().size();
