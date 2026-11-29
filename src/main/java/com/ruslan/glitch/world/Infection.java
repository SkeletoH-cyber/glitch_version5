package com.ruslan.glitch.world;

import com.ruslan.glitch.block.ModBlocks;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import net.minecraft.world.StructureWorldAccess;

/**
 * "Заражение": блоки Глича проступают в деревьях и в земле. Работает только после того, как Глич зашёл в мир.
 * active читается и из потоков генерации мира, поэтому volatile.
 */
public final class Infection {
    public static volatile boolean active = false;
    private static final int F = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    private Infection() {}

    /** Раз в несколько секунд заражает пару мест на расстоянии 22-68 блоков от игрока. */
    public static void pass(ServerWorld w, ServerPlayerEntity p, int tries) {
        Random r = w.random;
        for (int i = 0; i < tries; i++) {
            double ang = r.nextDouble() * Math.PI * 2;
            int d = 22 + r.nextInt(46);
            int x = p.getBlockX() + (int) (Math.cos(ang) * d);
            int z = p.getBlockZ() + (int) (Math.sin(ang) * d);
            if (!w.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) continue;
            infectColumn(w, x, z, r);
        }
    }

    private static Block pick(Random r, Block... b) {
        return b[r.nextInt(b.length)];
    }

    /** Заражает дерево (листья и ствол) или землю в точке x,z. Работает и во время генерации чанка. */
    public static boolean infectColumn(StructureWorldAccess w, int x, int z, Random r) {
        int top = w.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z);
        BlockPos.Mutable m = new BlockPos.Mutable(x, top - 1, z);
        BlockState s = w.getBlockState(m);

        if (s.isIn(BlockTags.LEAVES)) { // дерево: несколько листьев и кусок ствола становятся глитч-блоками
            int n = 1 + r.nextInt(3);
            for (int i = 0; i < n; i++) {
                m.set(x + r.nextInt(3) - 1, top - 1 - r.nextInt(2), z + r.nextInt(3) - 1);
                if (w.getBlockState(m).isIn(BlockTags.LEAVES)) {
                    w.setBlockState(m, pick(r, ModBlocks.GLITCH_BLOCK, ModBlocks.ERROR_BLOCK).getDefaultState(), F);
                }
            }
            for (int dy = 2; dy <= 14; dy++) {
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        m.set(x + dx, top - dy, z + dz);
                        if (w.getBlockState(m).isIn(BlockTags.LOGS)) {
                            w.setBlockState(m, pick(r, ModBlocks.GLITCH_BLOCK, ModBlocks.CORRUPTED_PLANKS).getDefaultState(), F);
                            return true;
                        }
                    }
                }
            }
            return true;
        }
        if (s.isIn(BlockTags.LOGS)) {
            w.setBlockState(m, ModBlocks.CORRUPTED_PLANKS.getDefaultState(), F);
            return true;
        }

        // земля: верхний блок и несколько соседних превращаются в "испорченный камень", изредка в глитч-блок
        if (s.isAir() || !s.getFluidState().isEmpty() || s.hasBlockEntity() || !s.isFullCube(w, m)) return false;
        Block ground = pick(r, ModBlocks.CORRUPTED_STONE, ModBlocks.CORRUPTED_STONE, ModBlocks.CORRUPTED_STONE,
                ModBlocks.GLITCH_BLOCK, ModBlocks.ERROR_BLOCK);
        w.setBlockState(m, ground.getDefaultState(), F);
        int extra = r.nextInt(4);
        for (int i = 0; i < extra; i++) {
            int nx = x + r.nextInt(3) - 1, nz = z + r.nextInt(3) - 1;
            int ny = w.getTopY(Heightmap.Type.MOTION_BLOCKING, nx, nz) - 1;
            m.set(nx, ny, nz);
            BlockState ns = w.getBlockState(m);
            if (!ns.isAir() && ns.getFluidState().isEmpty() && !ns.hasBlockEntity() && ns.isFullCube(w, m)
                    && !ns.isIn(BlockTags.LEAVES) && !ns.isIn(BlockTags.LOGS)) {
                w.setBlockState(m, ModBlocks.CORRUPTED_STONE.getDefaultState(), F);
            }
        }
        return true;
    }
}
