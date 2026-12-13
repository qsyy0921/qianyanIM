package im.qianyan.identity;

import java.util.UUID;

public interface Grants {
    record Login(String account,UUID id) {}
    Login resolve(String hash);
    void checkMember(String actor,UUID room,long generation);
}
