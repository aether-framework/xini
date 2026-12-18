final ScriptCeiling ceiling = ScriptCeiling.of(ScriptMode.DENY)
        .withBelow(ResourceId.parse("mem:/trusted/"), ScriptMode.ALLOW);
return ceiling.grantFor(ResourceId.parse("mem:/trusted/app.xini")).keyword() + " "
        + ceiling.grantFor(ResourceId.parse("mem:/other/app.xini")).keyword();
