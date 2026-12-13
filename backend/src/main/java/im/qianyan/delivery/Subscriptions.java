package im.qianyan.delivery;

import im.qianyan.identity.Access;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.io.IOException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public class Subscriptions extends TextWebSocketHandler implements Events {
    private final Access access;
    private final Map<String,Peer> peers = new ConcurrentHashMap<>();

    public Subscriptions(Access access,MeterRegistry metrics) {
        this.access=access;
        metrics.gauge("im.connections",peers,Map::size);
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        Peer peer=new Peer(session);
        peer.allowed=()->authorized(peer);
        peers.put(session.getId(),peer);
        if(authorized(peer)) peer.offer("ready");
    }

    @Override
    protected void handleTextMessage(WebSocketSession session,TextMessage message) {
        Peer peer=peers.get(session.getId());
        if (peer != null && message.getPayload().equals("ping") && authorized(peer)) peer.offer("pong");
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session,CloseStatus status) {
        peers.remove(session.getId());
    }

    @Scheduled(fixedDelay=10000)
    void expire() {
        peers.values().forEach(this::authorized);
    }

    private boolean authorized(Peer peer) {
        try {
            if(peer.joinedAfter!=null) {
                if(access.groupSubscription(peer.user,peer.room,peer.epoch)!=peer.joinedAfter)
                    throw new IllegalStateException();
            } else if(access.subscribe(peer.user,peer.room)!=peer.epoch) throw new IllegalStateException();
            return true;
        } catch (RuntimeException ex) {
            peers.remove(peer.socket.getId(),peer);
            peer.close();
            return false;
        }
    }

    public void revoke(String hash) {
        if(hash==null) return;
        peers.values().removeIf(peer->{
            if(!hash.equals(peer.user.hash())) return false;
            peer.close();
            return true;
        });
    }

    public void invalidate(UUID room) {
        for(Peer peer:peers.values()) if(peer.room.equals(room)) authorized(peer);
    }

    public void notifyRoom(UUID room,long sequence,long epoch) {
        for (Peer peer : peers.values()) {
            if (peer.room.equals(room) && (peer.joinedAfter==null ? peer.epoch==epoch : sequence>peer.joinedAfter) && authorized(peer)) {
                peer.offer("{\"id\":\"" +room+ "\",\"seq\":\"" +sequence+ "\"}");
            }
        }
    }

    static class Peer {
        final WebSocketSession socket;
        final UUID room;
        final long epoch;
        final Long joinedAfter;
        java.util.function.BooleanSupplier allowed;
        final Access.Principal user;
        final AtomicBoolean writing=new AtomicBoolean();
        final ArrayBlockingQueue<String> queue=new ArrayBlockingQueue<>(64);

        Peer(WebSocketSession socket) {
            this.socket=socket;
            joinedAfter=(Long)socket.getAttributes().get("joinedAfter");
            epoch=(Long)socket.getAttributes().getOrDefault("epoch",0L);
            room=(UUID)socket.getAttributes().get("room");
            user=(Access.Principal)socket.getAttributes().get("user");
        }

        void offer(String frame) {
            if (!enqueue(frame)) {
                close();
                return;
            }
            drain();
        }

        synchronized boolean enqueue(String frame) {
            // One socket subscribes to one room. A later high watermark covers earlier hints.
            if (frame.startsWith("{")) {
                var queued = queue.stream().filter(item -> item.startsWith("{")).findFirst();
                if (queued.isPresent()) {
                    if (sequence(queued.get()) >= sequence(frame)) return true;
                    queue.remove(queued.get());
                }
            }
            return queue.offer(frame);
        }

        private long sequence(String frame) {
            return Long.parseLong(frame.substring(frame.lastIndexOf(':')+1,frame.length()-1).replace("\"",""));
        }

        void drain() {
            if (!writing.compareAndSet(false,true)) return;
            Thread.startVirtualThread(() -> {
                try {
                    String frame;
                    while (socket.isOpen() && (frame=queue.poll())!=null) {
                        if(!allowed.getAsBoolean()) return;
                        socket.sendMessage(new TextMessage(frame));
                    }
                } catch (IOException | RuntimeException ex) {
                    close();
                } finally {
                    writing.set(false);
                    if (socket.isOpen() && !queue.isEmpty()) drain();
                }
            });
        }

        void close() {
            queue.clear();
            try {
                socket.close();
            } catch (IOException ignored) {
                // A dropped connection will re-sync from its durable cursor.
            }
        }
    }
}
