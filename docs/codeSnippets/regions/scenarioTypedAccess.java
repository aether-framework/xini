final XiniConfig config = Xini.load(file);

final String host = config.getString("server.host");                 // required: throws when missing
final int port = config.getInt("server.port", 8080);                 // fallback only when missing
final long widened = config.getLong("server.port");                  // 8080 adapts to long
final @Nullable Integer backlog = config.findInt("server.backlog");  // null: the key is not in the file
final Duration timeout = config.getDuration("server.timeout");
final long maxUpload = config.getSize("server.max_upload");          // 10485760 bytes
final Mode mode = config.getEnum("server.mode", Mode.class, Mode.SAFE);
final List<String> admins = config.getList("server.admins", String.class);

// Arrays.asList keeps the null backlog; List.of would refuse it
return Arrays.asList(host, port, widened, backlog, timeout, maxUpload, mode, admins);
