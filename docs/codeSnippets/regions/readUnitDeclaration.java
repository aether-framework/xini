final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
        SourceText.of("app.xini", "pub unit Ticks: long { t = 1, sec = 20t }\n[game]\n")));
final UnitDeclarationView unit = new FileView(parse.tree().root()).rootSection().unitDeclarations().get(0);
final UnitEntryView second = unit.entries().get(1);
return unit.name() + " " + unit.isPublic() + " " + second.name() + "=" + second.factor(); // Ticks true sec=20t
