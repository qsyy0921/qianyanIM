package im.qianyan.messaging;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

public record Message(UUID messageId, UUID clientId, @com.fasterxml.jackson.annotation.JsonFormat(shape=com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING) long seq, String senderId,
                      String text, long createdAt, UUID conversationId, boolean recalled) {
    public static Message map(ResultSet row, int index) throws SQLException {
        boolean recalled=row.getTimestamp("recalled_at")!=null;
        return new Message(row.getObject("id", UUID.class),row.getObject("client_id", UUID.class),
                row.getLong("seq"),row.getString("sender_id"),recalled?"":row.getString("body"),
                row.getTimestamp("created_at").getTime(),row.getObject("conversation_id",UUID.class),recalled);
    }
}
