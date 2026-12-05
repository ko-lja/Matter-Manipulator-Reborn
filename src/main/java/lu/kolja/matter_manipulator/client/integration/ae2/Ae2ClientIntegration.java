package lu.kolja.matter_manipulator.client.integration.ae2;

import appeng.api.implementations.parts.ICablePart;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.parts.IPartItem;
import appeng.api.util.AECableType;
import appeng.api.util.AEColor;
import appeng.block.AEBaseEntityBlock;
import appeng.block.networking.CableBusBlock;
import appeng.blockentity.networking.CableBusBlockEntity;
import appeng.client.render.cablebus.CableBusRenderState;
import appeng.client.render.cablebus.CableCoreType;
import lu.kolja.matter_manipulator.client.preview.PreviewDebugStats;
import lu.kolja.matter_manipulator.api.client.PreviewModels;
import lu.kolja.matter_manipulator.api.client.ClientIntegrationRegistrar;
import lu.kolja.matter_manipulator.api.client.ClientIntegrationContext;
import lu.kolja.matter_manipulator.api.client.ClientPreviewIntegration;
import lu.kolja.matter_manipulator.api.client.PreviewDetail;
import lu.kolja.matter_manipulator.api.DirectionTransform;
import lu.kolja.matter_manipulator.common.integration.ae2.Ae2Integration;
import lu.kolja.matter_manipulator.common.integration.ae2.Ae2NbtTransform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.client.model.data.ModelData;
import org.apache.commons.lang3.StringUtils;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class Ae2ClientIntegration {

    private static final String CABLE_ITEM = "cable_item";
    private static final String PARTS = "parts";
    private static final String FACADES = "facades";
    private static final String ITEM = "item";
    private static final String CENTER = "center";
    private static final String CONNECTIONS = "connections";
    private static final Map<ResourceLocation, Optional<CableAppearance>> CABLE_APPEARANCES = new HashMap<>();
    private static final Map<SimpleCableKey, ModelData> SIMPLE_CABLE_DATA = new HashMap<>();
    private static final Map<BlockState, Optional<AECableType[]>> NODE_HOSTS = new ConcurrentHashMap<>();

    private Ae2ClientIntegration() {}

    public static void register(ClientIntegrationRegistrar registrar) {
        registrar.preview(
                Ae2Integration.CABLE_ID,
                new CablePreviewIntegration(),
                state -> state.getBlock() instanceof CableBusBlock
        );
    }

    private static final class CablePreviewIntegration implements ClientPreviewIntegration {

        @Override
        public ModelData create(ClientIntegrationContext.CapturedPreview context) {
            if (context.captured() == null || !(context.state().getBlock() instanceof EntityBlock entityBlock)) {
                return ModelData.EMPTY;
            }
            var payload = context.payload(Ae2Integration.CABLE_ID);
            var appearance = cableAppearance(payload);
            var connections = connections(context, payload, appearance);
            if (appearance != null && (context.detail() != PreviewDetail.FULL || !hasAttachments(payload))) {
                return simpleRenderData(appearance, connections);
            }
            if (context.detail() != PreviewDetail.FULL) {
                return ModelData.EMPTY;
            }
            var cableBusTag = cableBusTag(payload);
            if (cableBusTag.isEmpty()) {
                return ModelData.EMPTY;
            }
            PreviewDebugStats.fakeBlockEntityCreated();
            var blockEntity = entityBlock.newBlockEntity(context.pos(), context.state());
            if (!(blockEntity instanceof CableBusBlockEntity cableBus)) {
                return ModelData.EMPTY;
            }
            cableBus.getCableBus().readFromNBT(cableBusTag);
            cableBus.setLevel(context.level());
            var cable = cableBus.getCableBus().getPart(null);
            if (cable != null) {
                cable.readVisualStateFromNBT(visualConnections(connections.keySet()));
            }
            var renderState = cableBus.getCableBus().getRenderState();
            setConnections(renderState, connections);
            renderState.setPos(context.pos());
            var baseData = renderData(renderState);
            return PreviewModels.blockModelData(
                    new PreviewModels.SingleBlockPreviewLevel(
                            context.level(),
                            context.pos(),
                            context.state(),
                            cableBus
                    ),
                    context.pos(),
                    context.state(),
                    baseData
            );
        }

        @Override
        public ModelData fromWorld(ClientIntegrationContext.WorldPreview context) {
            if (!(context.sourceState().getBlock() instanceof CableBusBlock)
                    || !(context.previewState().getBlock() instanceof EntityBlock entityBlock)
                    || !(context.level().getBlockEntity(context.sourcePos()) instanceof CableBusBlockEntity sourceCableBus)) {
                return ModelData.EMPTY;
            }
            var sourceState = transformed(sourceCableBus.getCableBus().getRenderState(), context.transform());
            if (context.detail() != PreviewDetail.FULL) {
                sourceState.setPos(context.previewPos());
                return renderData(sourceState);
            }
            PreviewDebugStats.fakeBlockEntityCreated();
            var blockEntity = entityBlock.newBlockEntity(context.previewPos(), context.previewState());
            if (!(blockEntity instanceof CableBusBlockEntity previewCableBus)) {
                return ModelData.EMPTY;
            }
            var data = new CompoundTag();
            sourceCableBus.getCableBus().writeToNBT(data);
            previewCableBus.getCableBus().readFromNBT(Ae2NbtTransform.transformCableBusDirections(data, context.transform()));
            previewCableBus.setLevel(context.level());

            var sourceCable = sourceCableBus.getCableBus().getPart(null);
            var previewCable = previewCableBus.getCableBus().getPart(null);
            if (sourceCable instanceof ICablePart cable && previewCable != null) {
                var directions = new HashSet<Direction>();
                for (var direction : Direction.values()) {
                    if (cable.isConnected(direction)) {
                        directions.add(context.transform().transform(direction));
                    }
                }
                if (!directions.isEmpty()) {
                    previewCable.readVisualStateFromNBT(visualConnections(directions));
                }
            }

            var renderState = previewCableBus.getCableBus().getRenderState();
            copyConnections(sourceState, renderState);
            renderState.setPos(context.previewPos());
            var baseData = renderData(renderState);
            return PreviewModels.blockModelData(
                    new PreviewModels.SingleBlockPreviewLevel(
                            context.level(),
                            context.previewPos(),
                            context.previewState(),
                            previewCableBus
                    ),
                    context.previewPos(),
                    context.previewState(),
                    baseData
            );
        }
    }

    private static Map<Direction, AECableType> connections(ClientIntegrationContext.CapturedPreview context,
            CompoundTag payload, @Nullable CableAppearance appearance) {
        var connections = new EnumMap<Direction, AECableType>(Direction.class);
        if (appearance == null) {
            return connections;
        }
        if (!context.lineDirections().isEmpty()) {
            for (var side : context.lineDirections()) {
                connections.put(side, appearance.cableType());
            }
            return connections;
        }
        var parts = payload.getCompound(PARTS);
        for (var side : Direction.values()) {
            if (parts.contains(side.getName(), Tag.TAG_COMPOUND)) {
                continue;
            }
            var neighbourPos = context.pos().relative(side);
            var neighbour = context.view().getBlockState(neighbourPos);
            if (neighbour.getBlock() instanceof CableBusBlock) {
                var captured = context.view().captured(neighbourPos);
                var neighbourPayload = captured == null ? null : captured.payload(Ae2Integration.CABLE_ID);
                if (neighbourPayload == null) {
                    connections.put(side, appearance.cableType());
                    continue;
                }
                var other = cableAppearance(neighbourPayload);
                if (other == null || neighbourPayload.getCompound(PARTS).contains(side.getOpposite().getName())
                        || !sameNetworkColor(appearance.color(), other.color())) {
                    continue;
                }
                connections.put(side, AECableType.min(appearance.cableType(), other.cableType()));
                continue;
            }
            nodeHostTypes(neighbour).ifPresent(types -> connections.put(side,
                    AECableType.min(appearance.cableType(), types[side.getOpposite().ordinal()])));
        }
        return connections;
    }

    private static boolean sameNetworkColor(AEColor color, AEColor other) {
        return color == other || color == AEColor.TRANSPARENT || other == AEColor.TRANSPARENT;
    }

    private static Optional<AECableType[]> nodeHostTypes(BlockState state) {
        if (!(state.getBlock() instanceof AEBaseEntityBlock<?> entityBlock)) {
            return Optional.empty();
        }
        return NODE_HOSTS.computeIfAbsent(state, ignored -> {
            try {
                var blockEntity = entityBlock.newBlockEntity(BlockPos.ZERO, state);
                if (!(blockEntity instanceof IInWorldGridNodeHost host)) {
                    return Optional.empty();
                }
                var types = new AECableType[Direction.values().length];
                for (var side : Direction.values()) {
                    types[side.ordinal()] = host.getCableConnectionType(side);
                }
                return Optional.of(types);
            } catch (RuntimeException | LinkageError exception) {
                return Optional.empty();
            }
        });
    }

    private static void setConnections(CableBusRenderState state, Map<Direction, AECableType> connections) {
        state.getConnectionTypes().clear();
        state.getConnectionTypes().putAll(connections);
        state.getCableBusAdjacent().clear();
    }

    private static void copyConnections(CableBusRenderState source, CableBusRenderState target) {
        target.getConnectionTypes().clear();
        target.getConnectionTypes().putAll(source.getConnectionTypes());
        target.getCableBusAdjacent().clear();
        target.getCableBusAdjacent().addAll(source.getCableBusAdjacent());
        target.getChannelsOnSide().clear();
        target.getChannelsOnSide().putAll(source.getChannelsOnSide());
    }

    private static ModelData renderData(CableBusRenderState state) {
        PreviewDebugStats.modelDataBuilt();
        PreviewDebugStats.ae2ModelDataBuilt();
        var key = new ArrayList<Object>();
        key.add(state.getCableType());
        key.add(state.getCoreType());
        key.add(state.getCableColor());
        key.add(state.getConnectionTypes());
        key.add(state.getCableBusAdjacent());
        key.add(state.getChannelsOnSide());
        var attachments = new HashMap<Direction, Object>();
        state.getAttachments().forEach((side, model) -> attachments.put(side, List.copyOf(model.getModels())));
        key.add(attachments);
        key.add(state.getAttachmentConnections());
        var facades = new HashMap<Direction, Object>();
        state.getFacades().forEach((side, facade) -> facades.put(side,
                List.of(facade.getSourceBlock(), facade.isTransparent())));
        key.add(facades);
        key.add(state.getPos());
        key.add(state.getBoundingBoxes());
        key.add(state.getPartModelData());
        return PreviewModels.withPropertyKey(ModelData.builder().with(CableBusRenderState.PROPERTY, state).build(),
                CableBusRenderState.PROPERTY, key);
    }

    static CableBusRenderState transformed(CableBusRenderState source, DirectionTransform transform) {
        var state = new CableBusRenderState();
        state.setCableType(source.getCableType());
        state.setCoreType(source.getCoreType());
        state.setCableColor(source.getCableColor());
        source.getConnectionTypes().forEach((side, type) -> state.getConnectionTypes().put(transform.transform(side), type));
        source.getCableBusAdjacent().forEach(side -> state.getCableBusAdjacent().add(transform.transform(side)));
        source.getChannelsOnSide().forEach((side, channels) ->
                state.getChannelsOnSide().put(transform.transform(side), channels));
        source.getAttachments().forEach((side, model) -> state.getAttachments().put(transform.transform(side), model));
        source.getAttachmentConnections().forEach((side, connection) ->
                state.getAttachmentConnections().put(transform.transform(side), connection));
        source.getFacades().forEach((side, facade) -> state.getFacades().put(transform.transform(side), facade));
        source.getPartModelData().forEach((side, data) -> state.getPartModelData().put(transform.transform(side), data));
        for (var box : source.getBoundingBoxes()) {
            state.getBoundingBoxes().add(transformed(box, transform));
        }
        return state;
    }

    private static AABB transformed(AABB box, DirectionTransform transform) {
        var min = transformed(box.minX, box.minY, box.minZ, transform);
        var max = transformed(box.maxX, box.maxY, box.maxZ, transform);
        return new AABB(min[0], min[1], min[2], max[0], max[1], max[2]);
    }

    private static double[] transformed(double x, double y, double z, DirectionTransform transform) {
        var source = new double[] {x, y, z};
        var result = new double[3];
        for (var axis : Direction.Axis.values()) {
            var target = transform.transform(Direction.fromAxisAndDirection(axis, Direction.AxisDirection.POSITIVE));
            double value = source[axis.ordinal()];
            result[target.getAxis().ordinal()] =
                    target.getAxisDirection() == Direction.AxisDirection.POSITIVE ? value : 1.0D - value;
        }
        return result;
    }

    private static ModelData simpleRenderData(CableAppearance appearance, Map<Direction, AECableType> connections) {
        var key = new SimpleCableKey(appearance.cableType(), appearance.color(), Map.copyOf(connections));
        return SIMPLE_CABLE_DATA.computeIfAbsent(key, ignored -> {
            PreviewDebugStats.modelDataBuilt();
            PreviewDebugStats.ae2ModelDataBuilt();
            var state = new CableBusRenderState();
            state.setCableType(appearance.cableType());
            state.setCoreType(CableCoreType.fromCableType(appearance.cableType()));
            state.setCableColor(appearance.color());
            state.setPos(BlockPos.ZERO);
            setConnections(state, connections);
            for (var side : Direction.values()) {
                state.getChannelsOnSide().put(side, 0);
            }
            return PreviewModels.withPropertyKey(
                    ModelData.builder().with(CableBusRenderState.PROPERTY, state).build(),
                    CableBusRenderState.PROPERTY,
                    key
            );
        });
    }

    private static @Nullable CableAppearance cableAppearance(CompoundTag payload) {
        if (!payload.contains(CABLE_ITEM, Tag.TAG_STRING)) {
            return null;
        }
        var cableId = ResourceLocation.tryParse(payload.getString(CABLE_ITEM));
        if (cableId == null) {
            return null;
        }
        return CABLE_APPEARANCES.computeIfAbsent(cableId, Ae2ClientIntegration::loadAppearance).orElse(null);
    }

    private static Optional<CableAppearance> loadAppearance(ResourceLocation cableId) {
        var item = BuiltInRegistries.ITEM.get(cableId);
        if (!(item instanceof IPartItem<?> partItem)) {
            return Optional.empty();
        }
        var part = partItem.createPart();
        if (!(part instanceof ICablePart cable)) {
            return Optional.empty();
        }
        return Optional.of(new CableAppearance(cable.getCableConnectionType(), cable.getCableColor()));
    }

    private static boolean hasAttachments(CompoundTag payload) {
        if (!payload.getCompound(FACADES).isEmpty()) {
            return true;
        }
        for (var side : payload.getCompound(PARTS).getAllKeys()) {
            if (!CENTER.equals(side)) {
                return true;
            }
        }
        return false;
    }

    private static CompoundTag cableBusTag(CompoundTag payload) {
        var cableBus = new CompoundTag();
        var parts = payload.getCompound(PARTS);
        for (var sideName : parts.getAllKeys()) {
            var itemId = parts.getCompound(sideName).getCompound(ITEM).getString("id");
            var side = CENTER.equals(sideName) ? null : Direction.byName(sideName);
            if (itemId.isEmpty() || side == null && !CENTER.equals(sideName)) {
                continue;
            }
            var part = new CompoundTag();
            part.putString("id", itemId);
            cableBus.put(side == null ? "cable" : side.getSerializedName(), part);
        }
        if (!cableBus.contains("cable") && payload.contains(CABLE_ITEM, Tag.TAG_STRING)) {
            var cable = new CompoundTag();
            cable.putString("id", payload.getString(CABLE_ITEM));
            cableBus.put("cable", cable);
        }
        var facades = payload.getCompound(FACADES);
        for (var sideName : facades.getAllKeys()) {
            var side = Direction.byName(sideName);
            if (side != null) {
                cableBus.put("facade" + StringUtils.capitalize(side.getSerializedName()),
                        facades.getCompound(sideName).copy());
            }
        }
        return cableBus;
    }

    private static CompoundTag visualConnections(Set<Direction> directions) {
        var tag = new CompoundTag();
        var connections = new ListTag();
        for (var direction : directions) {
            connections.add(StringTag.valueOf(direction.getSerializedName()));
        }
        tag.put(CONNECTIONS, connections);
        return tag;
    }

    private record CableAppearance(AECableType cableType, AEColor color) {}

    private record SimpleCableKey(AECableType cableType, AEColor color, Map<Direction, AECableType> connections) {}
}
