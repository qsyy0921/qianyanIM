package im.qianyan.reading;

/** Only the viewer's own sent message endpoints may leave the query. */
public record ReceiptView(String firstOwnSeq,String lastOwnSeq) {
    static final String RANGE="""
        left join lateral (
            select min(m.seq)::text as first_own,max(m.seq)::text as last_own
            from messages m
            where c.id=? and contact.writable
              and mine.share_enabled and peer_state.share_enabled
              and mine.share_friend_epoch=contact."friendEpoch"::bigint
              and peer_state.share_friend_epoch=mine.share_friend_epoch
              and m.conversation_id=c.id and m.sender_id=mine.account_id
              and m.friend_epoch=mine.share_friend_epoch
              and m.recalled_at is null and m.seq>greatest(v.cleared_through,b.floor_seq,mine.share_after_seq,peer_state.share_after_seq)
              and m.seq<=peer_state.read_seq
        ) disclosed on true
        """;
}
