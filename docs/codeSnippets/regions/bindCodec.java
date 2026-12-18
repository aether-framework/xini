final XiniCodec<PortRange> rangeCodec = XiniCodec.of(
        section -> new PortRange(section.getInt("first"), section.getInt("last")),
        (range, out) -> out.set("first", range.first()).set("last", range.last()));
final BindOptions options = BindOptions.defaults().withCodec(PortRange.class, rangeCodec);
final XiniConfig config = Xini.parse("#xini 1\n[server.range]\nfirst = 9000\nlast = 9002\n");
final RangeServer server = config.section("server").bind(RangeServer.class, options);
return server.range();
