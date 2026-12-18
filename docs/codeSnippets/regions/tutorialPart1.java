import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.List;

public final class HarborTutorial {

    private HarborTutorial() {
    }

    public static void main(@NotNull final String[] args) {
        final Path config = Path.of(args.length > 0 ? args[0] : "config");
        System.out.println(part1(config));
        System.out.println("diagnostics " + diagnostics(config.resolve("server.ini")));
    }

    @NotNull
    public static List<Object> part1(@NotNull final Path configDir) {
        final XiniConfig config = Xini.load(configDir.resolve("server.ini"));

        final String host = config.getString("server.host");
        final int port = config.getInt("server.port");
        final int maxPlayers = config.getInt("server.max_players");
        final String motd = config.getString("server.motd");
        final String url = config.getString("database.url");
        final int pool = config.getInt("database.pool");
        return List.of(host, port, maxPlayers, motd, url, pool);
    }

    @NotNull
    public static List<String> diagnostics(@NotNull final Path file) {
        return Xini.tryLoad(file).codes();
    }
}
