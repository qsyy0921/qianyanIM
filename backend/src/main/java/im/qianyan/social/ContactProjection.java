package im.qianyan.social;

public final class ContactProjection {
    private ContactProjection() {}

    public static final String CONTACTS="""
            select a.id as username,a.display_name as peer,
              (case when r.lo=? then lo_version else hi_version end)::text as "blockVersion",
              case when r.lo=? then lo_block else hi_block end as blocked,
              friends as writable,epoch::text as "friendEpoch",p.conversation_id as room,
              f.id as request,f.sender<>? as incoming
            from relationships r join accounts a on a.id=case when r.lo=? then r.hi else r.lo end
            left join direct_pairs d using(lo,hi)
            left join participants p on p.conversation_id=d.conversation_id and p.account_id=?
            left join friend_requests f on f.lo=r.lo and f.hi=r.hi and status='PENDING'
            where ? in(r.lo,r.hi)
            """;
}
