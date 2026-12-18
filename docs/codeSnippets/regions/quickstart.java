package de.splatgames.aether.xini.examples.quickstart;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.read.XiniRender;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;

public final class Quickstart {

    private Quickstart() {
    }

    public static void main(@NotNull final String[] args) {
        final Path configDir = Path.of(args[0]);
        if (args.length > 1 && args[1].equals("check")) {
            System.out.print(check(configDir));
        } else {
            System.out.println(read(configDir));
        }
    }

    @NotNull
    public static String read(@NotNull final Path configDir) {
        final XiniConfig config = Xini.load(configDir.resolve("server.xini"));
        final String host = config.getString("server.host");
        final int port = config.getInt("server.port");
        return "harbor listens on " + host + ":" + port;
    }

    @NotNull
    public static String check(@NotNull final Path configDir) {
        return Xini.tryLoad(configDir.resolve("server.xini")).render(XiniRender.plain());
    }
}
