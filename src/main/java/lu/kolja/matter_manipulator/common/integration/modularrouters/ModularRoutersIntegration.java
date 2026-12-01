package lu.kolja.matter_manipulator.common.integration.modularrouters;

import net.minecraft.Util;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import lu.kolja.matter_manipulator.api.*;
import me.desht.modularrouters.block.ModularRouterBlock;
import me.desht.modularrouters.block.tile.ModularRouterBlockEntity;
import me.desht.modularrouters.item.augment.AugmentItem;
import me.desht.modularrouters.item.module.ModuleItem;
import me.desht.modularrouters.item.module.TargetedModule;
import me.desht.modularrouters.logic.ModuleTarget;
import me.desht.modularrouters.util.BlockUtil;
import me.desht.modularrouters.util.MiscUtil;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public final class ModularRoutersIntegration {

    public static final ResourceLocation ROUTER_ID = ResourceLocation.fromNamespaceAndPath("modularrouters", "router");
    public static final ResourceLocation ORIENTATION_ID = ResourceLocation.fromNamespaceAndPath("modularrouters", "orientation");

    public static void register(IntegrationRegistrar registrar) {
        var router = block("modular_router");
        registrar.block(ROUTER_ID, new RouterIntegration(), router);
        registrar.block(ORIENTATION_ID, new OrientationIntegration(), router);
    }

    private static Block block(String path) {
        return ForgeRegistries.BLOCKS.getHolder(ResourceLocation.fromNamespaceAndPath("modularrouters", path))
            .orElseThrow(() -> new IllegalStateException("Modular Routers did not register modularrouters:" + path))
            .value();
    }

    private static final class OrientationIntegration implements BlockIntegration {
        @Override
        public @Nullable BlockState transformState(IntegrationContext.Transform context, @Nullable BlockState transformed) {
            if (transformed == null) {
                return null;
            }
            var state = context.state();
            var facing = state.getValue(ModularRouterBlock.FACING);
            transformed = transformed.setValue(ModularRouterBlock.FACING, context.transform().transform(facing));
            return transformed;
        }
    }

    private static final class RouterIntegration implements BlockIntegration {
        private static final int BUFFER_SLOT_COUNT = 1;
        private static final int UPGRADE_SLOT_COUNT = 5;
        private static final int MODULE_SLOT_COUNT = 9;

        @Override
        public CompoundTag capture(IntegrationContext.Capture context) {
            return context.blockEntity() instanceof ModularRouterBlockEntity router ? captureRouter(context, router) : new CompoundTag();
        }

        private static CompoundTag captureRouter(@Nullable IntegrationContext.Capture context, ModularRouterBlockEntity router) {
            var result = new CompoundTag();

            var additionalData = new CompoundTag();
            router.saveAdditional(additionalData);

            if (additionalData.contains("Redstone", Tag.TAG_STRING)) {
                result.putString("redstone", additionalData.getString("Redstone"));
            }
            if (additionalData.contains("EnergyDirection", Tag.TAG_STRING)) {
                result.putString("energyDirection", additionalData.getString("EnergyDirection"));
            }
            if (additionalData.getBoolean("Active")) {
                result.putBoolean("active", true);
            }
            if (additionalData.getBoolean("EcoMode")) {
                result.putBoolean("ecoMode", true);
            }

            for (var i = 0; i < MODULE_SLOT_COUNT; i++) {
                var handler = router.getModules();
                var item = handler.getStackInSlot(i);
                if (!item.isEmpty()) {
                    result.put("module" + i, captureModule(context, item));
                }
            }
            for (var i = 0; i < UPGRADE_SLOT_COUNT; i++) {
                var handler = router.getUpgrades();
                var item = handler.getStackInSlot(i);
                if (!item.isEmpty()) {
                    result.put("upgrade" + i, item.serializeNBT());
                }
            }
            for (var i = 0; i < BUFFER_SLOT_COUNT; i++) {
                var handler = router.getBuffer();
                var item = handler.getStackInSlot(i);
                if (!item.isEmpty()) {
                    result.put("buffer" + i, item.serializeNBT());
                }
            }

            return result;
        }

        private static boolean isTargetInContext(@Nullable IntegrationContext.Capture context, ModuleTarget target) {
            if (context == null) return false;
            //noinspection resource
            return context.level().dimension().equals(target.gPos.dimension()) && context.inSelection(target.gPos.pos());
        }

        public static CompoundTag serializeGlobalPosOffset(IntegrationContext.Capture context, GlobalPos globalPos) {
            var offset = globalPos.pos().subtract(context.pos());
            return NbtUtils.writeBlockPos(offset);
        }

        private static CompoundTag captureModule(@Nullable IntegrationContext.Capture context, ItemStack module) {
            var moduleTag = module.serializeNBT();
            var moduleNbtTag = moduleTag.getCompound("tag");

            if (!moduleNbtTag.isEmpty() && module.getItem() instanceof TargetedModule) {
                var singleTarget = TargetedModule.getTarget(module);
                if (singleTarget != null && isTargetInContext(context, singleTarget)) {
                    var targetNbt = new CompoundTag();
                    targetNbt.put("pos", serializeGlobalPosOffset(context, singleTarget.gPos));
                    targetNbt.putByte("face", (byte) singleTarget.face.get3DDataValue());
                    moduleTag.put("modularRouterSingleTarget", targetNbt);
                }

                var targets = Util.make(new ListTag(), (listTag) -> TargetedModule.getTargets(module, false)
                    .stream()
                    .filter(target -> isTargetInContext(context, target))
                    .forEach(target -> {
                        var targetNbt = new CompoundTag();
                        targetNbt.put("pos", serializeGlobalPosOffset(context, target.gPos));
                        targetNbt.putByte("face", (byte) target.face.get3DDataValue());
                        listTag.add(targetNbt);
                    }));
                if (!targets.isEmpty()) {
                    moduleTag.put("modularRouterMultiTarget", targets);
                }

                moduleNbtTag.getCompound("modularrouters").remove("MultiTarget");
                moduleTag.getCompound("modularrouters").remove("Target");
            }

            return moduleTag;
        }


        @Override
        public CompoundTag transform(IntegrationContext.Transform context, CompoundTag payload) {
            var result = payload.copy();
            if (result.isEmpty()) {
                return result;
            }

            for (var i = 0; i < MODULE_SLOT_COUNT; i++) {
                if (!result.contains("module" + i)) continue;
                var itemTag = result.getCompound("module" + i);
                var itemTagCopy = itemTag.copy();
                itemTagCopy.remove("tag");
                var item = ItemStack.of(itemTagCopy);
                if (item.isEmpty() || !(item.getItem() instanceof TargetedModule)) {
                    continue;
                }
                var singleTargetNbt = child(itemTag, "modularRouterSingleTarget");
                if (!singleTargetNbt.isEmpty()) {
                    transformTarget(context, singleTargetNbt);
                }
                var targetsNbt = itemTag.getList("modularRouterMultiTarget", Tag.TAG_COMPOUND);
                for (var j = 0; j < targetsNbt.size(); j++) {
                    transformTarget(context, targetsNbt.getCompound(j));
                }
            }
            return result;
        }

        private void transformTarget(IntegrationContext.Transform context, CompoundTag targetNbt) {
            var face = Direction.from3DDataValue(targetNbt.getByte("face"));
            face = context.transform().transform(face);
            targetNbt.putByte("face", (byte) face.get3DDataValue());
            var offset = NbtUtils.readBlockPos(targetNbt.getCompound("pos"));
            context.transform().transformOffset(offset);
            targetNbt.put("pos", NbtUtils.writeBlockPos(offset));
        }

        @Override
        public PlacementPreparationPlan preparation(IntegrationContext.Preparation context, CompoundTag payload) {
            var unfounded = payload.copy();

            for (var i = 0; i < MODULE_SLOT_COUNT; i++) {
                unfounded.remove("module" + i);
                for (var j = 0; j < MODULE_SLOT_COUNT; j++) {
                    var key = "module" + j;
                    var item = stack(payload, key);
                    if (item.getItem() instanceof ModuleItem && item.getTag() != null) {
                        child(child(payload, key), "tag").remove("Augments");
                    }
                }
            }
            for (var i = 0; i < UPGRADE_SLOT_COUNT; i++) {
                unfounded.remove("upgrade" + i);
            }
            for (var i = 0; i < BUFFER_SLOT_COUNT; i++) {
                unfounded.remove("buffer" + i);
            }

            var plan = PlacementPreparationPlan.builder(unfounded);

            for (var i = 0; i < MODULE_SLOT_COUNT; i++) {
                var key = "module" + i;
                var item = stack(payload, key);
                if (item.isEmpty()) continue;

                var baseItem = item.copy();
                baseItem.setTag(null);

                var component = plan.component(ItemRequirement.exact(baseItem).withVariants(s -> {
                    var counter = new AugmentItem.AugmentCounter(s);
                    return counter.getAugments().isEmpty();
                }), (prepared, acquired) -> {
                    if (acquired.isEmpty()) return;
                    prepared.put(key, item.serializeNBT());
                });

                if (item.getItem() instanceof ModuleItem && item.getTag() != null) {
                    var agumentsHandler = new ItemStackHandler();
                    agumentsHandler.deserializeNBT(child(child(item.getTag(), "modularrouters"), "Augments"));
                    for (var j = 0; j < agumentsHandler.getSlots(); j++) {
                        var slotIndex = j;
                        var augment = agumentsHandler.getStackInSlot(slotIndex);
                        if (augment.isEmpty()) continue;
                        component.component(ItemRequirement.exact(augment), (prepared, acquired) -> {
                            if (acquired.isEmpty()) return;
                            addToAugmentsInventory(child(prepared, key), slotIndex, acquired);
                        });
                    }
                }
            }
            for (var i = 0; i < UPGRADE_SLOT_COUNT; i++) {
                var key = "upgrade" + i;
                var item = stack(payload, key);
                if (item.isEmpty()) continue;
                plan.component(ItemRequirement.exact(item), (prepared, acquired) -> {
                    if (acquired.isEmpty()) return;
                    prepared.put(key, acquired.serializeNBT());
                });
            }
            for (var i = 0; i < BUFFER_SLOT_COUNT; i++) {
                var key = "buffer" + i;
                var item = stack(payload, key);
                if (item.isEmpty()) continue;
                plan.component(ItemRequirement.exact(item), (prepared, acquired) -> {
                    if (acquired.isEmpty()) return;
                    prepared.put(key, acquired.serializeNBT());
                });
            }


            return plan.build();
        }

        private record Install(ItemStackHandler handler, int slot, ItemStack stack) {
        }

        private static List<Install> installs(ModularRouterBlockEntity router, CompoundTag payload) {
            var level = router.nonNullLevel();

            var installs = new ArrayList<Install>();
            for (var i = 0; i < MODULE_SLOT_COUNT; i++) {
                var key = "module" + i;
                var moduleNbt = payload.getCompound(key).copy();
                if (moduleNbt.contains("modularRouterSingleTarget", Tag.TAG_COMPOUND)) {
                    var offsetTargetNbt = moduleNbt.getCompound("modularRouterSingleTarget");
                    var targetNbt = targetFromOffsetTarget(router, level, offsetTargetNbt);
                    child(child(moduleNbt, "tag"), "modularrouters").put("Target", targetNbt);
                    moduleNbt.remove("modularRouterSingleTarget");
                }
                if (moduleNbt.contains("modularRouterMultiTarget", Tag.TAG_LIST)) {
                    var targetsNbt = Util.make(new ListTag(), (listTag) ->
                        moduleNbt.getList("modularRouterMultiTarget", Tag.TAG_COMPOUND)
                            .stream()
                            .map(CompoundTag.class::cast)
                            .map(offsetTargetNbt -> targetFromOffsetTarget(router, level, offsetTargetNbt))
                            .forEach(listTag::add));
                    child(child(moduleNbt, "tag"), "modularrouters").put("MultiTarget", targetsNbt);
                    moduleNbt.remove("modularRouterMultiTarget");
                }
                var item = ItemStack.of(moduleNbt);
                installs.add(new Install((ItemStackHandler) router.getModules(), i, item));
            }
            for (var i = 0; i < UPGRADE_SLOT_COUNT; i++) {
                var key = "upgrade" + i;
                var item = ItemStack.of(payload.getCompound(key));
                installs.add(new Install((ItemStackHandler) router.getUpgrades(), i, item));
            }
            for (var i = 0; i < BUFFER_SLOT_COUNT; i++) {
                var key = "buffer" + i;
                var item = ItemStack.of(payload.getCompound(key));
                installs.add(new Install((ItemStackHandler) router.getBuffer(), i, item));
            }
            return installs;
        }

        private static CompoundTag targetFromOffsetTarget(ModularRouterBlockEntity router, Level level, CompoundTag targetNbt) {
            var face = Direction.from3DDataValue(targetNbt.getByte("face"));
            var offset = NbtUtils.readBlockPos(targetNbt.getCompound("pos"));
            var pos = router.getBlockPos().offset(offset);
            var target = new ModuleTarget(MiscUtil.makeGlobalPos(level, pos), face, BlockUtil.getBlockName(level, pos));
            return target.toNBT();
        }

        @Override
        public ApplyResult apply(IntegrationContext.Apply context, CompoundTag payload) {
            if (!(context.blockEntity() instanceof ModularRouterBlockEntity router))
                return ApplyResult.REJECTED_UNCHANGED;
            var reconfigure = context.purpose() == PlacementPurpose.RECONFIGURE;
            // check same items for reconfigure
            if (reconfigure && !sameItems(captureRouter(null, router), payload)) {
                return ApplyResult.REJECTED_UNCHANGED;
            }

            var installs = installs(router, payload);
            if (!reconfigure) {
                for (var install : installs) {
                    if (!install.handler.insertItem(install.slot, install.stack, true).isEmpty()) {
                        return ApplyResult.REJECTED_UNCHANGED;
                    }
                }
            }
            for (var install : installs) {
                if (reconfigure) {
                    install.handler.setStackInSlot(install.slot, install.stack);
                } else {
                    install.handler.insertItem(install.slot, install.stack, false);
                }
            }
            return ApplyResult.APPLIED;
        }
    }

    private static boolean sameItems(CompoundTag a, CompoundTag b) {
        return false;
    }

    private static ItemStack stack(CompoundTag holder, String key) {
        return holder.contains(key, Tag.TAG_COMPOUND) ? ItemStack.of(holder.getCompound(key)) : ItemStack.EMPTY;
    }

    private static CompoundTag child(CompoundTag parent, String key) {
        if (!parent.contains(key, Tag.TAG_COMPOUND)) {
            parent.put(key, new CompoundTag());
        }
        return parent.getCompound(key);
    }

    @SuppressWarnings("unchecked")
    private static <T extends Tag> T getOrCreateTag(CompoundTag parent, String key, Supplier<T> create) {
        if (parent.contains(key)) return (T) parent.get(key);
        return (T) parent.put(key, create.get());
    }

    private static void addToAugmentsInventory(CompoundTag itemStackNbt, int slot, ItemStack toAdd) {
        var itemStackTagNbt = getOrCreateTag(itemStackNbt, "tag", CompoundTag::new);
        var modularRoutersNbt = getOrCreateTag(itemStackTagNbt, "modularrouters", CompoundTag::new);
        var augmentsNbt = getOrCreateTag(modularRoutersNbt, "Augments", () -> {
            var tag = new CompoundTag();
            tag.putInt("Size", 4);
            tag.put("Items", new ListTag());
            return tag;
        });
        var augmentsListNbt = augmentsNbt.getList("Items", Tag.TAG_COMPOUND);
        var itemNbt = toAdd.serializeNBT();
        itemNbt.putInt("Slot", slot);
        augmentsListNbt.add(itemNbt);
    }
}
