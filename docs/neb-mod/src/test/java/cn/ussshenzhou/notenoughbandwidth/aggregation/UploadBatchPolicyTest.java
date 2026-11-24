package cn.ussshenzhou.notenoughbandwidth.aggregation;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.util.Identifier;
import org.junit.jupiter.api.Test;

class UploadBatchPolicyTest {
    @Test void frequentInOrderPacketsWaitForTheWindow() {
        for (String path : new String[] {"move_player_pos", "move_player_pos_rot", "move_player_rot",
                "move_player_status_only", "client_tick_end", "keep_alive", "player_input", "swing"}) {
            assertTrue(UploadBatchPolicy.waits(Identifier.ofVanilla(path)), path);
        }
    }

    @Test void actionsAndUnknownPacketsAreSentAtOnce() {
        for (String path : new String[] {"interact", "use_item", "use_item_on", "player_action", "chat_command",
                "client_command", "accept_teleportation", "chunk_batch_received", "container_close", "pong",
                "player_command", "some_future_packet"}) {
            assertFalse(UploadBatchPolicy.waits(Identifier.ofVanilla(path)), path);
        }
        assertFalse(UploadBatchPolicy.waits(Identifier.of("othermod", "move_player_pos")), "modded packets never wait");
        assertFalse(UploadBatchPolicy.waits(null));
    }

    @Test void batchIsDueOnceTheOldestPacketHasWaitedTheWindow() {
        long first = 1_000_000_000L;
        assertFalse(UploadBatchPolicy.due(first, first + 199_999_999L, 200));
        assertTrue(UploadBatchPolicy.due(first, first + 200_000_000L, 200));
        assertTrue(UploadBatchPolicy.due(first, first + 20_000_000L, 20));
    }
}
