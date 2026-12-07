package ivlegacy.mixin;

import ivlegacy.resource.LegacyAssets;
import java.io.InputStream;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(remap = false, targets = "mcinterface1211.InterfaceCore")
public abstract class InterfaceCoreMixin {
    @Inject(remap = false, method = "getPackResource", at = @At("RETURN"), cancellable = true)
    private void ivlegacy$openLegacyResource(String resource, CallbackInfoReturnable<InputStream> callback) {
        if (callback.getReturnValue() != null) {
            return;
        }
        InputStream stream = LegacyAssets.open(resource);
        if (stream != null) {
            callback.setReturnValue(stream);
        }
    }
}
