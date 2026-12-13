-- 006 database API. Applied only to a checked isolated 7/5 copy.
-- Private tables remain in im so 005 can open the same copy after a fenced rollback.
begin;
set local search_path=im,pg_catalog;
do $$ begin
 if current_database() not in ('qianyanim_test006','qianyanim_e2e006','qianyanim_restore006','qianyanim_restore006a')
    or (select minimum from release_policy) is distinct from 5 then
    raise exception '006 requires isolated 7/5';
 end if;
end $$;
-- A: never expose the credential table to a different runtime.
create or replace function im.live_session(h text,a text)
returns table(session_id uuid,display_name text,expires_at timestamptz)
language sql security definer set search_path=pg_catalog,im,pg_temp as $$
 select s.session_id,p.display_name,s.expires_at from sessions s join accounts p on p.id=s.account_id
 where s.token_hash=h and s.account_id=a and s.expires_at>clock_timestamp() and s.revoked_at is null
 for share of s
$$;
-- D: C and E may serialize on a conversation, but cannot issue a sequence.
create or replace function im.room_fence(r uuid,exclusive boolean) returns bigint
language plpgsql security definer set search_path=pg_catalog,im,pg_temp as $$
declare n bigint;
begin
 if exclusive then select last_seq into n from conversations where id=r for update;
 else select last_seq into n from conversations where id=r for share; end if;
 return n;
end $$;
-- B: only return the effective grant, not the direction of a block.
create or replace function im.pair_fence(rid uuid,a text,exclusive boolean) returns setof bigint
language plpgsql security definer set search_path=pg_catalog,im,pg_temp as $$
begin
 if exclusive then
 return query select case when friends and not lo_block and not hi_block then epoch else 0 end
 from direct_pairs d join relationships r using(lo,hi) where conversation_id=rid and a in(d.lo,d.hi) for update of r;
 else
 return query select case when friends and not lo_block and not hi_block then epoch else 0 end
 from direct_pairs d join relationships r using(lo,hi) where conversation_id=rid and a in(d.lo,d.hi) for share of r;
 end if;
end $$;
create or replace function im.friends_now(a text,b text) returns setof bigint
language sql security definer set search_path=pg_catalog,im,pg_temp as $$
 select epoch from relationships where lo=a and hi=b and friends and not lo_block and not hi_block for share
$$;
-- D owns the pair identity. E initializes its two rows on insertion.
create or replace function im.init_readers() returns trigger
language plpgsql security definer set search_path=pg_catalog,im,pg_temp as $$
begin
 insert into read_baselines values(new.conversation_id,0);
 insert into participant_read_state(conversation_id,account_id) values(new.conversation_id,new.lo),(new.conversation_id,new.hi);
 return new;
end $$;
create or replace function im.ensure_pair(a text,b text) returns uuid
language plpgsql security definer set search_path=pg_catalog,im,pg_temp as $$
declare room uuid;
begin
 if not exists(select from relationships where lo=a and hi=b and friends and not lo_block and not hi_block for update)
 then raise exception 'pair inactive' using errcode='23514'; end if;
 select conversation_id into room from direct_pairs where lo=a and hi=b;
 if room is null then
   room:=gen_random_uuid();
   insert into conversations(id) values(room);
   insert into participants values(room,a),(room,b);
   insert into direct_pairs values(a,b,room);
 end if;
 if (select count(*) from participant_read_state s join read_baselines using(conversation_id)
          where s.conversation_id=room and s.account_id in(a,b))<>2
 then raise exception 'incomplete reading state'; end if;
 return room;
end $$;
-- E revokes sharing atomically when B breaks the relationship.
create or replace function im.reset_sharing() returns trigger
language plpgsql security definer set search_path=pg_catalog,im,pg_temp as $$
declare room uuid;
begin
 select conversation_id into strict room from direct_pairs where lo=new.lo and hi=new.hi;
 perform 1 from participant_read_state where conversation_id=room order by account_id collate "C" for update;
 update participant_read_state set share_after_seq=null,share_friend_epoch=null,
    share_enabled=false,preference_version=preference_version+1 where conversation_id=room;
 if (select count(*) from participant_read_state where conversation_id=room)<>2
 then raise exception 'missing readers'; end if;
 return new;
end $$;
create or replace function im.new_group_room() returns uuid
language sql security definer set search_path=pg_catalog,im,pg_temp as $$
 insert into conversations(id) values(gen_random_uuid()) returning id
$$;
create or replace function im.attach_member(r uuid,a text) returns void
language plpgsql security definer set search_path=pg_catalog,im,pg_temp as $$
begin
 if not exists(select from chat_groups where conversation_id=r and not dissolved) then raise exception 'missing group';end if;
 insert into participants values(r,a) on conflict do nothing;
end $$;
-- Group generation starts with no read progress. Only E may advance it.
create or replace function im.new_generation() returns trigger language plpgsql
set search_path=pg_catalog,im,pg_temp as $$
begin new.read_seq:=0; return new; end $$;
create or replace function im.advance_group(r uuid,a text,g bigint,n bigint) returns setof text
language sql security definer set search_path=pg_catalog,im,pg_temp as $$
 update group_members set read_seq=greatest(read_seq,n)
 where conversation_id=r and account_id=a and active and generation=g and n>joined_after
 and exists(select from messages where conversation_id=r and seq=n)
 returning read_seq::text
$$;
create or replace function im.clear_visible(r uuid,a text,g bigint,n bigint,v bigint) returns boolean
language plpgsql security definer set search_path=pg_catalog,im,pg_temp as $$
begin
 update personal_views set cleared_through=greatest(cleared_through,n),version=version+1
 where conversation_id=r and account_id=a and generation=g and version=v
 and exists(select from messages where conversation_id=r and seq=n);
 return found;
end $$;
-- Triggers are fenced off before starting a 005 writer.
create or replace trigger q6_init after insert on direct_pairs for each row execute function im.init_readers();
create or replace trigger q6_reset after update on relationships for each row
 when(old.friends and not new.friends) execute function im.reset_sharing();
create or replace trigger q6_rejoin before update of generation on group_members for each row
 when(old.generation<>new.generation) execute function im.new_generation();

revoke execute on all functions in schema im from public;
revoke execute on function im.room_fence, im.pair_fence from q6_identity,q6_social;
revoke execute on function im.pair_fence from q6_groups;
grant execute on function im.room_fence to q6_groups,q6_messaging,q6_inbox,q6_realtime;
grant execute on function im.pair_fence to q6_messaging,q6_inbox,q6_realtime;
grant execute on function im.live_session to
 q6_identity,q6_social,q6_groups,q6_messaging,q6_inbox,q6_realtime;
grant execute on function im.ensure_pair to q6_social;
grant execute on function im.new_group_room,im.attach_member,im.friends_now to q6_groups;
grant execute on function im.advance_group,im.clear_visible to q6_inbox;
grant select,insert,update,delete on accounts,sessions to q6_identity;
grant select,insert,update,delete on limit_events,limit_subjects to q6_identity,q6_social;
do $$ declare t text;
begin
 foreach t in array array['limit_events','limit_subjects'] loop
  execute format('alter table %I enable row level security',t);
  execute format('drop policy if exists by_scope on %I',t);
  execute format('create policy by_scope on %I using (
    current_user = ''im_app'' or
    current_user = ''q6_identity'' and scope in (''login'',''registration'') or
    current_user = ''q6_social'' and scope in (''apply'',''lookup''))',t);
 end loop;
end $$;
grant select,insert,update on relationships,friend_requests,social_operations to q6_social;
grant select,insert,update on chat_groups,group_invitations,group_operations to q6_groups;
grant select,insert(conversation_id,account_id,joined_after),update(active,generation,joined_after) on group_members to q6_groups;
grant select,insert,update on conversations,messages,outbox to q6_messaging;
grant select on participants,direct_pairs to q6_messaging;
grant select on read_baselines to q6_inbox;
grant select,update on participant_read_state to q6_inbox;
grant select,insert(conversation_id,account_id,generation),update(pinned,muted,archive_through,version)
 on personal_views to q6_inbox;
-- Scoped projections, no SELECT on the underlying private tables.
create schema if not exists q6_directory;
create schema if not exists q6_roster;
create schema if not exists q6_summary;
create schema if not exists q6_pairs;
create schema if not exists q6_floor;
create or replace view q6_directory.accounts as select id,display_name from accounts;
create or replace view q6_pairs.direct_pairs as select conversation_id,lo,hi from direct_pairs;
create or replace view q6_pairs.participants as select conversation_id,account_id from participants;
create or replace view q6_roster.group_members as select conversation_id,account_id,generation,joined_after,active from group_members;
create or replace view q6_roster.chat_groups as select conversation_id,dissolved from chat_groups;
create or replace view q6_floor.personal_views as select conversation_id,account_id,generation,cleared_through from personal_views;
create or replace view q6_summary.group_members as select conversation_id,account_id,generation,joined_after,active,read_seq from group_members;
create or replace view q6_summary.chat_groups as select conversation_id,owner_id,name,dissolved from chat_groups;
create or replace view q6_summary.group_invitations as select id,conversation_id,invitee,status,friend_epoch from group_invitations;
create or replace view q6_summary.relationships as select lo,hi,friends,lo_block,hi_block,epoch,lo_version,hi_version from relationships;
create or replace view q6_summary.friend_requests as select id,lo,hi,sender,status from friend_requests;
create or replace view q6_summary.conversations as select id,last_seq,content_revision from conversations;
create or replace view q6_summary.messages with (security_barrier=true) as
 select m.id,m.conversation_id,m.seq,m.sender_id,m.created_at,m.friend_epoch,m.recalled_at,
   case when m.recalled_at is null and m.seq=c.last_seq then left(regexp_replace(m.body,'[[:space:]]+',' ','g'),81) end body
 from messages m join conversations c on m.conversation_id=c.id
 join participants p on p.conversation_id=c.id and p.account_id=current_setting('qy.viewer',true)
 left join direct_pairs d on d.conversation_id=c.id
 left join group_members g on g.conversation_id=c.id and g.account_id=p.account_id and g.active
 left join personal_views v on v.conversation_id=c.id and v.account_id=p.account_id and v.generation=coalesce(g.generation,0)
 where (d.conversation_id is not null or g.active) and m.seq>greatest(0,g.joined_after,v.cleared_through);
grant usage on schema q6_directory to q6_inbox,q6_social;
grant select on all tables in schema q6_directory to q6_inbox,q6_social;
grant usage on schema q6_roster to q6_messaging,q6_realtime;
grant select on all tables in schema q6_roster to q6_messaging,q6_realtime;
grant usage on schema q6_summary to q6_inbox;
grant select on all tables in schema q6_summary to q6_inbox;
grant usage on schema q6_pairs to q6_social,q6_inbox,q6_realtime;
grant select on all tables in schema q6_pairs to q6_social,q6_inbox,q6_realtime;
grant usage on schema q6_floor to q6_messaging;
grant select on all tables in schema q6_floor to q6_messaging;
commit;
