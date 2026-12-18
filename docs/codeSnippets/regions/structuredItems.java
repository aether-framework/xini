final SourceUnit unit = SourceUnit.standalone(SourceText.of(
        "app.xini", "script {\n  fn double(x: int) -> int = x * 2;\n}\n"));
final XiniParseOptions options = XiniParseOptions.defaults()
        .withScriptStructure(ScriptStructure.STRUCTURED);
final XiniParse parse = XiniLanguage.xini(options).parse(unit);
final FileView file = new FileView(parse.tree().root());
final ScriptBlockView block = file.rootSection().scriptBlocks().getFirst();
final ItemBlockBodyView body = Objects.requireNonNull(ItemBlockBodyView.find(block), "body");
final FnDeclView function = (FnDeclView) body.items().getFirst();
return Objects.requireNonNull(function.nameToken(), "nameToken").text();
