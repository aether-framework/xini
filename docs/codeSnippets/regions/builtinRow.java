final BuiltinFunction half = new BuiltinFunction("integer.half",
        new BuiltinCost(BuiltinCost.Steps.CONSTANT, BuiltinCost.Allocation.NONE),
        (call, cost) -> {
            final var value = call.asLong(0);
            final long steps = cost.steps().charge(0L);
            return new BuiltinCode.OfLong((frame, context) -> {
                final long number = value.executeLong(frame, context);
                context.step(steps);
                return number / 2L;
            });
        });
return half.name() + " - " + half.cost().text();
