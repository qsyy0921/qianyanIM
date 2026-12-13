package im.qianyan.identity;

import java.util.UUID;

/** Public login metadata. The bearer credential never enters this view. */
public record LoginView(String account, String name, UUID sessionId, long expiresAt, long serverTime) {}
