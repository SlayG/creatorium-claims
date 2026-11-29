package dev.curatorium.claims.text;

import dev.curatorium.claims.net.ClaimsTextPayload;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The server's editable copy of the texts: {@code config/creatorium_claims/messages.properties}.
 * Written with the defaults on first start; lines removed from it fall back to the defaults, so
 * new texts from updates still show. {@code /claims reload} re-reads it and updates every player.
 */
public final class MessagesFile {
    private static final Logger LOG = LoggerFactory.getLogger("Creatorium Claims");
    private static final String RESOURCE = "/creatorium_claims/messages.properties";

    public static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("creatorium_claims").resolve("messages.properties");
    }

    /** Loads the file (creating it from the defaults if missing). Returns how many lines differ from the defaults. */
    public static int load() {
        Path file = file();
        Map<String, String> custom = new HashMap<>();
        try {
            if (Files.notExists(file)) {
                Files.createDirectories(file.getParent());
                try (InputStream in = MessagesFile.class.getResourceAsStream(RESOURCE)) {
                    if (in != null) Files.copy(in, file);
                }
            } else {
                Properties p = new Properties();
                try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    p.load(r);
                }
                p.forEach((k, v) -> custom.put((String) k, (String) v));
            }
        } catch (IOException e) {
            LOG.error("Could not read {}; using the built-in texts", file, e);
        }
        Msg.use(custom);
        int changed = 0;
        for (var e : custom.entrySet()) if (!e.getValue().equals(Msg.defaults().get(e.getKey()))) changed++;
        return changed;
    }

    /** Sends the current texts to one player (on login) or everyone (after a reload). */
    public static void send(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new ClaimsTextPayload(Msg.table()));
    }

    public static void sendAll(MinecraftServer server) {
        PacketDistributor.sendToAllPlayers(new ClaimsTextPayload(Msg.table()));
    }

    private MessagesFile() {}
}
