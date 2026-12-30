package newearth.preview;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.registry.ForgeRegistries;

/** One row per item. The zone columns are independent engineering costs, not a template block count. */
final class StationBill {
    static final int ZONES = 8, ALL = -1;
    static final String[] ZONE = new String[ZONES];
    static final List<Line> LINES = new ArrayList<>();
    static final int[] TOTAL = new int[ZONES + 1];
    static final int[] BY_GRADE = new int[3];

    static final class Line {
        final String name, key;
        final ResourceLocation id;
        final int meta, grade, tier, offset;
        final Item item;
        final int[] need = new int[ZONES];
        final boolean battery;

        Line(String[] data) {
            if (data.length != ZONES + 5) throw new IllegalArgumentException(Arrays.toString(data));
            name = data[0];
            id = new ResourceLocation(data[1]);
            meta = Integer.parseInt(data[2]);
            grade = Integer.parseInt(data[3]);
            tier = Integer.parseInt(data[4]);
            offset = LINES.size() * ZONES;
            item = ForgeRegistries.ITEMS.getValue(id);
            key = id + "@" + meta;
            battery = data[1].equals("galaxyspace:ultimate_battery");
            if (item == null || item == Items.AIR || !id.equals(item.getRegistryName()))
                throw new IllegalStateException("Unregistered construction item " + key);
            int total = 0;
            for (int z = 0; z < ZONES; z++) {
                need[z] = Integer.parseInt(data[5 + z]);
                if (need[z] < 0 || need[z] > 32767) throw new IllegalArgumentException(key);
                TOTAL[z] += need[z];
                total += need[z];
            }
            if (total == 0 || tier < 0 || tier > 5) throw new IllegalArgumentException(key);
            TOTAL[ZONES] += total;
            BY_GRADE[grade - 1] += total;
        }

        boolean matches(ItemStack stack) {
            if (stack.isEmpty() || stack.getItem() != item) return false;
            // GC uses damage for battery charge. A crafted, empty GS battery can be
            // damage 0 before its first update or 100 afterwards. Never eat stored power.
            NBTTagCompound tag = stack.getTagCompound();
            if (battery) {
                if (stack.getItemDamage() != 0 && stack.getItemDamage() != meta) return false;
                return tag == null || tag.isEmpty() || tag.getSize() == 1 && tag.hasKey("electricity", 99)
                        && tag.getFloat("electricity") == 0;
            }
            // Keep named, filled or otherwise customized machines in the player's inventory.
            if (tag != null && !tag.isEmpty()) return false;
            int damage = stack.getItemDamage();
            if (id.getPath().equals("wool")) return damage >= 0 && damage < 16;
            if (id.getPath().equals("decoblocks")) return damage == meta || damage == meta + 4;
            return damage == meta;
        }

        ItemStack icon() { return new ItemStack(item, 1, meta); }

        int required(int zone) {
            if (zone >= 0) return need[zone];
            int n = 0;
            for (int k : need) n += k;
            return n;
        }

        int delivered(int[] amounts, int zone) {
            if (zone >= 0) return amounts[offset + zone];
            int n = 0;
            for (int z = 0; z < ZONES; z++) n += amounts[offset + z];
            return n;
        }
    }

    static {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                StationBill.class.getResourceAsStream(StationLampPlugin.SURVIVAL ? "/META-INF/newearth-station.tsv" : "/materials.tsv"), StandardCharsets.UTF_8))) {
            System.arraycopy(in.readLine().split("\t"), 5, ZONE, 0, ZONES);
            Set<String> keys = new HashSet<>();
            String row;
            while ((row = in.readLine()) != null) {
                Line line = new Line(row.split("\t"));
                if (!keys.add(line.key)) throw new IllegalArgumentException("Duplicate " + line.key);
                LINES.add(line);
            }
            if (LINES.isEmpty()) throw new IllegalArgumentException("Empty station manifest");
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read station manifest", e);
        }
    }

    final int[] amounts = new int[LINES.size() * ZONES];
    // Keep surplus from an older manifest on disk, outside the current progress gauge.
    private final int[] surplus = new int[LINES.size()];

    // Simulation and mutation take exactly the same path. Never use a value sent by the client.
    int accept(ItemStack stack, int zone, boolean simulate) {
        if (zone < ALL || zone >= ZONES || stack.isEmpty()) return 0;
        for (Line line : LINES) {
            if (!line.matches(stack)) continue;
            int left = stack.getCount();
            for (int z = 0; z < ZONES && left > 0; z++) {
                if (zone != ALL && z != zone) continue;
                int index = line.offset + z;
                int n = Math.min(left, line.need[z] - amounts[index]);
                if (!simulate) amounts[index] += n;
                left -= n;
            }
            return stack.getCount() - left;
        }
        return 0;
    }

    int delivered(int zone) {
        int n = 0;
        for (Line line : LINES) n += line.delivered(amounts, zone);
        return n;
    }
    boolean complete() { return delivered(ALL) == TOTAL[ZONES]; }

    // The core and trusses need their fill and bearing plates, not the later propulsion
    // machines. Material can arrive in any order. This condition gates visuals only.
    boolean trusses() {
        for (Line line : LINES)
            if (line.need[0] > 0 && line.tier <= 3 && line.grade < 3
                    && line.delivered(amounts, 0) < line.need[0]) return false;
        return true;
    }

    // On disk key by registry id, metadata and zone, not by spreadsheet row number.
    NBTTagCompound save() {
        NBTTagCompound root = new NBTTagCompound();
        for (Line line : LINES) {
            NBTTagCompound counts = new NBTTagCompound();
            int spare = surplus[line.offset / ZONES];
            if (spare > 0) counts.setInteger("Surplus", spare);
            for (int z = 0; z < ZONES; z++) {
                int n = amounts[line.offset + z];
                if (n > 0) counts.setInteger(ZONE[z], n);
            }
            if (!counts.isEmpty()) root.setTag(line.key, counts);
        }
        return root;
    }

    /** A station already paid for owes nothing when a later manifest asks for more. */
    void settle() {
        for (Line line : LINES) System.arraycopy(line.need, 0, amounts, line.offset, ZONES);
    }

    void load(NBTTagCompound root) {
        for (Line line : LINES) {
            NBTTagCompound counts = root.getCompoundTag(line.key);
            int spare = Math.max(0, counts.getInteger("Surplus"));
            for (int z = 0; z < ZONES; z++) {
                int paid = Math.max(0, counts.getInteger(ZONE[z]));
                amounts[line.offset + z] = Math.min(line.need[z], paid);
                spare += paid - amounts[line.offset + z];
            }
            // Preserve the original zone first, then credit only matching items elsewhere.
            for (int z = 0; z < ZONES && spare > 0; z++) {
                int credit = Math.min(spare, line.need[z] - amounts[line.offset + z]);
                amounts[line.offset + z] += credit;
                spare -= credit;
            }
            surplus[line.offset / ZONES] = spare;
        }
    }
}
