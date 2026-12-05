package lu.kolja.matter_manipulator.api.client;

import lu.kolja.matter_manipulator.api.BlockSnapshot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import org.jetbrains.annotations.Nullable;

public interface PreviewView extends BlockAndTintGetter {

    @Nullable
    BlockSnapshot captured(BlockPos pos);
}
