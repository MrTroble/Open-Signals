package com.troblecodings.signals.tileentitys;

import java.util.Comparator;
import java.util.function.BiConsumer;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.server.ServerWorld;
import net.minecraft.world.server.TicketType;

public interface IChunkLoadable {

    public static final TicketType<BlockPos> UPDATE =
            TicketType.create("opensignals_update", Comparator.comparingLong(BlockPos::asLong), 40);

    default <T> boolean loadChunkAndGetTile(final Class<T> clazz, final ServerWorld world,
            final BlockPos pos, final BiConsumer<T, Chunk> consumer) {
        if (pos == null)
            return false;
        try {
            final ChunkPos chunkPos = new ChunkPos(pos);
            world.getChunkSource().addRegionTicket(UPDATE, chunkPos, 2, pos);
            final Chunk chunk = world.getChunk(chunkPos.x, chunkPos.z);
            final TileEntity entity = chunk.getBlockEntity(pos, Chunk.CreateEntityType.IMMEDIATE);
            if (entity != null && clazz.isInstance(entity)) {
                consumer.accept(clazz.cast(entity), chunk);
                return true;
            }
        } catch (final Exception e) {
            e.printStackTrace();
        }
        return false;
    }
}
