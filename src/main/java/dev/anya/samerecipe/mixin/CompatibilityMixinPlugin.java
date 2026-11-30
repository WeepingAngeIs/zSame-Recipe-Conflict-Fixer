package dev.anya.samerecipe.mixin;

import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Refuses competing transformations before any chooser mixins are applied. */
public final class CompatibilityMixinPlugin implements IMixinConfigPlugin {
    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        var mods = LoadingModList.get();
        if (mods == null) return !mixinClassName.endsWith("FastBenchMixin");
        if (mods.getModFileById("polymorph") != null) return false;
        var fastBench = mods.getMods().stream().filter(mod -> mod.getModId().equals("fastbench")).findFirst();
        if (fastBench.isPresent() && !fastBench.get().getVersion().toString().equals("9.1.3")) return false;
        return !mixinClassName.endsWith("FastBenchMixin") || fastBench.isPresent();
    }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
