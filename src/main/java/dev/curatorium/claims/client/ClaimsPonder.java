package dev.curatorium.claims.client;

import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import dev.curatorium.claims.ClaimsRegistry;
import dev.curatorium.claims.CuratoriumClaims;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createmod.ponder.api.scene.Selection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/**
 * Create Ponder scenes for Claim Stones and Siege Engines (hold W over the item).
 * Scene text lives in en_us.json under creatorium_claims.ponder.&lt;scene&gt;.* and is generated
 * from the strings below, in order.
 */
public final class ClaimsPonder implements PonderPlugin {
    @Override
    public String getModId() {
        return CuratoriumClaims.MOD_ID;
    }

    @Override
    public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        helper.forComponents(ClaimsRegistry.CLAIM_STONE.getId()).addStoryBoard("claim_stone", ClaimsPonder::claimStone);
        helper.forComponents(ClaimsRegistry.SIEGE_ENGINE.getId()).addStoryBoard("siege_engine", ClaimsPonder::siegeEngine);
    }

    static void claimStone(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("claim_stone", "Protecting Land with Claim Stones");
        scene.configureBasePlate(0, 0, 9);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos stone = util.grid().at(4, 1, 4);
        scene.world().showSection(util.select().position(stone), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showText(70)
                .text("A Claim Stone protects a full-height circle of land around it")
                .pointAt(util.vector().topOf(stone)).placeNearTarget().attachKeyFrame();
        scene.idle(80);

        Selection builds = util.select().fromTo(1, 1, 1, 2, 2, 2).add(util.select().position(7, 1, 6));
        scene.world().showSection(builds, Direction.DOWN);
        scene.overlay().showOutline(PonderPalette.GREEN, "claim", util.select().fromTo(1, 1, 1, 7, 2, 7), 90);
        scene.overlay().showText(90)
                .text("Outsiders can't build, break, open containers, pour liquids or hurt animals inside it")
                .pointAt(util.vector().centerOf(1, 1, 1)).placeNearTarget();
        scene.idle(100);

        scene.overlay().showControls(util.vector().topOf(stone), Pointing.DOWN, 50).rightClick();
        scene.overlay().showText(70)
                .text("Right-click any of your stones to manage members, stones and settings")
                .pointAt(util.vector().topOf(stone)).placeNearTarget().attachKeyFrame();
        scene.idle(80);

        scene.overlay().showText(90)
                .text("Place more stones inside your claim to extend it. Each stone's radius can be expanded with coins")
                .independent(40);
        scene.idle(100);
        scene.overlay().showText(80)
                .text("Each player can own one claim, and claims must stay 3 chunks apart")
                .independent(40);
        scene.idle(90);
        scene.overlay().showControls(util.vector().topOf(stone), Pointing.DOWN, 50).rightClick();
        scene.overlay().showText(100)
                .text("Every claim has a mailbox. Anyone can right-click a stone to leave a message, with up to 3 item stacks attached")
                .pointAt(util.vector().topOf(stone)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.markAsFinished();
    }

    static void siegeEngine(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = new CreateSceneBuilder(builder);
        scene.title("siege_engine", "Sieging Claim Stones");
        scene.configureBasePlate(0, 0, 11);
        scene.scaleSceneView(0.8F);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos stone = util.grid().at(9, 1, 5);
        BlockPos engine = util.grid().at(1, 1, 5);
        Selection power = util.select().fromTo(0, 1, 5, 1, 1, 5);

        scene.world().showSection(util.select().position(stone), Direction.DOWN);
        scene.idle(15);
        scene.world().showSection(util.select().position(engine), Direction.DOWN);
        scene.idle(10);
        scene.overlay().showText(90)
                .text("Siege Engines attack Claim Stones. Place one outside every claim, within 24 blocks of the stone's edge")
                .pointAt(util.vector().topOf(engine)).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        scene.world().showSection(util.select().position(0, 1, 5), Direction.EAST);
        scene.idle(10);
        scene.world().setKineticSpeed(power, 64);
        scene.overlay().showText(90)
                .text("They run on rotational power. The speed and stress they need grow with the target stone's size")
                .pointAt(util.vector().centerOf(engine)).placeNearTarget().attachKeyFrame();
        scene.idle(100);

        scene.overlay().showControls(util.vector().topOf(engine), Pointing.DOWN, 50).rightClick();
        scene.overlay().showText(80)
                .text("Right-click to start an attack. It costs coins. If nobody from the claim is online, place a warrant: it starts once one of them is")
                .pointAt(util.vector().topOf(engine)).placeNearTarget();
        scene.idle(90);

        Vec3 from = util.vector().topOf(engine).add(0, 0.8, 0), to = util.vector().topOf(stone).add(0, 0.8, 0);
        scene.overlay().showBigLine(PonderPalette.RED, from, to, 120);
        scene.overlay().showText(100)
                .text("Keep it powered until the attack finishes. Losing speed or stress capacity, or the engine being broken, fails it")
                .pointAt(util.vector().centerOf(engine)).placeNearTarget().attachKeyFrame();
        scene.idle(110);

        scene.effects().emitParticles(util.vector().topOf(stone), scene.effects().simpleParticleEmitter(ParticleTypes.EXPLOSION, Vec3.ZERO), 1, 3);
        scene.overlay().showText(110)
                .text("Each success costs the stone a hit. Three hits disable it: it stops protecting until a member pays to repair it")
                .pointAt(util.vector().topOf(stone)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.world().setKineticSpeed(power, 0);
        scene.markAsFinished();
    }
}
