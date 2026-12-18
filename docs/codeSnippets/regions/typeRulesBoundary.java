final TypeVerdict tuple = TypeRules.hostResult(
        CheckType.tupleOf(List.of(CheckType.INT, CheckType.INT)), TypeMembers.OPAQUE);
final TypeVerdict optionalElement = TypeRules.hostResult(
        CheckType.listOf(CheckType.optionalOf(CheckType.INT)), TypeMembers.OPAQUE);
return List.of(tuple.phrase(), optionalElement.phrase());
