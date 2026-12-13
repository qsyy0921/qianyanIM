package im.qianyan.delivery;

import java.util.UUID;

public interface Events {
    void revoke(String hash);
    void invalidate(UUID room);
    void notifyRoom(UUID room,long sequence,long epoch);
}
