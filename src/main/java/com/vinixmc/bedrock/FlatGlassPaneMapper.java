package com.vinixmc.bedrock;

import com.github.retrooper.packetevents.protocol.component.ComponentType;
import com.github.retrooper.packetevents.protocol.component.ComponentTypes;
import com.github.retrooper.packetevents.protocol.component.PatchableComponentMap;
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemCustomModelData;
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemModel;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.resources.ResourceLocation;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Rewrites vanilla glass panes and all 16 stained glass panes on outbound inventory/GUI
 * packets for Bedrock players so Geyser renders them as flat 2D Java-style icons.
 *
 * - Inside top chest/container GUI slots (windowId > 0 && slot < topContainerSlots), swaps
 *   the wire item to pure-2D minecraft:popped_chorus_fruit + custom_model_data 97501..97517
 *   (preserving all custom names, lore, glint, and tooltips) so Bedrock never falls back to a
 *   3D block_placer icon.
 * - Inside player inventory/hotbar/cursor (and bottom player slots while a container is open),
 *   keeps the real glass pane type and tags custom_model_data 97501..97517 so players can
 *   still move and place normal 3D glass panes in the world.
 * - On inbound Creative packets, strips synthetic 97501..97517 CMD and reverts any
 *   popped_chorus_fruit GUI proxy back into its real vanilla glass pane type.
 */
public final class FlatGlassPaneMapper {

    private static final int CMD_BASE = 97501;
    private static final int CMD_MAX = 97517;

    private static final String[] PANE_KEYS = {
            "glass_pane",
            "white_stained_glass_pane",
            "orange_stained_glass_pane",
            "magenta_stained_glass_pane",
            "light_blue_stained_glass_pane",
            "yellow_stained_glass_pane",
            "lime_stained_glass_pane",
            "pink_stained_glass_pane",
            "gray_stained_glass_pane",
            "light_gray_stained_glass_pane",
            "cyan_stained_glass_pane",
            "purple_stained_glass_pane",
            "blue_stained_glass_pane",
            "brown_stained_glass_pane",
            "green_stained_glass_pane",
            "red_stained_glass_pane",
            "black_stained_glass_pane"
    };

    private static final ItemType[] PANE_TYPES = {
            ItemTypes.GLASS_PANE,
            ItemTypes.WHITE_STAINED_GLASS_PANE,
            ItemTypes.ORANGE_STAINED_GLASS_PANE,
            ItemTypes.MAGENTA_STAINED_GLASS_PANE,
            ItemTypes.LIGHT_BLUE_STAINED_GLASS_PANE,
            ItemTypes.YELLOW_STAINED_GLASS_PANE,
            ItemTypes.LIME_STAINED_GLASS_PANE,
            ItemTypes.PINK_STAINED_GLASS_PANE,
            ItemTypes.GRAY_STAINED_GLASS_PANE,
            ItemTypes.LIGHT_GRAY_STAINED_GLASS_PANE,
            ItemTypes.CYAN_STAINED_GLASS_PANE,
            ItemTypes.PURPLE_STAINED_GLASS_PANE,
            ItemTypes.BLUE_STAINED_GLASS_PANE,
            ItemTypes.BROWN_STAINED_GLASS_PANE,
            ItemTypes.GREEN_STAINED_GLASS_PANE,
            ItemTypes.RED_STAINED_GLASS_PANE,
            ItemTypes.BLACK_STAINED_GLASS_PANE
    };

    private static final Map<String, ItemCustomModelData> CMD_BY_KEY = new HashMap<>(32);

    static {
        for (int i = 0; i < PANE_KEYS.length; i++) {
            float cmd = (float) (CMD_BASE + i);
            CMD_BY_KEY.put(PANE_KEYS[i], new ItemCustomModelData(List.of(cmd), List.of(), List.of(), List.of()));
        }
    }

    private FlatGlassPaneMapper() {
    }

    public static int getMappedCount() {
        return CMD_BY_KEY.size();
    }

    public static ItemCustomModelData getFlatCmd(ItemType itemType) {
        if (itemType == null) {
            return null;
        }
        ResourceLocation name = itemType.getName();
        if (name == null || !"minecraft".equals(name.getNamespace())) {
            return null;
        }
        String key = name.getKey();
        if (key == null || !key.endsWith("glass_pane")) {
            return null;
        }
        return CMD_BY_KEY.get(key);
    }

    /**
     * For top Chest / Container GUI slots (windowId > 0 && slot < topContainerSlots):
     * returns a pure 2D minecraft:popped_chorus_fruit wire copy carrying the matching flat
     * glass pane custom_model_data (97501..97517) and all original display/tooltip/glint
     * patches, or null if this stack is not an eligible glass pane.
     */
    @SuppressWarnings("deprecation")
    public static ItemStack rewriteForGuiIfEligible(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        ItemCustomModelData flatCmd = getFlatCmd(stack.getType());
        if (flatCmd == null || hasRealCustomModel(stack)) {
            return null;
        }
        ItemStack guiStack = ItemStack.builder()
                .type(ItemTypes.POPPED_CHORUS_FRUIT)
                .amount(stack.getAmount())
                .version(stack.getVersion())
                .registryHolder(stack.getRegistryHolder())
                .build();
        PatchableComponentMap origComponents = stack.getComponents();
        if (origComponents != null) {
            Map<ComponentType<?>, Optional<?>> origPatches = origComponents.getPatches();
            if (origPatches != null && !origPatches.isEmpty()) {
                PatchableComponentMap targetComponents = guiStack.getComponents();
                for (Map.Entry<ComponentType<?>, Optional<?>> entry : origPatches.entrySet()) {
                    ComponentType<?> type = entry.getKey();
                    if (type == ComponentTypes.ITEM_MODEL
                            || type == ComponentTypes.CUSTOM_MODEL_DATA
                            || type == ComponentTypes.CUSTOM_MODEL_DATA_LISTS
                            || type == ComponentTypes.BLOCK_STATE) {
                        continue;
                    }
                    copyPatch(targetComponents, type, entry.getValue());
                }
            }
        }
        guiStack.setComponent(ComponentTypes.CUSTOM_MODEL_DATA_LISTS, flatCmd);
        return guiStack;
    }

    @SuppressWarnings("unchecked")
    private static <T> void copyPatch(PatchableComponentMap target, ComponentType<T> type, Optional<?> value) {
        target.set(type, (Optional<T>) value);
    }

    /**
     * For player inventory / hotbar / cursor (and bottom player slots in open containers):
     * tags custom_model_data 97501..97517 in place without changing the block item type so
     * players can still place normal 3D glass panes in the world.
     */
    public static boolean applyFlatModelIfEligible(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        ItemCustomModelData flatCmd = getFlatCmd(stack.getType());
        if (flatCmd == null || hasRealCustomModel(stack)) {
            return false;
        }
        stack.setComponent(ComponentTypes.CUSTOM_MODEL_DATA_LISTS, flatCmd);
        return true;
    }

    /**
     * Strips our synthetic 97501..97517 custom_model_data patch on inbound Creative packets
     * and reverts any popped_chorus_fruit GUI proxy back to the real vanilla glass pane type.
     *
     * @return the cleaned/reverted ItemStack if modified, or null if untouched.
     */
    public static ItemStack cleanCreativeInboundIfPresent(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        PatchableComponentMap components = stack.getComponents();
        if (components == null) {
            return null;
        }
        Map<ComponentType<?>, Optional<?>> patches = components.getPatches();
        if (patches == null || patches.isEmpty()) {
            return null;
        }
        Optional<?> patched = patches.get(ComponentTypes.CUSTOM_MODEL_DATA_LISTS);
        if (patched == null || patched.isEmpty() || !(patched.get() instanceof ItemCustomModelData cmd)) {
            return null;
        }
        List<Float> floats = cmd.getFloats();
        if (floats == null || floats.size() != 1) {
            return null;
        }
        if ((cmd.getStrings() != null && !cmd.getStrings().isEmpty())
                || (cmd.getFlags() != null && !cmd.getFlags().isEmpty())
                || (cmd.getColors() != null && !cmd.getColors().isEmpty())) {
            return null;
        }
        Float boxed = floats.get(0);
        if (boxed == null) {
            return null;
        }
        float v = boxed;
        if (v < CMD_BASE || v > CMD_MAX || v != Math.floor(v)) {
            return null;
        }

        // If a Creative client somehow sent back our popped_chorus_fruit GUI proxy, restore the real glass pane
        if (stack.getType() == ItemTypes.POPPED_CHORUS_FRUIT) {
            int idx = ((int) v) - CMD_BASE;
            if (idx >= 0 && idx < PANE_TYPES.length) {
                ItemStack restored = ItemStack.builder()
                        .type(PANE_TYPES[idx])
                        .amount(stack.getAmount())
                        .version(stack.getVersion())
                        .registryHolder(stack.getRegistryHolder())
                        .build();
                PatchableComponentMap targetComponents = restored.getComponents();
                for (Map.Entry<ComponentType<?>, Optional<?>> entry : patches.entrySet()) {
                    if (entry.getKey() == ComponentTypes.CUSTOM_MODEL_DATA_LISTS) {
                        continue;
                    }
                    copyPatch(targetComponents, entry.getKey(), entry.getValue());
                }
                return restored;
            }
        }

        Object baseVal = components.getBase() != null ? components.getBase().get(ComponentTypes.CUSTOM_MODEL_DATA_LISTS) : null;
        ItemCustomModelData baseCmd = baseVal instanceof ItemCustomModelData bc ? bc : null;
        if (baseCmd == null) {
            components.unset(ComponentTypes.CUSTOM_MODEL_DATA_LISTS);
        } else {
            components.set(ComponentTypes.CUSTOM_MODEL_DATA_LISTS, Optional.of(baseCmd));
        }
        return stack;
    }

    @SuppressWarnings("deprecation")
    private static boolean hasRealCustomModel(ItemStack stack) {
        PatchableComponentMap components = stack.getComponents();
        if (components == null) {
            return false;
        }
        Map<ComponentType<?>, Optional<?>> patches = components.getPatches();
        if (patches == null || patches.isEmpty()) {
            return false;
        }
        ResourceLocation itemName = stack.getType() != null ? stack.getType().getName() : null;

        Optional<?> patchedModel = patches.get(ComponentTypes.ITEM_MODEL);
        if (patchedModel != null && patchedModel.isPresent() && patchedModel.get() instanceof ItemModel model) {
            ResourceLocation loc = model.getModelLocation();
            if (loc != null && !loc.equals(itemName)) {
                return true;
            }
        }

        Optional<?> patchedCmd = patches.get(ComponentTypes.CUSTOM_MODEL_DATA);
        if (patchedCmd != null && patchedCmd.isPresent() && patchedCmd.get() instanceof Integer i && i != 0) {
            return true;
        }

        Optional<?> patchedCmdLists = patches.get(ComponentTypes.CUSTOM_MODEL_DATA_LISTS);
        if (patchedCmdLists != null && patchedCmdLists.isPresent() && patchedCmdLists.get() instanceof ItemCustomModelData cmd) {
            if (cmd.getStrings() != null && !cmd.getStrings().isEmpty()) {
                return true;
            }
            if (cmd.getFlags() != null && !cmd.getFlags().isEmpty()) {
                return true;
            }
            if (cmd.getColors() != null && !cmd.getColors().isEmpty()) {
                return true;
            }
            if (cmd.getFloats() != null) {
                for (Float f : cmd.getFloats()) {
                    if (f != null && f != 0.0f) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
