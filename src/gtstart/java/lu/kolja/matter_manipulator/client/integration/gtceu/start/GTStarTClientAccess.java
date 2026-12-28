package lu.kolja.matter_manipulator.client.integration.gtceu.start;

import com.gregtechceu.gtceu.api.block.PipeBlock;
import com.gregtechceu.gtceu.api.blockentity.PipeBlockEntity;
import com.lowdragmc.lowdraglib2.client.model.forge.LDLRendererModel.RendererBakedModel;
import lu.kolja.matter_manipulator.client.integration.gtceu.GTClientAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraftforge.client.model.data.ModelData;
import org.jetbrains.annotations.Nullable;

public final class GTStarTClientAccess implements GTClientAccess {

    @Override
    public ModelData pipeModelData(BlockState state, BlockAndTintGetter level, BlockPos pos, int connections, int blockedConnections) {
        var pipe = pipe(state, pos, connections, blockedConnections);
        if (pipe == null) {
            return ModelData.EMPTY;
        }
        return ModelData.builder()
                .with(RendererBakedModel.RENDERER, ((PipeBlock<?, ?, ?>) state.getBlock()).getRenderer(state))
                .with(RendererBakedModel.WORLD, new PipeLevel(level, pos, state, pipe))
                .with(RendererBakedModel.POS, pos)
                .with(RendererBakedModel.MODEL_DATA, ModelData.EMPTY)
                .build();
    }

    @Override
    public ModelData pipeModelData(BlockEntity pipe, BlockAndTintGetter level) {
        return ModelData.EMPTY;
    }

    @Override
    public @Nullable BlockEntity previewPipe(
            BlockState state,
            BlockPos pos,
            Level level,
            int connections,
            int blockedConnections,
            @Nullable Integer paintingColor
    ) {
        var pipe = pipe(state, pos, connections, blockedConnections);
        if (pipe == null) {
            return null;
        }
        pipe.setLevel(level);
        if (paintingColor != null) {
            pipe.setPaintingColor(paintingColor);
        }
        return pipe;
    }

    private static @Nullable PipeBlockEntity<?, ?> pipe(BlockState state, BlockPos pos, int connections, int blockedConnections) {
        if (!(state.getBlock() instanceof PipeBlock<?, ?, ?> pipeBlock)) {
            return null;
        }
        PipeBlockEntity<?, ?> pipe = pipeBlock.newBlockEntity(pos, state);
        if (pipe != null) {
            pipe.setConnections(connections);
            pipe.setBlockedConnections(blockedConnections);
        }
        return pipe;
    }

    private record PipeLevel(BlockAndTintGetter delegate, BlockPos pos, BlockState state, BlockEntity pipe)
            implements BlockAndTintGetter {

        @Override
        public float getShade(Direction direction, boolean shade) {
            return delegate.getShade(direction, shade);
        }

        @Override
        public LevelLightEngine getLightEngine() {
            return delegate.getLightEngine();
        }

        @Override
        public int getBlockTint(BlockPos at, ColorResolver colorResolver) {
            return delegate.getBlockTint(at, colorResolver);
        }

        @Override
        public @Nullable BlockEntity getBlockEntity(BlockPos at) {
            return pos.equals(at) ? pipe : null;
        }

        @Override
        public BlockState getBlockState(BlockPos at) {
            return pos.equals(at) ? state : delegate.getBlockState(at);
        }

        @Override
        public FluidState getFluidState(BlockPos at) {
            return getBlockState(at).getFluidState();
        }

        @Override
        public int getHeight() {
            return delegate.getHeight();
        }

        @Override
        public int getMinBuildHeight() {
            return delegate.getMinBuildHeight();
        }
    }
}
