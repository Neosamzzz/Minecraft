package newearth.storage;

import java.util.*;
import java.util.function.Consumer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.oredict.OreDictionary;

/** Server-thread transaction. Drawer withdrawals are reversible; target/player slots change only after allocation. */
public final class DrawerTransfer {
    public static int manualStackAmount(int requested, int stored) {
        return stored > 1 && requested >= stored ? stored - 1 : requested;
    }

    public static final class Request {
        public final int slot;
        public final List<ItemStack> alternatives;
        public Request(int slot, List<ItemStack> alternatives) { this.slot = slot; this.alternatives = alternatives; }
    }
    public static final class Source {
        final IItemHandler handler; final int slot, reserve, unit;
        net.minecraft.tileentity.TileEntity origin;
        int drawerIndex=-1;
        boolean used;
        public Source(IItemHandler handler, int slot) { this(handler,slot,1,0); }
        private Source(IItemHandler handler,int slot,int reserve,int unit) { this.handler=handler;this.slot=slot;this.reserve=reserve;this.unit=unit; }
        private ItemStack peek(int amount) {
            int stored=handler.extractItem(slot,Integer.MAX_VALUE,true).getCount();
            int available=Math.max(0,stored-reserve);
            return available==0?ItemStack.EMPTY:handler.extractItem(slot,Math.min(amount,available),true);
        }
        /** The item kept in a snapshot, whatever is left of it. Null when only the real handler can tell. */
        private ItemStack kind() {
            return handler instanceof SnapshotHandler?((SnapshotHandler)handler).prototypes[slot]:null;
        }
    }
    static List<Source> automationSources(IItemHandler handler, int first, int[] rates) {
        int maxRate = 0;
        for (int rate : rates) maxRate = Math.max(maxRate, rate);
        List<Source> sources = new ArrayList<>();
        for (int i = 0; i < rates.length; i++) {
            // The handler has already deducted the reserve. Keep the unit ratios for shared stock.
            int unit = maxRate > 1 && rates[i] > 0 ? maxRate / rates[i] : 0;
            sources.add(new Source(handler, first + i, 0, unit));
        }
        return sources;
    }
    static final class Withdrawal {
        final Source source; final ItemStack stack;final int target;
        Withdrawal(Source source, ItemStack stack,int target) { this.source = source; this.stack = stack;this.target=target; }
    }
    private static boolean exact(ItemStack a, ItemStack b) {
        return !a.isEmpty() && !b.isEmpty() && ItemStack.areItemsEqual(a,b) && ItemStack.areItemStackTagsEqual(a,b);
    }
    static boolean matches(ItemStack wanted, ItemStack stack) {
        return !stack.isEmpty() && OreDictionary.itemMatches(wanted, stack, false)
                && (!wanted.hasTagCompound() || ItemStack.areItemStackTagsEqual(wanted, stack));
    }
    private static ItemStack[] copy(ItemStack[] values) {
        ItemStack[] result = new ItemStack[values.length];
        for (int i=0;i<values.length;i++) result[i]=values[i].copy(); return result;
    }
    private static boolean put(ItemStack[] inventory, ItemStack value) {
        ItemStack stack = value.copy();
        for (int phase=0;phase<2;phase++) for (int i=0;i<inventory.length && !stack.isEmpty();i++) {
            ItemStack old=inventory[i];
            if (phase==0 ? !exact(old,stack) : !old.isEmpty()) continue;
            int amount=Math.min(stack.getCount(),Math.min(64,stack.getMaxStackSize())-(old.isEmpty()?0:old.getCount()));
            if (amount<=0) continue;
            if (old.isEmpty()) { inventory[i]=stack.copy(); inventory[i].setCount(amount); }
            else old.grow(amount);
            stack.shrink(amount);
        }
        return stack.isEmpty();
    }
    public static String transfer(Container container, List<Request> requests, ItemStack[] inventory,
            List<Source> sources, Consumer<ItemStack> recovery) {
        return transfer(container,requests,inventory,sources,recovery,true,null);
    }
    /** Shift transfers the largest complete batch that fits, then commits one ordinary transaction. */
    public static String transferMaximum(Container container,List<Request> requests,ItemStack[] inventory,
            List<Source> sources,Consumer<ItemStack> recovery) {
        int batches=maximumBatches(container,requests,inventory,sources);
        if(batches==0)return "普通材料不足（抽屉保留最后一个），或输入槽不接受该材料";
        return transfer(container,scaled(requests,batches),inventory,sources,recovery);
    }
    static int maximumBatches(Container container,List<Request> requests,ItemStack[] inventory,List<Source> sources) {
        // Filtering oversized alternatives can change which existing input is returned to the backpack.
        // Feasibility is therefore not necessarily monotonic, so a binary search can miss a valid maximum.
        Stock stock=new Stock(sources);
        for(int batches=64;batches>=1;batches--) {
            List<Request> batch=scaled(requests,batches);
            if(batch!=null && preview(container,batch,inventory,stock,null)==null)return batches;
        }
        return 0;
    }
    private static List<Request> scaled(List<Request> requests,int batches) {
        List<Request> result=new ArrayList<>();
        for(Request request:requests) {
            List<ItemStack> choices=new ArrayList<>();
            for(ItemStack alternative:request.alternatives) {
                long count=(long)alternative.getCount()*batches;
                if(count<1 || count>64)continue;
                ItemStack stack=alternative.copy();stack.setCount((int)count);choices.add(stack);
            }
            if(!request.alternatives.isEmpty()&&choices.isEmpty())return null;
            result.add(new Request(request.slot,choices));
        }
        return result;
    }
    /** All allocation and rollback run on snapshots; previews never extract from real drawers or write slots. */
    public static String preview(Container container,List<Request> requests,ItemStack[] inventory,List<Source> sources) {
        return preview(container,requests,inventory,new Stock(sources),null);
    }
    static String preview(Container container,List<Request> requests,ItemStack[] inventory,List<Source> sources,Collection<Integer> missing) {
        return preview(container,requests,inventory,new Stock(sources),missing);
    }
    static String preview(Container container,List<Request> requests,ItemStack[] inventory,Stock stock,Collection<Integer> missing) {
        return transfer(container,requests,inventory,stock.sources(),stack->{throw new IllegalStateException("Snapshot rollback failed");},false,missing);
    }
    /** What the drawers held at one moment. Every preview draws on its own copy, so one reading serves them all. */
    static final class Stock {
        private final List<Source> read=new ArrayList<>();
        Stock(List<Source> sources) {
            Map<IItemHandler,SnapshotHandler> snapshots=new IdentityHashMap<>();
            for(Source source:sources) {
                SnapshotHandler handler=snapshots.get(source.handler);
                if(handler==null){handler=new SnapshotHandler(source.handler);snapshots.put(source.handler,handler);}
                handler.capture(source);
                read.add(new Source(handler,source.slot,source.reserve,source.unit));
            }
        }
        private List<Source> sources() {
            Map<IItemHandler,SnapshotHandler> copies=new IdentityHashMap<>();List<Source> result=new ArrayList<>(read.size());
            for(Source source:read) {
                SnapshotHandler handler=copies.get(source.handler);
                if(handler==null){handler=new SnapshotHandler((SnapshotHandler)source.handler);copies.put(source.handler,handler);}
                result.add(new Source(handler,source.slot,source.reserve,source.unit));
            }
            return result;
        }
    }
    private static final class SnapshotHandler implements IItemHandler {
        final ItemStack[] prototypes;final long[] counts;final int[] units;long shared;boolean fractional;
        SnapshotHandler(IItemHandler original) {
            prototypes=new ItemStack[original.getSlots()];Arrays.fill(prototypes,ItemStack.EMPTY);
            counts=new long[prototypes.length];units=new int[prototypes.length];
        }
        SnapshotHandler(SnapshotHandler read) {
            prototypes=read.prototypes;units=read.units;counts=read.counts.clone();shared=read.shared;fractional=read.fractional;
        }
        void capture(Source source) {
            ItemStack stack = source.handler.extractItem(source.slot, Integer.MAX_VALUE, true).copy();
            prototypes[source.slot] = stack;
            counts[source.slot] = stack.getCount();
            units[source.slot] = source.unit;
            if (source.unit > 0) {
                fractional = true;
                shared = Math.max(shared, counts[source.slot] * source.unit);
            }
        }
        public int getSlots(){return prototypes.length;}
        public int getSlotLimit(int slot){return Integer.MAX_VALUE;}
        public ItemStack getStackInSlot(int slot) {
            long count=fractional&&units[slot]>0?shared/units[slot]:counts[slot];
            if(count<=0)return ItemStack.EMPTY;
            ItemStack stack=prototypes[slot].copy();stack.setCount((int)Math.min(Integer.MAX_VALUE,count));return stack;
        }
        public ItemStack extractItem(int slot,int amount,boolean simulate) {
            ItemStack stack=getStackInSlot(slot);if(stack.isEmpty()||amount<=0)return ItemStack.EMPTY;
            stack.setCount(Math.min(stack.getCount(),amount));
            if(!simulate){if(fractional&&units[slot]>0)shared-=(long)stack.getCount()*units[slot];else counts[slot]-=stack.getCount();}
            return stack;
        }
        public ItemStack insertItem(int slot,ItemStack stack,boolean simulate) {
            if(!exact(prototypes[slot],stack))return stack;
            if(!simulate){if(fractional&&units[slot]>0)shared+=(long)stack.getCount()*units[slot];else counts[slot]+=stack.getCount();}
            return ItemStack.EMPTY;
        }
    }
    private static String transfer(Container container,List<Request> requests,ItemStack[] inventory,
            List<Source> sources,Consumer<ItemStack> recovery,boolean apply,Collection<Integer> missing) {
        ItemStack[] originalPlayer=copy(inventory), working=copy(inventory);
        Map<Integer,ItemStack> original=new LinkedHashMap<>(), targets=new LinkedHashMap<>();
        List<Withdrawal> withdrawals=new ArrayList<>();
        boolean committing=false;
        try {
            for (Request request:requests) {
                if (request.slot<0 || request.slot>=container.inventorySlots.size() || original.containsKey(request.slot))
                    return "无效的输入槽位";
                Slot slot=container.getSlot(request.slot); ItemStack old=slot.getStack();
                if (TransferProfiles.special(old)) return "特殊输入请手动放置";
                for (ItemStack wanted:request.alternatives)
                    if (wanted.isEmpty() || wanted.getCount()<1 || wanted.getCount()>64 || TransferProfiles.special(wanted))
                        return "特殊输入请手动放置";
                original.put(request.slot,old.copy());
                boolean keep=false;
                for (ItemStack wanted:request.alternatives) if (matches(wanted,old)) { keep=true;break; }
                if (!old.isEmpty() && !keep && !put(working,old)) return "背包没有空间收回原料，请先清理合成格";
                targets.put(request.slot,keep?old.copy():ItemStack.EMPTY);
            }
            // Constrained slots go first; DFS handles overlapping alternatives (e.g. any planks plus oak only).
            List<Request> order=new ArrayList<>(requests);
            order.sort(Comparator.comparingInt(r -> r.alternatives.size()));
            int[] budget={512};
            if (!allocate(container,order,0,working,targets,sources,withdrawals,recovery,budget)) {
                rollback(withdrawals,0,recovery);
                // Allocate each satisfiable input on the same snapshot so repeated ingredients and
                // compacting aliases cannot count the same stock twice. Keep checking after a gap.
                if(missing!=null && budget[0]>=0) {
                    for(Request request:order) {
                        if(!request.alternatives.isEmpty() && !allocate(container,Collections.singletonList(request),
                                0,working,targets,sources,withdrawals,recovery,new int[]{1})) {
                            missing.add(request.slot);
                        }
                    }
                }
                return "普通材料不足（抽屉保留最后一个），或输入槽不接受该材料";
            }
            if(apply) {
                DrawerReturns.begin(container);committing=true;
                for (int i=0;i<inventory.length;i++) inventory[i]=working[i].copy();
                for (Map.Entry<Integer,ItemStack> entry:targets.entrySet()) container.getSlot(entry.getKey()).putStack(entry.getValue());
                DrawerReturns.committed(container,withdrawals);
                for (Withdrawal withdrawal : withdrawals) withdrawal.source.used = true;
            }
            return null;
        } catch (RuntimeException error) {
            for (int i=0;i<inventory.length;i++) inventory[i]=originalPlayer[i].copy();
            if(apply)for (Map.Entry<Integer,ItemStack> entry:original.entrySet()) container.getSlot(entry.getKey()).putStack(entry.getValue());
            rollback(withdrawals,0,recovery);
            throw error;
        } finally {
            if(committing)DrawerReturns.end(container);
        }
    }
    /** How many of this stack fill the input, or -1 if it does not belong there. */
    private static int required(Request request,ItemStack stack) {
        for (ItemStack wanted:request.alternatives) if (matches(wanted,stack)) return wanted.getCount();
        return -1;
    }
    private static boolean allocate(Container container,List<Request> order,int index,ItemStack[] inventory,
            Map<Integer,ItemStack> targets,List<Source> sources,List<Withdrawal> withdrawals,Consumer<ItemStack> recovery,int[] budget) {
        if (index==order.size()) return true;
        if (--budget[0]<0) return false;
        Request request=order.get(index); Slot slot=container.getSlot(request.slot);
        ItemStack old=targets.get(request.slot);
        if (request.alternatives.isEmpty()) return allocate(container,order,index+1,inventory,targets,sources,withdrawals,recovery,budget);
        // Only stacks this input can use are copied and compared. A large network holds mostly others.
        List<ItemStack> candidates=new ArrayList<>();
        if (required(request,old)>=0) candidates.add(old.copy());
        for (ItemStack stack:inventory) if (required(request,stack)>=0) candidates.add(stack.copy());
        for (Source source:sources) {
            ItemStack kind=source.kind();
            if (kind!=null && required(request,kind)<0) continue;
            ItemStack stack=source.handler.getStackInSlot(source.slot);
            if (required(request,stack)>=0) candidates.add(stack.copy());
        }
        List<ItemStack> tried=new ArrayList<>();
        for (ItemStack candidate:candidates) {
            if (TransferProfiles.special(candidate) || !slot.isItemValid(candidate)) continue;
            boolean duplicate=false; for (ItemStack previous:tried) duplicate |= exact(previous,candidate);
            if (duplicate) continue; tried.add(candidate.copy());
            if (!old.isEmpty() && !exact(old,candidate)) continue;
            int required=required(request,candidate);
            if (required>Math.min(slot.getItemStackLimit(candidate),candidate.getMaxStackSize())) continue;
            int remaining=Math.max(0,required-(old.isEmpty()?0:old.getCount()));
            ItemStack[] saved=copy(inventory); int mark=withdrawals.size();
            for (ItemStack stack:inventory) if (exact(stack,candidate) && remaining>0) {
                int count=Math.min(remaining,stack.getCount()); stack.shrink(count); remaining-=count;
            }
            for (Source source:sources) if (remaining>0) {
                ItemStack kind=source.kind();
                if (kind!=null && !exact(kind,candidate)) continue;
                ItemStack peek=source.peek(remaining);
                if (!exact(peek,candidate)) continue;
                ItemStack taken=source.handler.extractItem(source.slot,Math.min(remaining,peek.getCount()),false);
                if (taken.isEmpty()) continue;
                withdrawals.add(new Withdrawal(source,taken.copy(),request.slot));
                if (!exact(taken,candidate) || taken.getCount()>remaining) { remaining=-1;break; }
                remaining-=taken.getCount();
            }
            if (remaining==0) {
                ItemStack value=candidate.copy(); value.setCount(Math.max(required,old.isEmpty()?0:old.getCount()));
                targets.put(request.slot,value);
                if (allocate(container,order,index+1,inventory,targets,sources,withdrawals,recovery,budget)) return true;
            }
            rollback(withdrawals,mark,recovery);
            System.arraycopy(saved,0,inventory,0,inventory.length); targets.put(request.slot,old);
        }
        return false;
    }
    private static void rollback(List<Withdrawal> withdrawals,int mark,Consumer<ItemStack> recovery) {
        boolean failed=false;
        for (int i=withdrawals.size()-1;i>=mark;i--) {
            Withdrawal withdrawal=withdrawals.remove(i);
            ItemStack rest=withdrawal.source.handler.insertItem(withdrawal.source.slot,withdrawal.stack.copy(),false);
            if (!rest.isEmpty()) { recovery.accept(rest); failed=true; }
        }
        if (failed) throw new IllegalStateException("抽屉拒绝返还材料，剩余材料已退还玩家");
    }
}
