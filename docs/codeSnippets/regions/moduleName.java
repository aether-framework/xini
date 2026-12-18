final ModuleName.Violation violation = ModuleName.check("app-base");
final String name = ModuleName.of("app.base").text();
return violation + " " + name;
