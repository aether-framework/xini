final ExternDeclarations externs = evaluator.get(XiniScriptQueries.EXTERN_DECLARATIONS, key);
final CheckEnvironment environment = CheckEnvironment.of(file, scopes, types, symbols,
        annotation -> CheckType.ERROR, diagnostics, Budget.builder().build()).withExterns(externs);
final HirFunction checked = TypeChecker.create(environment).checkFunction(function, declaration);
return checked.body().type().name();
