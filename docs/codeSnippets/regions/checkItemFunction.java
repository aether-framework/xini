final CheckEnvironment environment = CheckEnvironment.of(file, scopes, types, symbols,
        annotation -> CheckType.ERROR, diagnostics, Budget.builder().build());
final HirFunction checked = TypeChecker.create(environment).checkFunction(function, declaration);
return checked.body().type().name();
