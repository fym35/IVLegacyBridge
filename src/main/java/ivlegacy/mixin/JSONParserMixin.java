package ivlegacy.mixin;

import ivlegacy.json.JsonSanitizer;
import java.io.InputStream;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(remap = false, targets = "minecrafttransportsimulator.packloading.JSONParser")
public abstract class JSONParserMixin {
    @ModifyVariable(remap = false, method = "parseStream", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static InputStream ivlegacy$sanitize(InputStream stream) {
        return JsonSanitizer.sanitize(stream);
    }
}
