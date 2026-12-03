package net.frameblend.output.recording;

import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.state.level.BlockBreakingRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import java.util.ArrayList;

/** Retains the extracted inputs that LevelRenderer consumes during the first view. */
public final class WorldRenderStateSnapshot {
    private final ArrayList<EntityRenderState> entities = new ArrayList<>();
    private final ArrayList<BlockEntityRenderState> blockEntities = new ArrayList<>();
    private final ArrayList<BlockBreakingRenderState> breakingBlocks = new ArrayList<>();

    public void capture(LevelRenderState state) {
        clear();
        entities.addAll(state.entityRenderStates);
        blockEntities.addAll(state.blockEntityRenderStates);
        breakingBlocks.addAll(state.blockBreakingRenderStates);
    }

    public void restore(LevelRenderState state) {
        // The game view has already cleared these lists after submission. Give
        // the OBS view the same extracted objects, without extracting twice.
        state.entityRenderStates.clear(); state.entityRenderStates.addAll(entities);
        state.blockEntityRenderStates.clear(); state.blockEntityRenderStates.addAll(blockEntities);
        state.blockBreakingRenderStates.clear(); state.blockBreakingRenderStates.addAll(breakingBlocks);
    }

    public void clear() { entities.clear(); blockEntities.clear(); breakingBlocks.clear(); }
}
