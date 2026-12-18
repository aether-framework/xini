final UnitLiterals.Evaluation evaluation = UnitLiterals.DURATION.evaluate("1h30min");
final BigInteger count = evaluation.count();
if (count == null) {
    throw new IllegalStateException(evaluation.outcome().name());
}
return List.of(evaluation.outcome(), count, UnitLiterals.DURATION.print(count));
