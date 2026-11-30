package dev.anya.samerecipe.test;

import com.mojang.serialization.MapCodec;
import java.util.function.Supplier;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Only the hosted test source set loads this mod and its deliberately conflicting recipes. */
@Mod(RecipeTestMod.ID)
public final class RecipeTestMod {
    public static final String ID = "samerecipe_test";
    private static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, ID);
    public static final Supplier<RecipeSerializer<DistinctRemainderRecipe>> DISTINCT_REMAINDER =
            SERIALIZERS.register("distinct_remainder", () -> new RecipeSerializer<DistinctRemainderRecipe>() {
                @Override
                public MapCodec<DistinctRemainderRecipe> codec() {
                    return MapCodec.unit(DistinctRemainderRecipe::new);
                }

                @Override
                public StreamCodec<RegistryFriendlyByteBuf, DistinctRemainderRecipe> streamCodec() {
                    return new StreamCodec<>() {
                        @Override
                        public DistinctRemainderRecipe decode(RegistryFriendlyByteBuf buffer) {
                            return new DistinctRemainderRecipe();
                        }

                        @Override
                        public void encode(RegistryFriendlyByteBuf buffer, DistinctRemainderRecipe recipe) {
                            // The serializer ID completely identifies this fixed test recipe.
                            // No instance-identity comparison or variable payload is needed.
                        }
                    };
                }
            });
    public static final Supplier<RecipeSerializer<IdenticalRemainderRecipe>> IDENTICAL_REMAINDER =
            SERIALIZERS.register("identical_remainder", () -> new RecipeSerializer<IdenticalRemainderRecipe>() {
                @Override
                public MapCodec<IdenticalRemainderRecipe> codec() {
                    return MapCodec.unit(IdenticalRemainderRecipe::new);
                }

                @Override
                public StreamCodec<RegistryFriendlyByteBuf, IdenticalRemainderRecipe> streamCodec() {
                    return new StreamCodec<>() {
                        @Override
                        public IdenticalRemainderRecipe decode(RegistryFriendlyByteBuf buffer) {
                            return new IdenticalRemainderRecipe();
                        }

                        @Override
                        public void encode(RegistryFriendlyByteBuf buffer, IdenticalRemainderRecipe recipe) {
                            // All ingredient, output and remainder data is fixed by this test serializer.
                        }
                    };
                }
            });

    public RecipeTestMod(IEventBus bus) {
        SERIALIZERS.register(bus);
        bus.addListener((RegisterGameTestsEvent event) -> event.register(
                ModList.get().isLoaded("polymorph") ? PolymorphCoexistenceGameTests.class : RecipeChoiceGameTests.class));
    }

    /** Proves that the selected recipe, not the first matching recipe, owns its remainder. */
    public static final class DistinctRemainderRecipe extends ShapelessRecipe {
        public DistinctRemainderRecipe() {
            super("", CraftingBookCategory.MISC, new ItemStack(Items.GLOWSTONE_DUST, 3),
                    NonNullList.of(Ingredient.EMPTY, Ingredient.of(Items.MILK_BUCKET)));
        }

        @Override
        public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
            NonNullList<ItemStack> remaining = NonNullList.withSize(input.size(), ItemStack.EMPTY);
            for (int slot = 0; slot < input.size(); slot++) {
                if (input.getItem(slot).is(Items.MILK_BUCKET)) remaining.set(slot, new ItemStack(Items.GLASS_BOTTLE));
            }
            return remaining;
        }

        @Override
        public RecipeSerializer<?> getSerializer() {
            return DISTINCT_REMAINDER.get();
        }
    }

    /** Same displayed output as its ordinary alternative, but a different consumption remainder. */
    public static final class IdenticalRemainderRecipe extends ShapelessRecipe {
        public IdenticalRemainderRecipe() {
            super("", CraftingBookCategory.MISC, new ItemStack(Items.OBSIDIAN),
                    NonNullList.of(Ingredient.EMPTY, Ingredient.of(Items.LAVA_BUCKET)));
        }

        @Override
        public NonNullList<ItemStack> getRemainingItems(CraftingInput input) {
            NonNullList<ItemStack> remaining = NonNullList.withSize(input.size(), ItemStack.EMPTY);
            for (int slot = 0; slot < input.size(); slot++) {
                if (input.getItem(slot).is(Items.LAVA_BUCKET)) remaining.set(slot, new ItemStack(Items.GLASS_BOTTLE));
            }
            return remaining;
        }

        @Override
        public RecipeSerializer<?> getSerializer() {
            return IDENTICAL_REMAINDER.get();
        }
    }
}
