package newearth.storage;

import newearth.Manufacturing;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;

/** Face values 0, 1 and 2 are also the on-disk values used by the original pipe experiment. */
public enum PipePort {
    NONE(null, -1), INPUT("pipe_import_bus", -1), OUTPUT("pipe_export_bus", -1),
    STORAGE("part", 220), ANCHOR("part", 120), PIPE(null, -1);

    private static final ResourceLocation AE_PART = new ResourceLocation("appliedenergistics2", "part");
    private static final PipePort[] VALUES = values();
    public final String id;
    private final int metadata;

    PipePort(String id, int metadata) {
        this.id = id;
        this.metadata = metadata;
    }

    static PipePort saved(int value) {
        return value >= 0 && value < PIPE.ordinal() ? VALUES[value] : NONE;
    }

    public static PipePort at(int faces, int index) {
        return VALUES[(faces >>> (3 * index)) & 7];
    }

    int on(int faces, int index) {
        int shift = 3 * index;
        return (faces & ~(7 << shift)) | (ordinal() << shift);
    }

    public static PipePort of(ItemStack stack) {
        if (stack.isEmpty()) return NONE;
        Item item = stack.getItem();
        if (item == Manufacturing.ITEMS.get(INPUT.id)) return INPUT;
        if (item == Manufacturing.ITEMS.get(OUTPUT.id)) return OUTPUT;
        if (AE_PART.equals(item.getRegistryName())) {
            if (stack.getMetadata() == STORAGE.metadata) return STORAGE;
            if (stack.getMetadata() == ANCHOR.metadata) return ANCHOR;
        }
        return NONE;
    }

    ItemStack item() {
        if (id == null) return ItemStack.EMPTY;
        if (metadata < 0) return Manufacturing.own(id);
        return Item.REGISTRY.containsKey(AE_PART) ? new ItemStack(Item.REGISTRY.getObject(AE_PART), 1, metadata)
                : ItemStack.EMPTY;
    }
}
