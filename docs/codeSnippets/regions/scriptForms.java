final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(
        SourceText.of("app.xini", "x = ${ 1 + 2 }\nfn area() = 1\n")));
final SectionView root = new FileView(parse.tree().root()).rootSection();
final ComputedValueView computed = (ComputedValueView) root.entries().get(0).value();
final FunctionItemView area = root.functions().get(0);
return computed.body().sourceText() + " " + area.name();
