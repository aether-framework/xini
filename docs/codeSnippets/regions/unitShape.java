final UnitLiteralShape shape = UnitLiteralShape.split("1h30min");
if (shape == null) {
    throw new IllegalArgumentException("not a unit-shaped literal");
}
return shape.size() + ":" + shape.unit(1) + ":" + shape.category();
