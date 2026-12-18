final HostFunction lookUp = call -> {
    final String name = call.getString(0);
    return name.isEmpty()
            ? HostResult.error(XiniValue.of("empty name"))
            : HostResult.of(XiniValue.of(name.length()));
};
return lookUp;
