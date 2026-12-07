package ivlegacy;

import ivlegacy.command.LegacyCommand;
import ivlegacy.pack.LegacyPackRegistry;
import net.minecraft.server.packs.PackType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@Mod(IVLegacy.MODID)
public class IVLegacy {
    public static final String MODID = "ivlegacy";
    public static final Logger LOGGER = LogManager.getLogger(MODID);

    public IVLegacy(IEventBus modBus) {
        modBus.addListener(this::onAddPackFinders);
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> LegacyCommand.register(event.getDispatcher()));
    }

    private void onAddPackFinders(AddPackFindersEvent event) {
        if (event.getPackType() == PackType.CLIENT_RESOURCES) {
            LegacyPackRegistry.registerResourcePacks(event);
        }
    }
}
