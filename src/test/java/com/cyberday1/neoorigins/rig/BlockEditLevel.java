package com.cyberday1.neoorigins.rig;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * A mocked {@link ServerLevel} backed by a block map, for code that sets blocks.
 * {@code setBlock} honours snapshot capture the way {@code Level#setBlock} does, and
 * {@link #spawnProtected} answers {@code mayInteract} false.
 */
public final class BlockEditLevel {

    public final ServerLevel level = Mockito.mock(ServerLevel.class);
    public final Map<BlockPos, BlockState> blocks = new HashMap<>();
    public final Set<BlockPos> spawnProtected = new HashSet<>();
    /** setBlock calls that changed a block outside a snapshot restore. */
    public int writes;

    public BlockEditLevel() {
        // Final as of NeoForge 26.4.0.9, and a mock skips field initialisers.
        try {
            var f = Level.class.getDeclaredField("capturedBlockSnapshots");
            f.setAccessible(true);
            f.set(level, new ArrayList<BlockSnapshot>());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        Mockito.when(level.dimension()).thenReturn(Level.OVERWORLD);
        Mockito.when(level.getBlockState(Mockito.any(BlockPos.class)))
            .thenAnswer(inv -> at(inv.getArgument(0)));
        Mockito.when(level.mayInteract(Mockito.any(), Mockito.any(BlockPos.class)))
            .thenAnswer(inv -> !spawnProtected.contains(((BlockPos) inv.getArgument(1)).immutable()));
        Mockito.when(level.setBlock(Mockito.any(BlockPos.class), Mockito.any(BlockState.class), Mockito.anyInt()))
            .thenAnswer(inv -> set(inv.getArgument(0), inv.getArgument(1), inv.getArgument(2)));
        Mockito.when(level.setBlockAndUpdate(Mockito.any(BlockPos.class), Mockito.any(BlockState.class)))
            .thenAnswer(inv -> set(inv.getArgument(0), inv.getArgument(1), 3));
        Mockito.when(level.destroyBlock(Mockito.any(BlockPos.class), Mockito.anyBoolean()))
            .thenAnswer(inv -> set(inv.getArgument(0), Blocks.AIR.defaultBlockState(), 3));
    }

    public BlockState at(BlockPos pos) {
        return blocks.getOrDefault(pos.immutable(), Blocks.AIR.defaultBlockState());
    }

    /** A mocked player in this level with build rights unless {@code mayBuild} is false. */
    public ServerPlayer player(boolean mayBuild) {
        ServerPlayer sp = Mockito.mock(ServerPlayer.class);
        Mockito.when(sp.level()).thenReturn(level);
        Mockito.when(sp.mayBuild()).thenReturn(mayBuild);
        return sp;
    }

    private boolean set(BlockPos pos, BlockState state, int flags) {
        pos = pos.immutable();
        BlockSnapshot snap = null;
        if (level.captureBlockSnapshots) {
            snap = BlockSnapshot.create(Level.OVERWORLD, level, pos, flags);
            level.capturedBlockSnapshots.add(snap);
        }
        if (at(pos) == state) {
            if (snap != null) level.capturedBlockSnapshots.remove(snap);
            return false;
        }
        blocks.put(pos, state);
        if (!level.restoringBlockSnapshots) writes++;
        return true;
    }
}
