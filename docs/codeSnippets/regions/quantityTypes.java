final ResourceId resource = ResourceId.parse("mem:/game.xini");
final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
        List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
final QuantityDeclaration declaration = new QuantityDeclaration(resource, "Ticks", false,
        de.splatgames.aether.nodes.source.Span.of(0, 0, 32),
        de.splatgames.aether.nodes.source.Span.of(0, 5, 10), XiniType.LONG,
        List.of(new QuantityDeclaration.UnitSite("t",
                        de.splatgames.aether.nodes.source.Span.of(0, 13, 14),
                        de.splatgames.aether.nodes.source.Span.of(0, 17, 18), java.math.BigInteger.ONE),
                new QuantityDeclaration.UnitSite("sec",
                        de.splatgames.aether.nodes.source.Span.of(0, 20, 23),
                        de.splatgames.aether.nodes.source.Span.of(0, 26, 29),
                        java.math.BigInteger.valueOf(20))), ticks);
final QuantityTypes quantities = QuantityTypes.of(resource, List.of(declaration));
final QuantityDeclaration found = Objects.requireNonNull(quantities.find("Ticks"), "Ticks");
return Objects.requireNonNull(found.type(), "Ticks.type").units();
