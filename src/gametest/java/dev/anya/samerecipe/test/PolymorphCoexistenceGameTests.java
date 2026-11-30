package dev.anya.samerecipe.test;

import dev.anya.samerecipe.network.SelectPayload;
import dev.anya.samerecipe.server.RecipeChoices;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Selected instead of chooser tests when the genuine Polymorph test dependency is loaded. */
@PrefixGameTestTemplate(false)
public final class PolymorphCoexistenceGameTests {
    @GameTest(template = "empty", templateNamespace = RecipeTestMod.ID, timeoutTicks = 200)
    public static void polymorphOwnsBothMenusWithoutCompetingChooser(GameTestHelper helper) {
        helper.assertTrue(ModList.get().isLoaded("polymorph"), "This test requires the actual pinned Polymorph mod");
        for (boolean inventory : new boolean[] {false, true}) {
            try (RecipeChoiceGameTests.Context ctx = RecipeChoiceGameTests.open(helper, inventory)) {
                ctx.input(new ItemStack(Items.ECHO_SHARD));
                CompoundTag before = ctx.player().saveWithoutId(new CompoundTag());
                ItemStack result = ctx.menu().getSlot(0).getItem().copy();
                RecipeChoices.open(ctx.player(), ctx.menu().containerId);
                RecipeChoices.select(ctx.player(), new SelectPayload(ctx.menu().containerId, 1, 1,
                        ResourceLocation.fromNamespaceAndPath(RecipeTestMod.ID, "conflict_b")));
                helper.assertTrue(RecipeChoices.snapshot(ctx.menu()) == null,
                        "Our chooser must not open any session while Polymorph is installed");
                helper.assertTrue(ItemStack.matches(result, ctx.menu().getSlot(0).getItem()),
                        "Our disabled chooser must not replace Polymorph's result");
                CompoundTag after = ctx.player().saveWithoutId(new CompoundTag());
                helper.assertTrue(before.getCompound("neoforge:attachments").equals(after.getCompound("neoforge:attachments")),
                        "Our disabled chooser must not alter Polymorph's saved attachments");
            }
        }
        helper.succeed();
    }
}
