package ivlegacy.mixin;

import ivlegacy.pack.LegacyPackRegistry;
import java.io.File;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(remap = false, targets = "minecrafttransportsimulator.packloading.PackParser")
public abstract class PackParserMixin {
    @Inject(remap = false, method = "parsePacks", at = @At("HEAD"))
    private static void ivlegacy$addPackDirectories(List<File> directories, CallbackInfo callback) {
        LegacyPackRegistry.addScanDirectories(directories);
    }

    @Redirect(remap = false, method = "checkJarForPacks", at = @At(value = "INVOKE", target = "Ljava/lang/String;endsWith(Ljava/lang/String;)Z"))
    private static boolean ivlegacy$acceptLegacyEntries(String value, String suffix) {
        if (suffix.equals("/packdefinition.json")) {
            return value.endsWith(suffix) || value.equals("packdefinition.json");
        }
        if (suffix.equals("MTSPackLoader.class")) {
            return value.endsWith(suffix) || value.endsWith("ForgePackLoader.class") || value.endsWith("IVPackLoader.class");
        }
        return value.endsWith(suffix);
    }
}
