package com.feed_the_beast.ftbquests.util;

import com.feed_the_beast.ftbquests.quest.Chapter;
import com.feed_the_beast.ftbquests.quest.Quest;
import com.feed_the_beast.ftbquests.quest.QuestData;
import com.feed_the_beast.ftbquests.quest.ServerQuestFile;
import com.feed_the_beast.ftbquests.quest.task.Task;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IContainerListener;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.util.NonNullList;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * @author LatvianModder
 */
public class FTBQuestsInventoryListener implements IContainerListener
{
	private static final Set<EntityPlayerMP> CHANGED = Collections.newSetFromMap(new IdentityHashMap<>());

	public final EntityPlayerMP player;

	public FTBQuestsInventoryListener(EntityPlayerMP p)
	{
		player = p;
	}

	/**
	 * Checks each player once, however many slots changed during the tick.
	 */
	public static void detectChanged()
	{
		if (CHANGED.isEmpty())
		{
			return;
		}

		EntityPlayerMP[] players = CHANGED.toArray(new EntityPlayerMP[0]);
		CHANGED.clear();

		for (EntityPlayerMP player : players)
		{
			if (!player.hasDisconnected())
			{
				detect(player, ItemStack.EMPTY, 0);
			}
		}
	}

	public static void detect(EntityPlayerMP player, ItemStack item, int sourceTask)
	{
		if (ServerQuestFile.INSTANCE == null)
		{
			return;
		}

		QuestData data = ServerQuestFile.INSTANCE.getData(player);

		if (data == null)
		{
			return;
		}

		for (Chapter chapter : ServerQuestFile.INSTANCE.chapters)
		{
			for (Quest quest : chapter.quests)
			{
				if (hasSubmitTasks(quest) && quest.canStartTasks(data))
				{
					for (Task task : quest.tasks)
					{
						if (task.id != sourceTask && task.submitItemsOnInventoryChange())
						{
							data.getTaskData(task).submitTask(player, item);
						}
					}
				}
			}
		}
	}

	private static boolean hasSubmitTasks(Quest quest)
	{
		for (Task task : quest.tasks)
		{
			if (task.submitItemsOnInventoryChange())
			{
				return true;
			}
		}

		return false;
	}

	@Override
	public void sendAllContents(Container container, NonNullList<ItemStack> itemsList)
	{
		CHANGED.add(player);
	}

	@Override
	public void sendSlotContents(Container container, int index, ItemStack stack)
	{
		if (!stack.isEmpty() && container.getSlot(index).inventory == player.inventory)
		{
			CHANGED.add(player);
		}
	}

	@Override
	public void sendWindowProperty(Container container, int id, int value)
	{
	}

	@Override
	public void sendAllWindowProperties(Container container, IInventory inventory)
	{
	}
}