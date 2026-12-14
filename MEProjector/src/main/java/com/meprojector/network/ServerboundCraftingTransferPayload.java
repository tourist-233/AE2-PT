package com.meprojector.network;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import com.meprojector.MeProjectorMod;
import com.meprojector.menu.ProjectorTerminalMenu;
import com.meprojector.menu.WorkstationMode;

import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record ServerboundCraftingTransferPayload(int containerId, WorkstationMode mode, boolean craftMissing,
        Optional<ResourceLocation> recipeId, Optional<AnvilInputs> anvilInputs) implements CustomPacketPayload {
    public static final Type<ServerboundCraftingTransferPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(MeProjectorMod.MOD_ID, "crafting_transfer"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ServerboundCraftingTransferPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, ServerboundCraftingTransferPayload::containerId,
                    ByteBufCodecs.idMapper(i -> WorkstationMode.values()[i], WorkstationMode::ordinal),
                    ServerboundCraftingTransferPayload::mode,
                    ByteBufCodecs.BOOL, ServerboundCraftingTransferPayload::craftMissing,
                    ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC), ServerboundCraftingTransferPayload::recipeId,
                    ByteBufCodecs.optional(AnvilInputs.STREAM_CODEC), ServerboundCraftingTransferPayload::anvilInputs,
                    ServerboundCraftingTransferPayload::new);

    @Override
    public Type<ServerboundCraftingTransferPayload> type() {
        return TYPE;
    }

    public static void handle(ServerboundCraftingTransferPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player
                    && player.containerMenu instanceof ProjectorTerminalMenu menu
                    && menu.containerId == payload.containerId()) {
                menu.transferCraftingRecipe(payload);
            }
        });
    }

    public record AnvilInputs(ItemHint left, ItemHint right) {
        private static final StreamCodec<RegistryFriendlyByteBuf, AnvilInputs> STREAM_CODEC = StreamCodec.composite(
                ItemHint.STREAM_CODEC, AnvilInputs::left, ItemHint.STREAM_CODEC, AnvilInputs::right, AnvilInputs::new);
    }

    // JEI 的耐久和修理次数只是示例；只传物品和附魔筛选条件，不传可写入槽位的物品栈。
    public record ItemHint(Item item, Optional<Map<Holder<Enchantment>, Integer>> enchantments,
            Optional<Map<Holder<Enchantment>, Integer>> storedEnchantments) {
        private static final int MAX_ENCHANTMENTS = 32;
        private static final StreamCodec<RegistryFriendlyByteBuf, Optional<Map<Holder<Enchantment>, Integer>>> ENCHANTMENTS_CODEC =
                ByteBufCodecs.optional(ByteBufCodecs.map(HashMap::new, Enchantment.STREAM_CODEC,
                        ByteBufCodecs.UNSIGNED_SHORT, MAX_ENCHANTMENTS));
        private static final StreamCodec<RegistryFriendlyByteBuf, ItemHint> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.registry(Registries.ITEM), ItemHint::item,
                ENCHANTMENTS_CODEC, ItemHint::enchantments,
                ENCHANTMENTS_CODEC, ItemHint::storedEnchantments, ItemHint::new);

        public ItemHint {
            enchantments = enchantments.map(Map::copyOf);
            storedEnchantments = storedEnchantments.map(Map::copyOf);
        }

        public static Optional<ItemHint> of(ItemStack stack) {
            if (stack.isEmpty()) return Optional.empty();
            var applied = stack.get(DataComponents.ENCHANTMENTS);
            var stored = stack.get(DataComponents.STORED_ENCHANTMENTS);
            if (!isEncodable(applied) || !isEncodable(stored)) return Optional.empty();
            return Optional.of(new ItemHint(stack.getItem(), toLevels(applied), toLevels(stored)));
        }

        public boolean matches(ItemStack stack) {
            return !stack.isEmpty() && stack.is(item)
                    && matchesLevels(enchantments, stack.get(DataComponents.ENCHANTMENTS))
                    && matchesLevels(storedEnchantments, stack.get(DataComponents.STORED_ENCHANTMENTS));
        }

        private static boolean isEncodable(ItemEnchantments enchantments) {
            return enchantments == null || enchantments.size() <= MAX_ENCHANTMENTS
                    && enchantments.keySet().stream().allMatch(holder -> holder.unwrapKey().isPresent());
        }

        private static Optional<Map<Holder<Enchantment>, Integer>> toLevels(ItemEnchantments enchantments) {
            if (enchantments == null) return Optional.empty();
            var levels = new HashMap<Holder<Enchantment>, Integer>();
            for (var entry : enchantments.entrySet()) levels.put(entry.getKey(), entry.getIntValue());
            return Optional.of(levels);
        }

        private static boolean matchesLevels(Optional<Map<Holder<Enchantment>, Integer>> expected, ItemEnchantments actual) {
            if (expected.isEmpty()) return actual == null;
            if (actual == null || actual.size() != expected.get().size()) return false;
            for (var entry : actual.entrySet()) {
                if (expected.get().getOrDefault(entry.getKey(), -1) != entry.getIntValue()) return false;
            }
            return true;
        }
    }
}
