package dev.curatorium.claims.mixin;

import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Skips the Sable / Simulated / Offroad / Diorama mixins when those mods aren't installed. */
public final class ClaimsMixinPlugin implements IMixinConfigPlugin {
    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith("SubLevelAssemblyHelperMixin")) {
            return LoadingModList.get().getModFileById("sable") != null;
        }
        if (mixinClassName.endsWith("MultiMiningServerManagerMixin")) {
            return LoadingModList.get().getModFileById("offroad") != null;
        }
        if (mixinClassName.endsWith("AssemblePacketMixin") || mixinClassName.endsWith("SimAssemblyHelperMixin")) {
            return LoadingModList.get().getModFileById("simulated") != null;
        }
        if (mixinClassName.endsWith("DioramaClaimsMixin") || mixinClassName.endsWith("DioramaWebClaimsMixin")) {
            return LoadingModList.get().getModFileById("diorama") != null;
        }
        return true;
    }

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
