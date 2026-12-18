final StringBuilder out = new StringBuilder();
final StringBuilder err = new StringBuilder();
final int status = XiniMain.run(List.of("explain", "XINI0001"), out, err, Path.of("."));
return status + " " + out.toString().lines().findFirst().orElse("");
