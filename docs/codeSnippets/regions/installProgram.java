package de.splatgames.aether.xini.examples.quickstart;

import de.splatgames.aether.xini.Xini;
import org.jetbrains.annotations.NotNull;

public final class InstallCheck {

    private InstallCheck() {
    }

    public static void main(@NotNull final String[] args) {
        System.out.println("XINI " + Xini.version());
    }
}
