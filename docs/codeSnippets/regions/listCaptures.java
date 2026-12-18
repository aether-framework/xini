final HirFunction checked = TypeChecker.create(environment).checkFunction(function, declaration);
final HirExpr.Closure closure = (HirExpr.Closure) checked.body();
return closure.captures().stream().map(LocalId::name).toList();
