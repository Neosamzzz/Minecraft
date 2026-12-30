package com.feed_the_beast.ftbquests.quest.task;

import com.feed_the_beast.ftblib.lib.config.ConfigGroup;
import com.feed_the_beast.ftblib.lib.io.DataIn;
import com.feed_the_beast.ftblib.lib.io.DataOut;
import com.feed_the_beast.ftbquests.FTBQuests;
import com.feed_the_beast.ftbquests.quest.Quest;
import com.feed_the_beast.ftbquests.quest.QuestData;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.lang.reflect.Method;

/** Follows NewEarth's shared station project. Items stay with the project and are never taken twice. */
public class NewEarthStationTask extends Task
{
	private static Method reader;
	private static boolean integrationFailed;

	/** See newearth.preview.StationProgress for the accepted goals. */
	public String goal = "built";

	public NewEarthStationTask(Quest quest) { super(quest); }

	@Override
	public TaskType getType() { return FTBQuestsTasks.NEWEARTH_STATION; }

	@Override
	public long getMaxProgress() { return 100; }

	@Override
	public String getMaxProgressString() { return "100%"; }

	@Override
	public int autoSubmitOnPlayerTick() { return 20; }

	@Override
	public void writeData(NBTTagCompound nbt)
	{
		super.writeData(nbt);
		nbt.setString("goal", goal);
	}

	@Override
	public void readData(NBTTagCompound nbt)
	{
		super.readData(nbt);
		goal = nbt.getString("goal");
	}

	@Override
	public void writeNetData(DataOut data)
	{
		super.writeNetData(data);
		data.writeString(goal);
	}

	@Override
	public void readNetData(DataIn data)
	{
		super.readNetData(data);
		goal = data.readString();
	}

	@Override
	@SideOnly(Side.CLIENT)
	public void getConfig(ConfigGroup config)
	{
		super.getConfig(config);
		config.addString("goal", () -> goal, v -> goal = v, "built").setDisplayName(new TextComponentTranslation("ftbquests.task.ftbquests.newearth_station"));
	}

	private int read(EntityPlayerMP player)
	{
		if (integrationFailed || !Loader.isModLoaded("newearth")) return 0;
		try
		{
			if (reader == null) reader = Class.forName("newearth.preview.StationProgress").getMethod("read", EntityPlayerMP.class, String.class);
			return (Integer) reader.invoke(null, player, goal);
		}
		catch (ReflectiveOperationException e)
		{
			integrationFailed = true;
			FTBQuests.LOGGER.error("Unable to read NewEarth's station project for goal " + goal, e);
			return 0;
		}
	}

	@Override
	public TaskData createData(QuestData data) { return new Data(this, data); }

	public static class Data extends TaskData<NewEarthStationTask>
	{
		private Data(NewEarthStationTask task, QuestData data) { super(task, data); }

		@Override
		public String getProgressString() { return progress + "%"; }

		@Override
		public void submitTask(EntityPlayerMP player, ItemStack item) { advance(task.read(player)); }

		/** Progress belongs to the team, so a player elsewhere never takes it back. */
		public void advance(int percent)
		{
			if (percent > progress) setProgress(percent);
		}
	}
}
