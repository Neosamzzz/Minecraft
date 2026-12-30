package newearth;

import java.util.*;
import java.io.*;
import java.util.jar.*;
import com.google.gson.*;
import micdoodle8.mods.galacticraft.api.prefab.entity.EntitySpaceshipBase.EnumLaunchPhase;
import micdoodle8.mods.galacticraft.core.client.render.item.ItemModelRocket;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms.TransformType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import newearth.client.DiscoveryModel;
import newearth.client.RocketModel;
import net.minecraft.inventory.InventoryBasic;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

/** Transactional material debits and installed GS/EP bytecode compatibility. */
public final class ManufacturingProbe {
    private static int checks;
    private static void check(boolean value,String message) {if(!value)throw new AssertionError(message);checks++;}
    static void run() throws Exception {
        hopperOutputs();
        checks += OilWoolProbe.run();
        checks += CannedFoodProbe.run();
        checks += EnergyStoreProbe.run();
        checks += newearth.outpost.OutpostProbe.run();
        checks += newearth.scout.ScoutProbe.run();
        checks += FlightPackProbe.run(newearth.scout.ScoutProbe.WORLD);
        checks += SuitEnchantingProbe.run(newearth.scout.ScoutProbe.WORLD);
        stationHandlers();
        fullOutput();
        trapdoor();
        catalogueDisplay();
        try (Reader reader=new InputStreamReader(ManufacturingProbe.class.getResourceAsStream(
                "/assets/newearth/models/item/engine_station.json"), java.nio.charset.StandardCharsets.UTF_8)) {
            net.minecraft.client.renderer.block.model.ModelBlock model=
                    net.minecraft.client.renderer.block.model.ModelBlock.deserialize(reader);
            check(model.getAllTransforms().getTransform(net.minecraft.client.renderer.block.model.ItemCameraTransforms.TransformType.GUI).scale.x>0,
                    "Actual Minecraft parser accepts the engine station inventory model");
            check(model.getAllTransforms().getTransform(net.minecraft.client.renderer.block.model.ItemCameraTransforms.TransformType.GROUND).scale.x>0,
                    "Engine station dropped-item transform remains visible");
        }
        net.minecraft.item.Item six=new net.minecraft.item.Item().setRegistryName("galaxyspace:rocket_tier_6");
        net.minecraft.item.Item seven=new net.minecraft.item.Item().setRegistryName("newearth:tier7_rocket");
        check(ManufacturingHooks.modulesFor(six)[0] instanceof Tier6IonModule,"T6 modification table permits ion only");
        check(ManufacturingHooks.modulesFor(seven).length==0,"T7 has no engine modifications");
        for (net.minecraft.item.Item rocketItem : Arrays.asList(six, seven)) {
            ItemStack standard = new ItemStack(rocketItem);
            ItemStack preinstalled = standard.copy();
            net.minecraft.nbt.NBTTagCompound engine = new net.minecraft.nbt.NBTTagCompound();
            engine.setBoolean(asmodeuscore.core.astronomy.SpaceData.Engine_Type.SUBLIGHT_ENGINE.getName(), true);
            preinstalled.setTagCompound(engine);
            List<ItemStack> variants = new ArrayList<>(Arrays.asList(standard, preinstalled));
            ManufacturingHooks.filterRocketVariants(rocketItem, variants);
            check(variants.size()==1 && variants.get(0)==standard,"Creative and JEI preserve the standard rocket and drop the preset");
        }
        InventoryBasic inv=new InventoryBasic("test",false,27);
        inv.setInventorySlotContents(0,new ItemStack(Items.IRON_INGOT,2));
        inv.setInventorySlotContents(1,new ItemStack(Items.IRON_INGOT,3));
        Manufacturing.Batch loose=new Manufacturing.Batch("test",new ItemStack(Items.GOLD_INGOT,2),Arrays.asList(new ItemStack(Items.IRON_INGOT,4)));
        int[] debit=loose.debit(inv,18);
        check(debit!=null&&debit[0]==2&&debit[1]==2,"Split stacks fund a whole batch");
        check(inv.getStackInSlot(0).getCount()==2,"Matching never consumes inventory");
        inv.setInventorySlotContents(1,new ItemStack(Items.IRON_INGOT,1));
        check(loose.debit(inv,18)==null,"Insufficient inputs fail atomically");
        inv.setInventorySlotContents(18,new ItemStack(Items.IRON_INGOT,64));
        check(loose.debit(inv,18)==null,"Output slots cannot fund inputs");
        inv.setInventorySlotContents(1,new ItemStack(Items.IRON_INGOT,3));
        inv.setInventorySlotContents(2,new ItemStack(Items.DIAMOND));
        check(loose.debit(inv,18)==null,"Unexpected ingredient rejects the batch");
        Manufacturing.Batch batch=new Manufacturing.Batch("material_station",new ItemStack(Items.GOLD_INGOT,2),Arrays.asList(new ItemStack(Items.IRON_INGOT,4)));
        InventoryBasic cells=new InventoryBasic("cells",false,9);
        cells.setInventorySlotContents(0,new ItemStack(Items.IRON_INGOT,4));
        int[] placed=batch.debit(cells,9);
        check(placed!=null&&placed[0]==4,"Material recipe takes its stack from the shown cell");
        cells.setInventorySlotContents(0,new ItemStack(Items.IRON_INGOT,2));
        cells.setInventorySlotContents(1,new ItemStack(Items.IRON_INGOT,2));
        check(batch.debit(cells,9)==null,"Material recipe does not gather one ingredient from another cell");
        Manufacturing.Batch repeated=new Manufacturing.Batch("test",new ItemStack(Items.PAPER),Arrays.asList(new ItemStack(Items.IRON_INGOT,3),new ItemStack(Items.IRON_INGOT,3)));
        inv.setInventorySlotContents(2,ItemStack.EMPTY);
        check(repeated.debit(inv,18)==null,"Repeated ingredient cannot double spend a stack");
        Manufacturing.Batch upgrade=new Manufacturing.Batch("engine_station",new ItemStack(Items.EMERALD),Arrays.asList(new ItemStack(Items.IRON_INGOT),new ItemStack(Items.PAPER)));
        InventoryBasic engineSlots=new InventoryBasic("engine",false,2);
        engineSlots.setInventorySlotContents(0,new ItemStack(Items.IRON_INGOT));
        engineSlots.setInventorySlotContents(1,new ItemStack(Items.PAPER));
        int[] order=upgrade.debit(engineSlots,2);
        check(order!=null&&order[0]==1&&order[1]==1,"Engine station takes the engine from the upper slot");
        engineSlots.setInventorySlotContents(0,new ItemStack(Items.PAPER));
        engineSlots.setInventorySlotContents(1,new ItemStack(Items.IRON_INGOT));
        check(upgrade.debit(engineSlots,2)==null,"Engine station rejects the two inputs swapped");
        class GcCell extends net.minecraft.item.Item implements micdoodle8.mods.galacticraft.api.item.IItemElectric {
            public float recharge(ItemStack s, float e, boolean d) { return 0; }
            public float discharge(ItemStack s, float e, boolean d) { return 0; }
            public float getElectricityStored(ItemStack s) { return 0; }
            public float getMaxElectricityStored(ItemStack s) { return 0; }
            public void setElectricity(ItemStack s, float j) { }
            public float getTransfer(ItemStack s) { return 0; }
            public int getTierGC(ItemStack s) { return 1; }
        }
        check(ManufacturingTile.battery(new ItemStack(new GcCell())),"Material station accepts a GC electric item");
        check(ManufacturingTile.forgeEnergyFromJoules(0F)==0,"A GC battery is not drained when it converts to no FE");
        check(ManufacturingTile.forgeEnergyFromJoules(micdoodle8.mods.galacticraft.core.energy.EnergyConfigHandler.RF_RATIO)==1,"One RF of Galacticraft energy becomes one FE");
        check(!ManufacturingTile.battery(new ItemStack(Items.STICK)),"Plain items are not batteries");
        check(ManufacturingTile.powerSide(net.minecraft.util.EnumFacing.SOUTH) == net.minecraft.util.EnumFacing.WEST, "South front takes power from the player's left");
        check(ManufacturingTile.powerSide(net.minecraft.util.EnumFacing.NORTH) == net.minecraft.util.EnumFacing.EAST, "North front takes power from the player's left");
        net.minecraft.tileentity.TileEntity.register("newearth:manufacturing", ManufacturingTile.class);
        ManufacturingTile tile=new ManufacturingTile();
        ManufacturingContainer powerGui=new ManufacturingContainer(new net.minecraft.entity.player.InventoryPlayer(null),tile);
        for(int charge:new int[]{32767,32768,50000}) {
            powerGui.updateProgressBar(0,(short)charge);
            check(tile.getField(0)==charge,"GUI energy sync preserves unsigned 16-bit charge "+charge);
        }
        Manufacturing.BATCHES.add(batch);
        ManufacturingTile crafting=new ManufacturingTile();
        crafting.setInventorySlotContents(0,new ItemStack(Items.IRON_INGOT,8));
        crafting.setField(0,8000);
        for(int tick=0;tick<50;tick++)crafting.process("material_station");
        ManufacturingTile resumed=new ManufacturingTile();
        resumed.readFromNBT(crafting.writeToNBT(new net.minecraft.nbt.NBTTagCompound()));
        check(resumed.getField(1)==50 && resumed.getField(0)==6000,"Processing progress and stored energy survive reload");
        for(int tick=0;tick<149;tick++)resumed.process("material_station");
        check(resumed.getStackInSlot(ManufacturingTile.OUTPUT_SLOT).isEmpty(),"Saved progress does not complete early");
        resumed.process("material_station");
        check(resumed.getStackInSlot(0).getCount()==4 && resumed.getStackInSlot(ManufacturingTile.OUTPUT_SLOT).getCount()==2,"Saved progress completes on the remaining tick");
        tile.setInventorySlotContents(0,new ItemStack(Items.IRON_INGOT,8));
        tile.setInventorySlotContents(ManufacturingTile.OUTPUT_SLOT,new ItemStack(Items.GOLD_INGOT,64));
        tile.setField(0,8000);
        for(int tick=0;tick<200;tick++)tile.process("material_station");
        check(tile.getStackInSlot(0).getCount()==8 && tile.getField(0)==8000,"Full output consumes neither inputs nor power");
        tile.setInventorySlotContents(ManufacturingTile.OUTPUT_SLOT,ItemStack.EMPTY);
        for(int tick=0;tick<200;tick++)tile.process("material_station");
        check(tile.getStackInSlot(0).getCount()==4 && tile.getStackInSlot(ManufacturingTile.OUTPUT_SLOT).getCount()==2,"Complete batch consumes once and produces exact quantity");
        check(tile.getField(0)==0,"200 processing ticks consume exactly 8000 FE");
        tile.process("material_station");
        check(tile.getField(1)==0 && tile.getField(2)==ManufacturingTile.STATUS_NO_POWER,"Machine stops without power");
        check(!tile.canInsertItem(ManufacturingTile.OUTPUT_SLOT,new ItemStack(Items.IRON_INGOT),net.minecraft.util.EnumFacing.UP),"Automation cannot insert into output");
        net.minecraft.util.NonNullList<ItemStack> old=net.minecraft.util.NonNullList.withSize(27,ItemStack.EMPTY);
        for(int i=0;i<27;i++)old.set(i,new ItemStack(Items.IRON_INGOT,i+1));
        net.minecraft.nbt.NBTTagCompound oldTag=new net.minecraft.nbt.NBTTagCompound();
        net.minecraft.inventory.ItemStackHelper.saveAllItems(oldTag,old);
        ManufacturingTile migrated=new ManufacturingTile();migrated.readFromNBT(oldTag);
        ManufacturingTile reloaded=new ManufacturingTile();reloaded.readFromNBT(migrated.writeToNBT(new net.minecraft.nbt.NBTTagCompound()));
        int recovered=0;
        for(int i=0;i<27;i++) {
            reloaded.process("material_station");
            ItemStack returned=reloaded.removeStackFromSlot(ManufacturingTile.OUTPUT_SLOT);
            check(returned.getCount()==i+1,"Migration preserves old slot "+i);
            recovered+=returned.getCount();
        }
        check(recovered==378,"All 27 legacy stacks survive save/reload and recovery");
        Manufacturing.BATCHES.clear();
        for (String id : Manufacturing.PARTS) registerPart(id);
        registerPart("tier7_rocket");registerPart("tier9_rocket");registerPart("tier10_rocket");
        net.minecraft.item.Item modules=new net.minecraft.item.Item().setRegistryName("galaxyspace:rocket_modules").setHasSubtypes(true);
        if (!net.minecraftforge.fml.common.registry.ForgeRegistries.ITEMS.containsKey(modules.getRegistryName()))
            net.minecraftforge.fml.common.registry.ForgeRegistries.ITEMS.register(modules);
        net.minecraft.tileentity.TileEntity.register("newearth:assembly_station",AssemblyStationTile.class);
        for (int tier : new int[] {7,9,10}) {
            AssemblyStationTile station=new AssemblyStationTile();
            List<ItemStack> inputs=AssemblyStationTile.inputs(tier);
            net.minecraft.entity.player.InventoryPlayer playerInventory=new net.minecraft.entity.player.InventoryPlayer(null);
            AssemblyStationContainer assemblyGui=new AssemblyStationContainer(playerInventory,station);
            for(ItemStack input:inputs) {
                playerInventory.setInventorySlotContents(9,input.copy());
                check(!assemblyGui.transferStackInSlot(null,AssemblyStationTile.TOTAL_SLOTS).isEmpty(),"T"+tier+" shift-click routes "+input.getItem().getRegistryName());
                check(playerInventory.getStackInSlot(9).isEmpty(),"Shift-click consumes exactly the routed input");
            }
            for(int slot=0;slot<inputs.size();slot++) {
                check(ItemStack.areItemsEqual(inputs.get(slot),station.getStackInSlot(slot)),"T"+tier+" correct assembly slot "+slot);
                check(assemblyGui.getSlot(slot).getSlotStackLimit()==1,"Structure slots accept one part each");
            }
            check(!assemblyGui.getSlot(8).isItemValid(inputs.get(7)),"Structural propulsion cannot enter the independent engine slot");
            check(!assemblyGui.getSlot(7).isItemValid(inputs.get(8)),"Independent engine cannot enter the structural propulsion slot");
            check(!station.canInsertItem(8,inputs.get(7),net.minecraft.util.EnumFacing.UP),"Automation respects propulsion slot roles");
            station.setInventorySlotContents(9,ItemStack.EMPTY);
            check(!station.process(),"T"+tier+" cannot bypass blueprint/control panel");
            station.setInventorySlotContents(9,inputs.get(9).copy());
            station.setInventorySlotContents(8,ItemStack.EMPTY);
            check(!station.process(),"T"+tier+" cannot bypass installed propulsion module");
            station.setInventorySlotContents(8,inputs.get(8).copy());
            check(!station.process() && station.getField(0)==1,"T"+tier+" starts processing without immediate output");
            check(station.getStackInSlot(AssemblyStationTile.OUTPUT_SLOT).isEmpty(),"Output stays empty during processing");
            check(!station.hasCapability(capability(net.minecraftforge.energy.IEnergyStorage.class),net.minecraft.util.EnumFacing.NORTH),"Assembly has no power requirement");
            for(int slot=0;slot<inputs.size();slot++)check(station.getStackInSlot(slot).getCount()==1,"Inputs remain until assembly completes");
            station.setInventorySlotContents(9,ItemStack.EMPTY);
            check(!station.process() && station.getField(0)==0,"Missing part resets progress without creating a rocket");
            station.setInventorySlotContents(9,inputs.get(9).copy());
            int duration=AssemblyStationTile.processingTime();
            boolean early=false;
            for(int tick=0;tick<duration/2;tick++)early|=station.process();
            check(!early,"No early assembly result");
            AssemblyStationTile savedStation=new AssemblyStationTile();
            savedStation.readFromNBT(station.writeToNBT(new net.minecraft.nbt.NBTTagCompound()));
            check(savedStation.getField(0)==station.getField(0),"Assembly progress survives save/reload");
            station=savedStation;
            for(int tick=station.getField(0);tick<duration-1;tick++)early|=station.process();
            check(!early,"Reloaded assembly waits until its final tick");
            check(station.process(),"T"+tier+" completes after the full GS processing duration");
            check(!station.process(),"Completed assembly cannot duplicate its output");
            ItemStack rocket=station.getStackInSlot(AssemblyStationTile.OUTPUT_SLOT);
            check(rocket.getItem()==Manufacturing.ITEMS.get("tier"+tier+"_rocket"),"Assembly preserves exact tier item");
            if(tier==7)check(!rocket.hasTagCompound(),"T7 assembly yields a rocket without engine state");
            for(int slot=0;slot<inputs.size();slot++)station.setInventorySlotContents(slot,inputs.get(slot).copy());
            check(!station.process() && station.getField(0)==0,"Occupied output prevents a second processing cycle");
            for(int slot=0;slot<inputs.size();slot++)check(station.getStackInSlot(slot).getCount()==1,"Blocked output preserves every input");
            DisassemblyStationTile recycling=new DisassemblyStationTile();
            recycling.setInventorySlotContents(0,rocket.copy());recycling.process();
            for(int slot=0;slot<inputs.size();slot++)check(ItemStack.areItemsEqual(inputs.get(slot),recycling.getStackInSlot(slot+1)),"T"+tier+" recycling returns exact part "+slot);
        }
        AssemblyStationTile syncTile=new AssemblyStationTile();
        AssemblyStationContainer syncContainer=new AssemblyStationContainer(new net.minecraft.entity.player.InventoryPlayer(null),syncTile);
        for(int value:new int[]{32768,65536,200000}) {
            syncContainer.updateProgressBar(0,(short)value);
            syncContainer.updateProgressBar(1,(short)(value>>>16));
            syncContainer.updateProgressBar(2,(short)value);
            syncContainer.updateProgressBar(3,(short)(value>>>16));
            check(syncTile.getField(0)==value && syncTile.getField(1)==value,"Progress synchronization preserves full 32-bit values "+value);
        }
        for(int i=0;i<AssemblyStationContainer.INPUT_POS.length;i++) {
            int[] a=AssemblyStationContainer.INPUT_POS[i];
            for(int j=i+1;j<AssemblyStationContainer.INPUT_POS.length;j++) {
                int[] b=AssemblyStationContainer.INPUT_POS[j];
                check(Math.abs(a[0]-b[0])>=20 || Math.abs(a[1]-b[1])>=21,"GS slot frames do not overlap: "+i+"/"+j);
            }
        }
        ItemStack unpoweredSix=new ItemStack(six);
        check(!PlanetHooks.readyErisStack(6,six,unpoweredSix),"Unmodified T6 cannot reach Eris");
        net.minecraft.nbt.NBTTagCompound ion=new net.minecraft.nbt.NBTTagCompound();
        ion.setBoolean(asmodeuscore.core.astronomy.SpaceData.Engine_Type.ION_ENGINE.getName(),true);
        unpoweredSix.setTagCompound(ion);
        check(PlanetHooks.readyErisStack(6,six,unpoweredSix),"Ion-equipped T6 reaches Eris after NBT recovery");
        check(!PlanetHooks.readyErisStack(6,Items.PAPER,unpoweredSix),"Inventory ion tag cannot authorize a different rocket item");
        ItemStack sevenReady=new ItemStack(Manufacturing.ITEMS.get("tier7_rocket"));
        check(PlanetHooks.readyErisStack(7,sevenReady.getItem(),sevenReady),"T7 is eligible for Eris without module NBT");
        for(int tier:new int[]{9,10}) {
            ItemStack rocket=AssemblyStationTile.output(tier);
            check(PlanetHooks.readyErisStack(tier,rocket.getItem(),rocket),"T"+tier+" recovered ship remains eligible for Eris");
        }
        check(ItemTier9Rocket.completePad("galacticraftcore:landing_pad_full",0),"Complete GC launch pad accepted");
        check(ItemTier9Rocket.completePad("galaxyspace:advanced_landing_pad_full",0),"Complete GS launch pad accepted");
        check(!ItemTier9Rocket.completePad("galacticraftcore:landing_pad",0),"Individual pad pieces rejected");
        check(!ItemTier9Rocket.completePad("galacticraftcore:landing_pad_full",1),"Buggy pad rejected");
        micdoodle8.mods.galacticraft.core.util.ConfigManagerCore.rocketFuelFactor=1;
        EntityTier7Rocket sevenHull=new EntityTier7Rocket(null);
        check(sevenHull.getRocketTier()==7,"Unmodified T7 retains its flight tier");
        check(sevenHull.height==14.1F && sevenHull.width==2.2F && sevenHull.getOnPadYOffset()==0D,
                "T7 keeps the original collision box and pad origin");

        EntityTier9Rocket ship=new EntityTier9Rocket(null);
        check(ship.getMaxSeats()==6 && ship.getRocketTier()==9 && ship.fuelTank.getCapacity()==1500,"T9 concrete entity has six seats and a usable fuel tank");
        check(ship.getOnPadYOffset()==0D && ship.getRenderOffsetY()==0F,"T9 sits on the pad at its physical origin");
        check(ItemTier9Rocket.placedY(ship,64D)==64D+0.4D,"T9 physical origin rests on the 0.4 pad base");
        net.minecraft.util.NonNullList<ItemStack> creative=net.minecraft.util.NonNullList.create();
        ItemTier9Rocket tier9Item=new ItemTier9Rocket();
        tier9Item.getSubItems(tier9Item.getCreativeTab(),creative);
        check(creative.size()==micdoodle8.mods.galacticraft.api.entity.IRocketType.EnumRocketType.values().length,"T9 lists every GC rocket variant, saw "+creative.size());
        creative.clear();
        ItemTier10Rocket tier10Item=new ItemTier10Rocket();
        tier10Item.getSubItems(net.minecraft.creativetab.CreativeTabs.SEARCH,creative);
        check(creative.size()==micdoodle8.mods.galacticraft.api.entity.IRocketType.EnumRocketType.values().length,"T10 lists every GC rocket variant, saw "+creative.size());
        ship.setRocketType(micdoodle8.mods.galacticraft.api.entity.IRocketType.EnumRocketType.INVENTORY54.getIndex());
        check(ship.getSizeInventory()==micdoodle8.mods.galacticraft.api.entity.IRocketType.EnumRocketType.INVENTORY54.getInventorySpace(),"Cargo variant uses the GC inventory size");
        ship.setRocketType(micdoodle8.mods.galacticraft.api.entity.IRocketType.EnumRocketType.PREFUELED.getIndex());
        check(ship.getType().getPreFueled() && tier9Item instanceof micdoodle8.mods.galacticraft.api.item.IHoldableItem && tier10Item instanceof micdoodle8.mods.galacticraft.api.item.IHoldableItem,"Creative variant is pre-fueled and both items use the GC hold pose");
        check(new Tier6IonModule().getForrbidenModules()==null,"Tier 6 modification list hides the sublight conflict icon");
        ship.setRocketType(0);
        check(ship.isDockValid(new micdoodle8.mods.galacticraft.core.tile.TileEntityLandingPad()),"T9 docks on a real GC launch pad");
        check(ship.isDockValid(new galaxyspace.systems.SolarSystem.planets.overworld.tile.TileEntityAdvLandingPad()),"T9 docks on a real GS advanced pad");
        EntityTier10Rocket finalShip=new EntityTier10Rocket(null);
        check(finalShip.getRocketTier()==10 && finalShip.recoveredItem().getItem()==Manufacturing.ITEMS.get("tier10_rocket"),"T10 recovers its own item");
        check(finalShip.getOnPadYOffset()==0D && finalShip.getRenderOffsetY()==0F,"T10 sits on the pad at its physical origin");
        check(ship.getCameraZoom()>sevenHull.getCameraZoom() && finalShip.getCameraZoom()>ship.getCameraZoom(),
                "Ride camera pulls back for the progressively taller hulls");
        check(ItemTier9Rocket.placedY(finalShip,64D)==64D+0.4D,"T10 physical origin rests on the 0.4 pad base");
        net.minecraft.util.math.AxisAlignedBB padScan = new net.minecraft.util.math.AxisAlignedBB(-0.5D,64D,-0.5D,0.5D,65D,0.5D);
        for (EntityTier9Rocket parked : new EntityTier9Rocket[]{ship,finalShip}) {
            parked.setPosition(0.5D,ItemTier9Rocket.placedY(parked,64D),0.5D);
            check(parked.getEntityBoundingBox().intersects(padScan),"T"+parked.getRocketTier()+" is rediscoverable by the real GC/GS pad scan");
            parked.setLaunchPhase(micdoodle8.mods.galacticraft.api.prefab.entity.EntitySpaceshipBase.EnumLaunchPhase.UNIGNITED);
            check(!parked.inFlight(),"Parked ship holds the pad");
            parked.setLaunchPhase(micdoodle8.mods.galacticraft.api.prefab.entity.EntitySpaceshipBase.EnumLaunchPhase.LAUNCHED);
            check(parked.inFlight(),"Launched ship releases the pad even while crossing its scan");
            parked.setLaunchPhase(micdoodle8.mods.galacticraft.api.prefab.entity.EntitySpaceshipBase.EnumLaunchPhase.UNIGNITED);
            check(parked.getMountedYOffset(parked)==(parked==ship?2.6D:3D),"Lowest seat is above the engine bay");
            check(parked.height==10 && parked.width==2,"T9 and T10 keep the original collision box");
            check(DiscoveryModel.deployment(parked,0)==1,"Parked gear extended");
            parked.launchPhase=EnumLaunchPhase.IGNITED.ordinal();
            parked.timeUntilLaunch=parked.getPreLaunchWait()-30;
            check(DiscoveryModel.deployment(parked,0)==.5F,"Gear retracts during ignition");
            parked.launchPhase=EnumLaunchPhase.LAUNCHED.ordinal();
            check(DiscoveryModel.deployment(parked,0)==0,"In flight with closed doors");
            parked.launchPhase=EnumLaunchPhase.LANDING.ordinal();
            check(DiscoveryModel.deployment(parked,0)==0,"No target never opens the doors in space");
            parked.targetVec=new net.minecraft.util.math.BlockPos(0,64,0);
            parked.prevPosY=90;
            parked.posY=67;
            check(DiscoveryModel.deployment(parked,0)==0 && DiscoveryModel.deployment(parked,1)==1,
                    "Gear extends on approach to the target pad");
            parked.setLaunchPhase(EnumLaunchPhase.UNIGNITED);
            parked.targetVec=null;
        }
        for(int meta=0;meta<4;meta++) {
            ship.setRocketType(meta);
            check(ship.recoveredItem().getMetadata()==meta,"Recovery preserves cargo variant "+meta);
        }
        check(ManufacturingHooks.blueprint("com.mjr.extraplanets.planets.Uranus.WorldProviderUranus").equals("blueprint_engine_station"),"Uranus unlocks the engine station");
        check("blueprint_plasma".equals(ManufacturingHooks.blueprint("galaxyspace.systems.BarnardsSystem.moons.barnarda_c1.dimension.WorldProviderBarnarda_C1_WE")),"C1 actual provider grants plasma blueprint");
        check(ManufacturingHooks.blueprint("galaxyspace.systems.SolarSystem.moons.io.dimension.WorldProviderIo")==null,"Shared chest tier never grants EP blueprint to GS Io");
        String[] licensePlanets={"Mercury","Jupiter","Saturn"};
        for(int i=0;i<licensePlanets.length;i++) {
            String provider="com.mjr.extraplanets.planets."+licensePlanets[i]+".WorldProvider"+licensePlanets[i];
            check(ManufacturingHooks.licenseMeta(provider)==8+i,"EP dungeon grants its matching GS licence");
            check(ManufacturingHooks.blueprint(provider)==null,"Licence dungeon does not request a NewEarth blueprint");
        }
        check(ManufacturingHooks.licenseMeta("galaxyspace.systems.SolarSystem.planets.mercury.dimension.WorldProviderMercury")<0,"GS Mercury does not share the EP licence reward");
        check(ManufacturingHooks.licenseMeta("com.mjr.extraplanets.planets.Pluto.WorldProviderPluto")<0,"Later dungeons keep their blueprint rewards");
        InventoryBasic chest = new InventoryBasic("Mercury", true, 3);
        ItemStack license = new ItemStack(Items.PAPER);
        ItemStack schematic = new ItemStack(Items.MAP);
        chest.setInventorySlotContents(0, new ItemStack(Items.IRON_INGOT));
        chest.setInventorySlotContents(1, license);
        check(ManufacturingHooks.addExtraLoot(chest, 1, schematic)
                && chest.getStackInSlot(1) == license && chest.getStackInSlot(2) == schematic,
                "Explorer schematic and T4 licence coexist in the same chest");
        check(!ManufacturingHooks.addExtraLoot(chest, 1, new ItemStack(Items.DIAMOND))
                && chest.getStackInSlot(0).getItem() == Items.IRON_INGOT, "Full chest keeps all rewards");
        for(String part:Manufacturing.PARTS)check(!part.matches("blueprint_t[456]"),"Retired paper blueprints are not registered");
        JsonArray recipes=new JsonParser().parse(new InputStreamReader(ManufacturingProbe.class.getResourceAsStream("/assets/newearth/manufacturing.json"),"UTF-8")).getAsJsonArray();
        check(!recipes.toString().matches("(?s).*newearth:blueprint_t[456].*"),"Manufacturing data has no retired paper blueprint conversions");
        Set<String> machines=new HashSet<>();
        for(JsonElement e:recipes) {
            JsonObject r=e.getAsJsonObject();String machine=r.get("machine").getAsString();machines.add(machine);
            int slots=0;for(JsonElement i:r.getAsJsonArray("inputs"))slots+=i.getAsJsonObject().has("count")?i.getAsJsonObject().get("count").getAsInt():1;
            if(machine.equals("AssemblyRecipes"))check(slots<=9,"GS component recipe fits nine input slots");
            if(r.has("layout"))check(summary(r.getAsJsonArray("layout")).equals(summary(r.getAsJsonArray("inputs"))),"Shaped layout preserves ingredient quantities");
            check(!machine.equals("RocketAssemblyRecipes"),"NewEarth rockets are assembled only at the shared station");
        }
        for(JsonElement element:recipes) {
            JsonObject recipe=element.getAsJsonObject();
            if(!recipe.has("layout"))continue;
            JsonArray layout=recipe.getAsJsonArray("layout");
            net.minecraft.inventory.Container eventHandler=new net.minecraft.inventory.Container(){@Override public boolean canInteractWith(net.minecraft.entity.player.EntityPlayer player){return true;}};
            net.minecraft.inventory.InventoryCrafting grid=new net.minecraft.inventory.InventoryCrafting(eventHandler,3,3);
            Map<String,net.minecraft.item.Item> symbols=new HashMap<>();
            StringBuilder pattern=new StringBuilder();List<Object> args=new ArrayList<>();int first=-1;
            for(int i=0;i<9;i++) {
                JsonElement cell=layout.get(i);
                if(cell.isJsonNull()){pattern.append(' ');continue;}
                if(first<0)first=i;
                net.minecraft.item.Item item=symbols.get(cell.toString());
                if(item==null){item=new net.minecraft.item.Item();symbols.put(cell.toString(),item);}
                ItemStack stack=new ItemStack(item);grid.setInventorySlotContents(i,stack);
                char symbol=(char)('A'+i);pattern.append(symbol);args.add(symbol);args.add(stack.copy());
            }
            List<Object> shaped=new ArrayList<>();for(int row=0;row<3;row++)shaped.add(pattern.substring(row*3,row*3+3));shaped.addAll(args);
            galaxyspace.systems.SolarSystem.planets.overworld.recipes.AssemblyRecipes.getRecipeList().clear();
            galaxyspace.systems.SolarSystem.planets.overworld.recipes.AssemblyRecipes.addRecipe(new ItemStack(Items.BOAT),shaped.toArray());
            check(!galaxyspace.systems.SolarSystem.planets.overworld.recipes.AssemblyRecipes.findMatchingRecipe(grid,null).isEmpty(),"Real GS assembler accepts the shaped layout");
            grid.setInventorySlotContents(first,ItemStack.EMPTY);
            check(galaxyspace.systems.SolarSystem.planets.overworld.recipes.AssemblyRecipes.findMatchingRecipe(grid,null).isEmpty(),"Real GS assembler rejects missing shaped ingredient");
        }
        galaxyspace.systems.SolarSystem.planets.overworld.recipes.AssemblyRecipes.getRecipeList().clear();
        check(machines.equals(new HashSet<>(Arrays.asList("AssemblyRecipes", "circuit", "compressor", "engine_station", "material_station", "smelting"))),
                "Manufacturing data contains only the supported part and material machines");
        JsonObject wafer=null,plasma=null;
        int smelting=0;
        Set<String> ownOutputs=new HashSet<>();
        for(JsonElement e:recipes) {
            JsonObject recipe=e.getAsJsonObject(),output=recipe.getAsJsonObject("output");
            if(output.has("item"))ownOutputs.add(output.get("item").getAsString());
            if(recipe.get("machine").getAsString().equals("circuit"))wafer=recipe;
            if(recipe.get("machine").getAsString().equals("smelting"))smelting++;
            if(output.has("field") && output.get("field").getAsString().endsWith("ROCKET_MODULES") && output.get("meta").getAsInt()==5)plasma=recipe;
        }
        JsonObject core=null,blackHole=null;
        for(JsonElement element:recipes) {
            JsonObject recipe=element.getAsJsonObject(),output=recipe.getAsJsonObject("output");
            if(output.has("item") && output.get("item").getAsString().equals("newearth:final_energy_core"))core=recipe;
            if(output.has("field") && output.get("field").getAsString().endsWith("ROCKET_MODULES") && output.get("meta").getAsInt()==7)blackHole=recipe;
        }
        check(core!=null && core.getAsJsonArray("inputs").size()==6,"Core requires all five colors and platinum");
        Set<Integer> colors=new HashSet<>();
        for(JsonElement element:core.getAsJsonArray("inputs")) {
            JsonObject input=element.getAsJsonObject();int meta=input.get("meta").getAsInt();
            if(meta<5)colors.add(meta);else check(meta==6 && input.get("count").getAsInt()==4,"Core consumes four platinum plates");
        }
        check(colors.equals(new HashSet<>(Arrays.asList(0,1,2,3,4))),"No diamond color can be substituted");
        check(blackHole!=null && blackHole.getAsJsonArray("inputs").get(1).getAsJsonObject().get("item").getAsString().equals("newearth:final_energy_core"),"Black-hole engine consumes final core");
        check(ownOutputs.containsAll(Arrays.asList("newearth:assembly_station","newearth:disassembly_station")),"Both workstations have survival recipes");
        check(smelting==2,"Both ordinary and glowing violet logs supply crystal fragments");
        check(wafer!=null && wafer.getAsJsonObject("output").get("meta").getAsInt()==0 && wafer.getAsJsonObject("output").get("count").getAsInt()==3,"Repurposed EP diamond wafer yields three");
        check(wafer.getAsJsonArray("inputs").get(0).getAsJsonObject().get("item").getAsString().equals("newearth:amethyst_ingot"),"Wafer requires exoplanet amethyst ingot");
        check(plasma!=null && plasma.getAsJsonArray("inputs").size()==2,"Plasma upgrade has exactly two ingredients");
        check(ownOutputs.containsAll(Arrays.asList("newearth:amethyst_ingot","newearth:amethyst_plate","newearth:amethyst_component","newearth:control_panel","newearth:tier9_engine")),"Exoplanet materials feed components and controls");
        ItemStack recycledWafer=new ItemStack(Items.BOAT,3);
        List<ItemStack> oldCircuit=Arrays.asList(new ItemStack(Items.DIAMOND),new ItemStack(Items.FLINT),new ItemStack(Items.FLINT),new ItemStack(Items.REDSTONE),new ItemStack(Items.PAPER));
        micdoodle8.mods.galacticraft.api.recipe.CircuitFabricatorRecipes.addRecipe(recycledWafer,new ArrayList<Object>(oldCircuit));
        check(Manufacturing.processingRecipe("circuit",recycledWafer,Arrays.asList(new ItemStack(Items.IRON_INGOT),new ItemStack(Items.SLIME_BALL,2),new ItemStack(Items.REDSTONE),new ItemStack(Items.PAPER))),"Circuit processing route installed");
        List<net.minecraft.util.NonNullList<Object>> circuits=micdoodle8.mods.galacticraft.api.recipe.CircuitFabricatorRecipes.getRecipes();
        check(circuits.size()==1,"Repurposing removes old wafer production recipe");
        check(((ItemStack)circuits.get(0).get(1)).getItem()==Items.SLIME_BALL && ((ItemStack)circuits.get(0).get(2)).getItem()==Items.SLIME_BALL,"Two resin inputs occupy independent circuit slots");
        check(micdoodle8.mods.galacticraft.api.recipe.CircuitFabricatorRecipes.getOutput(0).getCount()==3,"Circuit output quantity preserved");
        micdoodle8.mods.galacticraft.api.recipe.CircuitFabricatorRecipes.removeRecipe(recycledWafer);
        String assembler="galaxyspace.systems.SolarSystem.planets.overworld.tile.TileEntityAssembler";
        try(InputStream in=ManufacturingProbe.class.getResourceAsStream("/"+assembler.replace('.','/')+".class")) {
            byte[] original=com.google.common.io.ByteStreams.toByteArray(in);
            byte[] patched=new ManufacturingTransformer().transform(assembler,assembler,original);
            ClassNode node=new ClassNode();
            new ClassReader(patched).accept(node,ClassReader.EXPAND_FRAMES);
            int calls=0;
            for(MethodNode method:node.methods) if(method.name.equals("compressIntoSlot")) {
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name,method);
                for(AbstractInsnNode i:method.instructions.toArray()) if(i instanceof MethodInsnNode
                        && ((MethodInsnNode)i).owner.equals("newearth/CoreCollapse")) calls++;
            }
            check(calls==1,"Exactly one collapse hook after GS assembly");
        }
        verifyModels();
        String directory=System.getenv("NEWEARTH_RUNTIME_MODS");
        if(directory!=null) verifyInstalled(new File(directory),recipes);
        else System.out.println("Manufacturing installed binary checks skipped: NEWEARTH_RUNTIME_MODS unset");
        System.out.println("NewEarth manufacturing: "+checks+" checks passed (isolated; no world or flight)");
    }

    private static void catalogueDisplay() {
        net.minecraft.item.Item pipe = new net.minecraft.item.Item().setRegistryName("newearth:storage_pipe").setCreativeTab(ItemCatalogue.TAB);
        net.minecraft.item.Item material = new net.minecraft.item.Item().setRegistryName("newearth:composite_plate").setCreativeTab(ItemCatalogue.TAB);
        net.minecraft.item.Item rocket = new net.minecraft.item.Item().setRegistryName("newearth:tier7_rocket").setCreativeTab(ItemCatalogue.TAB);
        ItemStack iron = new ItemStack(Items.IRON_INGOT), stick = new ItemStack(Items.STICK);
        List<ItemStack> ingredients = new ArrayList<>(Arrays.asList(iron, new ItemStack(rocket), stick, new ItemStack(material), new ItemStack(pipe)));
        ItemCatalogue.orderJei(ingredients);
        check(ingredients.get(0) == iron && ingredients.get(2) == stick, "NewEarth sorting keeps other JEI ingredients in place");
        check(ingredients.get(1).getItem() == pipe && ingredients.get(3).getItem() == material
                && ingredients.get(4).getItem() == rocket, "JEI follows equipment, materials, then ship tiers");
        Map<String, net.minecraft.item.Item> previous = new LinkedHashMap<>(Manufacturing.ITEMS);
        try {
            Manufacturing.ITEMS.clear();
            Manufacturing.ITEMS.put("tier7_rocket", rocket);
            Manufacturing.ITEMS.put("composite_plate", material);
            Manufacturing.ITEMS.put("storage_pipe", pipe);
            net.minecraft.util.NonNullList<ItemStack> tab = net.minecraft.util.NonNullList.create();
            ItemCatalogue.TAB.displayAllRelevantItems(tab);
            check(tab.size() == 3 && tab.get(0).getItem() == pipe && tab.get(1).getItem() == material && tab.get(2).getItem() == rocket,
                    "NewEarth creative order is independent of registry order");
        } finally {
            Manufacturing.ITEMS.clear();
            Manufacturing.ITEMS.putAll(previous);
        }
        net.minecraft.creativetab.CreativeTabs otherTab = new net.minecraft.creativetab.CreativeTabs("catalogue_probe") {
            @Override public ItemStack createIcon() { return stick; }
        };
        check(otherTab.getIcon() == stick, "The old icon can already be cached");
        ItemCatalogue.setCachedIcon(otherTab, iron);
        check(otherTab.getIcon() == iron, "Repair replaces a cached third-party tab icon");
    }

    private static void hopperOutputs() throws Exception {
        String gc = "micdoodle8.mods.galacticraft.core.tile.";
        String gs = "galaxyspace.systems.SolarSystem.planets.overworld.tile.";
        verifyHopperOutput(new ManufacturingTile(), 0, ManufacturingTile.OUTPUT_SLOT);
        ManufacturingTile open = new ManufacturingTile();
        for (int slot = 0; slot < ManufacturingTile.SIZE; slot++) open.setInventorySlotContents(slot, new ItemStack(Items.IRON_INGOT, 4));
        net.minecraftforge.items.IItemHandler handler = open.createUnSidedHandler();
        for (int slot = 0; slot < ManufacturingTile.SIZE; slot++) check(handler.extractItem(slot, 4, false).getCount() == (slot == ManufacturingTile.OUTPUT_SLOT ? 4 : 0),
                "Only the product leaves through the general item interface, slot " + slot);
        check(handler.insertItem(0, new ItemStack(Items.IRON_INGOT, 3), false).isEmpty() && open.getStackInSlot(0).getCount() == 7, "Materials still enter through the general item interface");
        verifyHopperOutput(new AssemblyStationTile(), 0, AssemblyStationTile.OUTPUT_SLOT);
        verifyHopperOutput(new DisassemblyStationTile(), 0, 1, 10);
        verifyHopperOutput(machine(gc + "TileEntityIngotCompressor"), 2, 1);
        verifyHopperOutput(machine(gc + "TileEntityElectricIngotCompressor"), 3, 1, 2);
        verifyHopperOutput(machine(gc + "TileEntityCircuitFabricator"), 1, 6);
        verifyHopperOutput(machine(gc + "TileEntityElectricFurnace"), 1, 2);
        verifyHopperOutput(machine(gc + "TileEntityDeconstructor"), 1, 2, 10);
        verifyHopperOutput(machine(gs + "TileEntityAssembler"), 2, 1);
        verifyHopperOutput(machine(gs + "TileEntityAdvCircuitFabricator"), 1, 6);
        verifyHopperOutput(machine(gs + "TileEntityRocketAssembler"), 2, 1);
        verifyHopperOutput(machine(gs + "TileEntityUniversalRecycler"), 1, 3);
    }

    @SuppressWarnings("unchecked")
    private static net.minecraftforge.items.IItemHandler automation(net.minecraft.tileentity.TileEntity tile) {
        // The capability itself is registered only in a running game, so read the field behind it.
        return net.minecraftforge.fml.relauncher.ReflectionHelper.getPrivateValue((Class<net.minecraft.tileentity.TileEntity>) (Class<?>) tile.getClass(), tile, "automation");
    }

    /** Forge fills its capability constants only in a running game. */
    private static net.minecraftforge.common.capabilities.Capability<?> capability(Class<?> type) throws Exception {
        java.lang.reflect.Constructor<?> create = net.minecraftforge.common.capabilities.Capability.class.getDeclaredConstructors()[0];
        create.setAccessible(true);
        return (net.minecraftforge.common.capabilities.Capability<?>) create.newInstance(type.getName(), null, null);
    }

    private static void stationHandlers() {
        Map<String, net.minecraft.item.Item> previous = new LinkedHashMap<>(Manufacturing.ITEMS);
        try {
            for (String id : new String[] {"nose_cone", "rocket_body", "booster", "fin", "rocket_engine", "blueprint_t7", "control_panel",
                    "tier9_nose_cone", "tier9_body", "tier9_booster", "tier9_fin", "tier9_engine", "tier7_rocket"})
                if (!Manufacturing.ITEMS.containsKey(id)) Manufacturing.ITEMS.put(id, new net.minecraft.item.Item().setRegistryName("newearth", id));
            AssemblyStationTile station = new AssemblyStationTile() {
                @Override public boolean isItemValidForSlot(int slot, ItemStack stack) {
                    return (slot == 1 || slot == 2) && stack.getItem() == Manufacturing.ITEMS.get("rocket_body");
                }
            };
            net.minecraftforge.items.IItemHandler in = net.minecraftforge.fml.relauncher.ReflectionHelper.getPrivateValue(
                    AssemblyStationTile.class, station, "automation");
            ItemStack rest = net.minecraftforge.items.ItemHandlerHelper.insertItem(in, new ItemStack(Manufacturing.ITEMS.get("rocket_body"), 5), false);
            check(rest.getCount() == 3 && station.getStackInSlot(1).getCount() == 1 && station.getStackInSlot(2).getCount() == 1,
                    "A pushed pair of bodies fills both body slots and the rest stays outside");
            check(in.extractItem(1, 1, false).isEmpty(), "Automation cannot pull parts back out of the assembly station");
            station.setInventorySlotContents(AssemblyStationTile.OUTPUT_SLOT, new ItemStack(Items.DIAMOND));
            check(in.extractItem(AssemblyStationTile.OUTPUT_SLOT, 1, false).getItem() == Items.DIAMOND, "Automation takes the finished rocket");
            DisassemblyStationTile taken = new DisassemblyStationTile();
            net.minecraftforge.items.IItemHandler out = automation(taken);
            check(out.insertItem(0, new ItemStack(Items.DIAMOND), false).getCount() == 1, "The disassembly station refuses anything but its rockets");
            check(out.insertItem(3, new ItemStack(Items.DIAMOND), false).getCount() == 1, "Part slots accept nothing");
            taken.setInventorySlotContents(4, new ItemStack(Items.GOLD_INGOT, 2));
            taken.setInventorySlotContents(0, new ItemStack(Items.IRON_INGOT));
            check(out.extractItem(4, 2, false).getCount() == 2 && out.extractItem(0, 1, false).isEmpty(), "Only parts leave the disassembly station");
        } finally {
            Manufacturing.ITEMS.clear();
            Manufacturing.ITEMS.putAll(previous);
        }
        int hits = 0;
        Random random = new Random(9);
        for (int i = 0; i < 100000; i++) if (ManufacturingHooks.ionEngine(random)) hits++;
        check(Math.abs(hits - 10000) < 400, "One Io chest in ten holds an ion engine: " + hits);
    }

    private static void fullOutput() {
        List<Manufacturing.Batch> previous = new ArrayList<>(Manufacturing.BATCHES);
        try {
            Manufacturing.BATCHES.clear();
            Manufacturing.BATCHES.add(new Manufacturing.Batch("material_station", new ItemStack(Items.GOLD_INGOT, 2), Arrays.asList(new ItemStack(Items.IRON_INGOT, 4))));
            ManufacturingTile tile = new ManufacturingTile();
            tile.setField(0, 5000);
            tile.setInventorySlotContents(0, new ItemStack(Items.IRON_INGOT, 8));
            tile.setInventorySlotContents(ManufacturingTile.OUTPUT_SLOT, new ItemStack(Items.GOLD_INGOT, 63));
            tile.process("material_station");
            check(tile.getField(2) == ManufacturingTile.STATUS_FULL && tile.getField(1) == 0 && tile.getField(0) == 5000, "A full output is named and costs no power");
            tile.setInventorySlotContents(ManufacturingTile.OUTPUT_SLOT, new ItemStack(Items.GOLD_INGOT, 62));
            tile.process("material_station");
            check(tile.getField(2) == ManufacturingTile.STATUS_WORKING, "Work resumes as soon as the product fits");
            tile.setInventorySlotContents(0, ItemStack.EMPTY);
            tile.process("material_station");
            check(tile.getField(2) == ManufacturingTile.STATUS_IDLE, "Without materials the machine is idle, not full");
        } finally {
            Manufacturing.BATCHES.clear();
            Manufacturing.BATCHES.addAll(previous);
        }
    }

    private static void trapdoor() {
        net.minecraft.util.NonNullList<net.minecraft.item.crafting.Ingredient> planks = net.minecraft.util.NonNullList.withSize(6,
                net.minecraft.item.crafting.Ingredient.fromItem(net.minecraft.item.Item.getItemFromBlock(net.minecraft.init.Blocks.PLANKS)));
        ItemStack output = new ItemStack(net.minecraft.init.Blocks.TRAPDOOR, 2);
        net.minecraft.item.crafting.ShapedRecipes recipe = new net.minecraft.item.crafting.ShapedRecipes("", 3, 2, planks, output);
        output.setCount(0);
        check(recipe.getRecipeOutput().isEmpty(), "Future MC leaves the recipe with an empty output");
        Manufacturing.restoreTrapdoor(recipe);
        check(recipe.getRecipeOutput().getCount() == 2 && recipe.getRecipeOutput().getItem()
                == net.minecraft.item.Item.getItemFromBlock(net.minecraft.init.Blocks.TRAPDOOR), "Six planks make two trapdoors again");
        output.setCount(5);
        Manufacturing.restoreTrapdoor(recipe);
        Manufacturing.restoreTrapdoor(null);
        check(recipe.getRecipeOutput().getCount() == 5, "A working or replaced recipe is left alone");
    }

    private static net.minecraft.inventory.ISidedInventory machine(String name) throws Exception {
        return (net.minecraft.inventory.ISidedInventory) Class.forName(name).getConstructor().newInstance();
    }

    private static void verifyHopperOutput(net.minecraft.inventory.ISidedInventory machine, int input, int... outputs) throws Exception {
        String name = machine.getClass().getSimpleName();
        net.minecraft.util.EnumFacing down = net.minecraft.util.EnumFacing.DOWN;
        java.lang.reflect.Method pull = net.minecraft.tileentity.TileEntityHopper.class.getDeclaredMethod("pullItemFromSlot",
                net.minecraft.tileentity.IHopper.class, net.minecraft.inventory.IInventory.class, int.class, net.minecraft.util.EnumFacing.class);
        pull.setAccessible(true);
        machine.setInventorySlotContents(input, new ItemStack(Items.CLAY_BALL, 2));
        net.minecraft.tileentity.TileEntityHopper hopper = new net.minecraft.tileentity.TileEntityHopper();
        check(!(Boolean) pull.invoke(null, hopper, machine, input, down)
                && machine.getStackInSlot(input).getCount() == 2, name + " keeps raw material in the input slot");
        for (int output : outputs) {
            check(Arrays.stream(machine.getSlotsForFace(down)).anyMatch(slot -> slot == output), name + " exposes output " + output + " on the bottom");
            machine.setInventorySlotContents(output, new ItemStack(Items.IRON_INGOT, 2));
            check((Boolean) pull.invoke(null, hopper, machine, output, down)
                    && machine.getStackInSlot(output).getCount() == 1, name + " lets a hopper pull one finished item");
            check(hopper.getStackInSlot(0).getItem() == Items.IRON_INGOT && hopper.getStackInSlot(0).getCount() == 1,
                    name + " gives the exact item to the hopper");
            for (int slot = 0; slot < hopper.getSizeInventory(); slot++) hopper.setInventorySlotContents(slot, new ItemStack(Items.BRICK, 64));
            check(!(Boolean) pull.invoke(null, hopper, machine, output, down)
                    && machine.getStackInSlot(output).getCount() == 1, name + " retains its product when the hopper is full");
            for (int slot = 0; slot < hopper.getSizeInventory(); slot++) hopper.setInventorySlotContents(slot, ItemStack.EMPTY);
        }
    }
    private static void verifyEnergyCore() throws IOException {
        String base = "/assets/newearth/energy_core/";
        for (String name : Arrays.asList("flow.vert", "flow.frag", "light.vert", "light.frag",
                "dust.bin", "bezel.bin", "bezel_ui.bin")) {
            try (InputStream input = ManufacturingProbe.class.getResourceAsStream(base + name)) {
                check(input != null, "Missing energy core resource " + name);
                byte[] data = org.apache.commons.io.IOUtils.toByteArray(input);
                check(data.length > 0, "Empty energy core resource " + name);
                if (name.equals("dust.bin")) check(data.length % 12 == 0, "Complete particle records");
                if (name.equals("bezel_ui.bin")) {
                    check(data.length == 512 * 512 * 4, "RGBA bezel icon");
                    check(data[4 * (256 * 512 + 256) + 3] == 0, "Icon leaves the vortex visible");
                }
                if (!name.equals("bezel.bin")) continue;
                check(data.length % 64 == 0, "Complete bezel quads");
                java.nio.ByteBuffer mesh = java.nio.ByteBuffer.wrap(data);
                float min = 0, max = 0;
                while (mesh.hasRemaining()) {
                    mesh.position(mesh.position() + 16); // material and face normal
                    for (int i = 0; i < 4; i++) {
                        mesh.position(mesh.position() + 8);
                        float z = mesh.getFloat();
                        min = Math.min(min, z);
                        max = Math.max(max, z);
                    }
                }
                check(min < 0 && max > 0 && -min * 1.164f * .5f < .128f,
                        "Two-sided metal bezel clears the item frame backing");
            }
        }
    }

    private static void verifyModels() throws Exception {
        verifyEnergyCore();
        net.minecraft.client.resources.IResourceManager manager=new net.minecraft.client.resources.IResourceManager() {
            @Override public Set<String> getResourceDomains(){return Collections.singleton("newearth");}
            @Override public net.minecraft.client.resources.IResource getResource(net.minecraft.util.ResourceLocation location) throws IOException {
                InputStream stream=ManufacturingProbe.class.getResourceAsStream("/assets/"+location.getNamespace()+"/"+location.getPath());
                if(stream==null)throw new FileNotFoundException(location.toString());
                return new net.minecraft.client.resources.SimpleResource("probe",location,stream,null,new net.minecraft.client.resources.data.MetadataSerializer());
            }
            @Override public List<net.minecraft.client.resources.IResource> getAllResources(net.minecraft.util.ResourceLocation location) throws IOException {
                return Collections.singletonList(getResource(location));
            }
        };
        TextureAtlasSprite white=net.minecraftforge.client.model.ModelLoader.White.INSTANCE;
        white.setIconWidth(16);white.setIconHeight(16);white.initSprite(16,16,0,0,false);
        Map<String,TextureAtlasSprite> skins=new HashMap<>();
        for(int tier:new int[]{7,9,10}) {
            String path="/assets/newearth/models/item/tier"+tier+"_rocket.json";
            try (Reader reader=new InputStreamReader(ManufacturingProbe.class.getResourceAsStream(path),java.nio.charset.StandardCharsets.UTF_8)) {
                String skin=net.minecraft.client.renderer.block.model.ModelBlock.deserialize(reader).resolveTextureName("particle");
                TextureAtlasSprite sprite=new TextureAtlasSprite(skin){};
                if(tier!=7) {
                    try(InputStream input=ManufacturingProbe.class.getResourceAsStream("/assets/"+skin.replace(":","/textures/")+".png")) {
                        java.awt.image.BufferedImage image=javax.imageio.ImageIO.read(input);
                        sprite.setIconWidth(image.getWidth());
                        sprite.setIconHeight(image.getHeight());
                        sprite.initSprite(4096,4096,1024,1024,false);
                    }
                }
                skins.put(skin,sprite);
            }
        }
        Map<Integer,RocketModel> fleet=RocketModel.load(manager,id->skins.get(id.toString()),white);
        check(fleet.size()==3 && skins.size()==3,"Unique item resources for all three tiers");
        float previousSpan=0;
        for(int tier:new int[]{7,9,10}) {
            RocketModel rocket=fleet.get(tier);
            TextureAtlasSprite skin=rocket.getParticleTexture();
            check(skin!=null,"T"+tier+" particle is stitched");
            List<BakedQuad> quads=rocket.getQuads(null,null,0);
            Set<Integer> colors=new HashSet<>();
            float minX=0,maxX=0,minY=Float.MAX_VALUE,maxY=0;
            for(BakedQuad quad:quads) {
                if(quad.getSprite()!=(tier==7?white:skin))throw new AssertionError("Unstitched T"+tier+" surface");
                int[] v=quad.getVertexData();
                for(int i=0;i<v.length;i+=v.length/4) {
                    float x=Float.intBitsToFloat(v[i]),y=Float.intBitsToFloat(v[i+1]);
                    minX=Math.min(minX,x); maxX=Math.max(maxX,x);
                    minY=Math.min(minY,y); maxY=Math.max(maxY,y);
                    colors.add(v[i+3]);
                }
            }
            check(quads.size()>1000 && quads.size()<8000,"T"+tier+" item within rendering budget");
            if(tier==7)check(colors.size()==5,"Starship uses the five Energy pack colors");
            int height=tier==7?15:tier==9?18:21;
            check(minY==0 && Math.abs(maxY*rocket.worldScale-height)<.001,"T"+tier+" nozzle on pad and height "+height);
            float span=(maxX-minX)*rocket.worldScale;
            check(span>previousSpan && Math.abs(maxX+minX)<.1,"T"+tier+" wings centered and wider than previous tier");
            previousSpan=span;
            ItemModelRocket gc=new ItemModelRocket(rocket);
            for(TransformType view:new TransformType[]{TransformType.FIRST_PERSON_LEFT_HAND,TransformType.FIRST_PERSON_RIGHT_HAND,
                    TransformType.THIRD_PERSON_LEFT_HAND,TransformType.THIRD_PERSON_RIGHT_HAND}) {
                for(boolean nose:new boolean[]{false,true}) {
                    javax.vecmath.Point3f original=new javax.vecmath.Point3f(-.5F,(nose?7.756774F:-.025F)-.5F,-.5F);
                    javax.vecmath.Point3f held=new javax.vecmath.Point3f(-.5F,(nose?maxY:minY)-.5F,-.5F);
                    gc.handlePerspective(view).getRight().transform(original);
                    rocket.handlePerspective(view).getRight().transform(held);
                    check(original.distance(held)<.001F,"T"+tier+" matches GC's hand pose at both ends: "+view);
                }
            }
        }
        check(fleet.get(9).getQuads(null,null,0).size()!=fleet.get(10).getQuads(null,null,0).size(),
                "Plasma and black hole engines have independent geometry");
        {
            // Forge blockstates resolve a model name inside models/block, so read it from there as the game does.
            String mesh;
            try (net.minecraft.client.resources.IResource state=manager.getResource(new net.minecraft.util.ResourceLocation("newearth","blockstates/disassembly_station.json"))) {
                mesh=new com.google.gson.JsonParser().parse(new java.io.InputStreamReader(state.getInputStream(),java.nio.charset.StandardCharsets.UTF_8))
                        .getAsJsonObject().getAsJsonObject("defaults").get("model").getAsString();
            }
            net.minecraft.util.ResourceLocation location=new net.minecraft.util.ResourceLocation("newearth","models/block/"+mesh.substring(mesh.indexOf(':')+1));
            net.minecraft.client.resources.IResource resource=manager.getResource(location);
            net.minecraftforge.client.model.IModel model;
            try { model=new net.minecraftforge.client.model.obj.OBJModel.Parser(resource,manager).parse(); }
            finally {resource.close();}
            net.minecraft.client.renderer.texture.TextureAtlasSprite sprite=new net.minecraft.client.renderer.texture.TextureAtlasSprite("probe"){};
            sprite.setIconWidth(16);sprite.setIconHeight(16);sprite.initSprite(16,16,0,0,false);
            net.minecraft.client.renderer.block.model.IBakedModel baked=model.bake(
                    new net.minecraftforge.client.model.obj.OBJModel.OBJState(com.google.common.collect.ImmutableList.of(net.minecraftforge.client.model.obj.OBJModel.Group.ALL),false),
                    net.minecraft.client.renderer.vertex.DefaultVertexFormats.ITEM,texture -> sprite);
            check(!baked.getQuads(null,null,0).isEmpty(),"Forge bakes the disassembly station mesh its blockstate names");
            net.minecraft.block.Block station=new DisassemblyStationBlock();
            check(!station.getDefaultState().isOpaqueCube()&&!station.getDefaultState().isFullCube(),
                    "The open disassembly station mesh does not hide neighbouring faces");
        }
    }
    private static void registerPart(String id) {
        net.minecraft.util.ResourceLocation key=new net.minecraft.util.ResourceLocation("newearth",id);
        net.minecraft.item.Item item=net.minecraftforge.fml.common.registry.ForgeRegistries.ITEMS.getValue(key);
        if(item==null || item==net.minecraft.item.Item.getItemFromBlock(net.minecraft.init.Blocks.AIR)) {
            item=new net.minecraft.item.Item().setRegistryName(key);
            net.minecraftforge.fml.common.registry.ForgeRegistries.ITEMS.register(item);
        }
        Manufacturing.ITEMS.put(id,item);
    }
    private static Map<String,Integer> summary(JsonArray specs) {
        Map<String,Integer> counts=new HashMap<>();
        for(JsonElement element:specs)if(!element.isJsonNull()) {
            JsonObject s=element.getAsJsonObject();String key=(s.has("item")?s.get("item"):s.get("field")).getAsString()+":"+(s.has("meta")?s.get("meta").getAsInt():0);
            counts.put(key,counts.getOrDefault(key,0)+(s.has("count")?s.get("count").getAsInt():1));
        }
        return counts;
    }
    private static void verifyInstalled(File directory,JsonArray recipes) throws Exception {
        Set<String> required=new HashSet<>(Arrays.asList("micdoodle8.mods.galacticraft.core.entities.EntitySkeletonBoss","galaxyspace.core.prefab.items.rockets.ItemTier6Rocket","galaxyspace.core.prefab.entities.EntityTier6Rocket","galaxyspace.systems.SolarSystem.moons.io.entities.EntityBossGhast"));
        required.add("micdoodle8.mods.galacticraft.core.entities.EntityBossBase");
        required.add("galaxyspace.systems.SolarSystem.planets.overworld.tile.TileEntityAssembler");
        required.add("galaxyspace.core.events.GSEventHandler");
        required.add("galaxyspace.systems.SolarSystem.planets.overworld.items.armor.ItemSpaceSuit");
        Map<String,Set<String>> fields=new HashMap<>();int bosses=0;
        for(File file:directory.listFiles((dir,name)->name.endsWith(".jar"))) try(JarFile jar=new JarFile(file)) {
            for(Enumeration<JarEntry> entries=jar.entries();entries.hasMoreElements();) {
                JarEntry entry=entries.nextElement();String path=entry.getName();
                if(!path.endsWith(".class"))continue;
                String name=path.substring(0,path.length()-6).replace('/','.');
                if(!(required.contains(name)||name.startsWith("com.mjr.extraplanets.entities.bosses.")||name.endsWith("GSItems")||name.endsWith("ExtraPlanets_Items")||name.endsWith("ExtraPlanets_Blocks")))continue;
                byte[] bytes;try(InputStream in=jar.getInputStream(entry)) {ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);bytes=out.toByteArray();}
                ClassNode original=new ClassNode();new ClassReader(bytes).accept(original,0);
                Set<String> names=new HashSet<>();for(FieldNode f:original.fields)names.add(f.name);fields.put(name,names);
                byte[] first=new PlanetTransformer().transform(name,name,bytes);
                byte[] patched=new ManufacturingTransformer().transform(name,name,first);
                if(patched==first)continue;
                ClassNode node=new ClassNode();new ClassReader(patched).accept(node,ClassReader.EXPAND_FRAMES);
                if(name.equals("galaxyspace.core.prefab.items.rockets.ItemTier6Rocket")) {
                    int rules=0;
                    for(MethodNode m:node.methods)if(m.name.equals("getAvailableModules"))for(AbstractInsnNode instruction:m.instructions.toArray()) {
                        if(instruction instanceof MethodInsnNode && ((MethodInsnNode)instruction).owner.equals("newearth/ManufacturingHooks") && ((MethodInsnNode)instruction).name.equals("modulesFor"))rules++;
                        check(!(instruction instanceof TypeInsnNode && instruction.getOpcode()==Opcodes.NEW),"No legacy unfiltered module array survives");
                    }
                    check(rules==1,"Installed T6/T7 item uses exactly one shared modification rule");
                }
                for(MethodNode m:node.methods)if((m.access&(Opcodes.ACC_ABSTRACT|Opcodes.ACC_NATIVE))==0)new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name,m);
                check(true,"Installed transform verified: "+name);required.remove(name);if(name.startsWith("com.mjr"))bosses++;
            }
        }
        check(required.isEmpty(),"All required installed GS manufacturing targets found: "+required);
        check(bosses>=14,"Both default and EP-specific bosses covered: "+bosses);
        for(JsonElement e:recipes)for(JsonElement input:e.getAsJsonObject().getAsJsonArray("inputs")) {
            JsonObject spec=input.getAsJsonObject();if(!spec.has("field"))continue;
            String field=spec.get("field").getAsString();int dot=field.lastIndexOf('.');String owner=field.substring(0,dot);
            if(fields.containsKey(owner))check(fields.get(owner).contains(field.substring(dot+1)),"Installed material field: "+field);
        }
    }
}
