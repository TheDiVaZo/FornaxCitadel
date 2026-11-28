package ru.fornax.fornaxcitadel.paper;

import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import ru.fornax.fornaxcitadel.core.citadel.CitadelPosition;
import ru.fornax.fornaxcitadel.core.facade.ActionFacade;
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Action;
import ru.fornax.fornaxcitadel.core.systems.dispatcher.ActionHandler.Result;
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Dispatcher.DispatchResult;
import ru.fornax.fornaxcitadel.core.systems.dispatcher.Executor;
import ru.fornax.fornaxcitadel.core.util.Key;
import ru.fornax.fornaxcitadel.modules.dismantle.DismantleAction;
import ru.fornax.fornaxcitadel.paper.event.CitadelActionExecutedEvent;
import ru.fornax.fornaxcitadel.paper.modules.placement.PaperCitadelTypes;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AddonActionApiTest {
    private record SetWaypoint(CitadelPosition position) implements Action {
        private static final Key KEY = new Key("waypoints", "set");

        @Override
        public Key getKey() { return KEY; }
    }

    @Test
    void addonInstallsItsOwnPlayerActionAlongsideBuiltinActions() {
        try (PaperTestFixture fixture = new PaperTestFixture()) {
            ActionFacade actions = fixture.getActions();
            Player owner = fixture.getInstaller().getPlayer();
            SetWaypoint request = new SetWaypoint(fixture.getPosition());
            Map<UUID, CitadelPosition> waypoints = new HashMap<>();
            Executor<Player, SetWaypoint> executor = (player, action) -> {
                waypoints.put(player.getUniqueId(), action.position());
                return true;
            };
            Key grant = new Key("waypoints", "owner");
            Key veto = new Key("region", "protect");
            actions.registerHandler(Player.class, grant, SetWaypoint.class,
                (player, action) -> player == owner ? Result.GRANT : Result.ABSTAIN);
            assertEquals(DispatchResult.Failed.NO_FOUND_EXECUTOR, actions.execute(Player.class, owner, request));

            actions.registerExecutor(Player.class, SetWaypoint.class, executor);
            actions.registerHandler(Player.class, veto, SetWaypoint.class, (player, action) -> Result.DENY);
            assertEquals(DispatchResult.Failed.DENY, actions.execute(Player.class, owner, request));
            assertTrue(waypoints.isEmpty());
            assertEquals(0, fixture.getCalledEvents().size());

            actions.unregisterHandler(Player.class, veto);
            assertEquals(DispatchResult.Ok.INSTANCE, actions.execute(Player.class, owner, request));
            assertEquals(fixture.getPosition(), waypoints.get(owner.getUniqueId()));
            assertEquals(1, fixture.getCalledEvents().size());
            CitadelActionExecutedEvent completed = (CitadelActionExecutedEvent) fixture.getCalledEvents().getFirst();
            assertSame(owner, completed.getSource());
            assertSame(request, completed.getAction());

            actions.unregisterExecutor(Player.class, SetWaypoint.class);
            assertEquals(DispatchResult.Failed.NO_FOUND_EXECUTOR, actions.execute(Player.class, owner, request));
            fixture.place(PaperCitadelTypes.Companion.getREINFORCED());
            assertEquals(DispatchResult.Ok.INSTANCE, actions.execute(Player.class, owner, new DismantleAction(fixture.getPosition())));
            actions.registerExecutor(Player.class, SetWaypoint.class, executor);
            assertEquals(DispatchResult.Ok.INSTANCE, actions.execute(Player.class, owner, request));
        }
    }

    @Test
    void addonGrantsDismantlingForItsMemberAndUnregistersOnDisable() {
        try (PaperTestFixture fixture = new PaperTestFixture()) {
            fixture.place(PaperCitadelTypes.Companion.getREINFORCED());
            ActionFacade actions = fixture.getActions();
            Key rule = new Key("example", "region_member");
            Player member = fixture.getStranger().getPlayer();
            DismantleAction request = new DismantleAction(fixture.getPosition());
            actions.registerHandler(Player.class, rule, DismantleAction.class, (player, action) ->
                player == member && action.getPosition().equals(fixture.getPosition()) ? Result.GRANT : Result.ABSTAIN);
            try {
                assertEquals(DispatchResult.Ok.INSTANCE, actions.execute(Player.class, member, request));
                CitadelActionExecutedEvent completed = (CitadelActionExecutedEvent) fixture.getCalledEvents().getLast();
                assertSame(member, completed.getSource());
                assertSame(request, completed.getAction());
            } finally {
                actions.unregisterHandler(Player.class, rule);
            }
            fixture.place(PaperCitadelTypes.Companion.getREINFORCED());
            assertEquals(DispatchResult.Failed.ABSTAIN, actions.execute(Player.class, member, request));
        }
    }
}
