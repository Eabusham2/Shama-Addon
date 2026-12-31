package shama.addon.util;

import net.minecraft.client.MinecraftClient;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.integrated.IntegratedServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;

import java.util.function.LongConsumer;

/**
 * How long players have spent near a chunk, in ticks.
 *
 * Only the server keeps this clock and nothing in the protocol sends it, so it can be read in singleplayer and in
 * worlds you host. On a server you joined there is nothing to read, and the caller is simply never called back.
 */
public final class InhabitedClock {
    private InhabitedClock() {}

    /** Reads the clock on the server thread, then hands the ticks over on the game thread. */
    public static void read(ChunkPos pos, LongConsumer then) {
        MinecraftClient mc = MinecraftClient.getInstance();
        IntegratedServer server = mc.getServer();
        World world = mc.world;
        if (server == null || world == null) return;
        RegistryKey<World> dimension = world.getRegistryKey();
        server.execute(() -> {
            ServerWorld there = server.getWorld(dimension);
            WorldChunk chunk = there == null ? null : there.getChunkManager().getWorldChunk(pos.x, pos.z);
            if (chunk == null) return;
            long ticks = chunk.getInhabitedTime();
            mc.execute(() -> then.accept(ticks));
        });
    }
}
