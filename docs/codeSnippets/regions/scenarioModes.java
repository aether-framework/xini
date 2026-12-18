final List<Object> seen = new ArrayList<>();

// 1. Production grants nothing: effective mode DENY. The file loads; plain keys work.
final XiniConfig denied = Xini.loader().scripts(Profile.PRODUCTION.scripts()).load(file);
seen.add(denied.getInt("pool.cpus"));                             // 4
seen.add(denied.isComputed("pool.workers"));                      // true
try {
    denied.getInt("pool.workers", 2);                             // the fallback does not apply
} catch (final XiniScriptDeniedException exception) {
    seen.add(exception.reason());                                 // HOST_GRANTS_DENY
    seen.add(exception.effectiveMode());                          // DENY
}

// 2. Staging grants TEXT: nothing runs, the source is available on request only.
final XiniConfig text = Xini.loader().scripts(Profile.STAGING.scripts()).load(file);
seen.add(text.getScriptText("pool.workers").source());            // " self.cpus * 2 "
try {
    text.getInt("pool.workers");                                  // still throws: a script is not an int
} catch (final XiniScriptDeniedException exception) {
    seen.add(exception.reason());                                 // HOST_GRANTS_TEXT
}

// 3. Development grants ALLOW: evaluated on first read, memoised, type-checked at load.
final XiniConfig allowed = Xini.loader().scripts(Profile.DEVELOPMENT.scripts()).load(file);
seen.add(new Pool(allowed.getInt("pool.cpus"), allowed.getInt("pool.workers")));   // 4 and 8
allowed.set("pool.cpus", 16);
seen.add(new Pool(allowed.getInt("pool.cpus"), allowed.getInt("pool.workers")));   // 16 and 32: cpus is read
return List.copyOf(seen);
